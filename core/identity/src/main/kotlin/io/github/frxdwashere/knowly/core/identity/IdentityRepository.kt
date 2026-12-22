package io.github.frxdwashere.knowly.core.identity

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Session lifecycle owner (audit §5.3):
 * - policy is checked before every transport call, so demo/local
 *   profiles record zero requests even if UI mistakenly offers sign-in;
 * - refresh is single-flight; identity is re-checked after every await
 *   via a generation counter, so an account switch mid-flight discards
 *   stale completions instead of cross-adopting a library;
 * - sign-out clears local tokens even when the network fails;
 * - password change and account deletion require recent re-auth, and
 *   deletion never reports success the server did not prove.
 *
 * Signing in never uploads, adopts, or merges a local/demo library —
 * that decision belongs to the sync flow, explicitly, later.
 */
class IdentityRepository(
    private val transport: AuthTransport,
    private val sessionStore: SessionStore,
    private val pendingAuthStore: PendingAuthStore,
    private val gates: FeatureGates,
    private val config: CloudConfig?,
    private val profileProvider: () -> ProfileKind,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /**
     * True only when [transport] is [FakeAuthTransport] (tests/debug
     * preview): the fake cannot reach a network, so config/evidence
     * are not required — but demo/local profiles are still denied.
     * Never set this with a live transport.
     */
    private val allowFakeTransportWithoutEvidence: Boolean = false,
) {
    private val _state = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val refreshMutex = Mutex()

    @Volatile
    private var generation: Long = 0

    val currentSession: Session?
        get() = (_state.value as? AuthState.SignedIn)?.session

    private fun requireAccountAccess(requiresSession: Boolean) {
        if (allowFakeTransportWithoutEvidence) {
            when (profileProvider()) {
                ProfileKind.DEMO -> throw GateClosedException(
                    CloudFeature.ACCOUNT,
                    listOf(DenyReason.DEMO_PROFILE),
                )
                ProfileKind.LOCAL -> throw GateClosedException(
                    CloudFeature.ACCOUNT,
                    listOf(DenyReason.LOCAL_ONLY_PROFILE),
                )
                ProfileKind.ACCOUNT -> return
            }
        }
        val decision = NetworkPolicy.decide(
            profile = profileProvider(),
            signedIn = currentSession != null,
            feature = CloudFeature.ACCOUNT,
            gates = gates,
            config = config,
            requiresSession = requiresSession,
        )
        if (!decision.allowed) {
            throw GateClosedException(CloudFeature.ACCOUNT, decision.reasons)
        }
    }

    /** Restore a persisted session at startup. Library is never touched. */
    fun restore() {
        if (profileProvider() != ProfileKind.ACCOUNT) {
            _state.value = AuthState.SignedOut
            return
        }
        val session = try {
            sessionStore.load()
        } catch (e: SessionCorruptException) {
            sessionStore.clear()
            _state.value = AuthState.ReauthRequired(ReauthReason.CORRUPT_STORE)
            return
        }
        _state.value = if (session == null) {
            AuthState.SignedOut
        } else {
            AuthState.SignedIn(session)
        }
    }

    suspend fun signUp(email: String, password: String, confirm: String) {
        requireAccountAccess(requiresSession = false)
        CredentialPolicy.validateSignUp(email, password, confirm)
        val pending = newPending(AuthFlow.CALLBACK)
        // Persist BEFORE the request: if the process dies (or the
        // response is lost) after GoTrue sent the confirmation email,
        // the link must still be completable on this device.
        pendingAuthStore.save(pending)
        val session = try {
            transport.signUp(
                email = email,
                password = password,
                pkceChallenge = Pkce.challengeS256(pending.verifier),
                redirectTo = AuthRedirects.CALLBACK,
            )
        } catch (e: AuthException) {
            // A definitive server refusal sent no email; a network
            // failure may have, so only the former drops the pending
            // flow.
            if (e.failure != AuthFailure.NETWORK) pendingAuthStore.clear()
            throw e
        }
        if (session == null) {
            _state.value = AuthState.AwaitingConfirmation(email.trim())
        } else {
            adopt(session)
        }
    }

    suspend fun signIn(email: String, password: String) {
        requireAccountAccess(requiresSession = false)
        val startGeneration = generation
        val session = transport.signIn(email, password)
        if (generation != startGeneration) return // superseded mid-flight
        adopt(session)
    }

    suspend fun resendConfirmation(email: String) {
        requireAccountAccess(requiresSession = false)
        // Fresh pending flow for the resent email, saved first for
        // the same process-death reason as sign-up.
        val pending = newPending(AuthFlow.CALLBACK)
        pendingAuthStore.save(pending)
        transport.resendConfirmation(
            email = email,
            pkceChallenge = Pkce.challengeS256(pending.verifier),
            redirectTo = AuthRedirects.CALLBACK,
        )
    }

    suspend fun requestPasswordReset(email: String) {
        requireAccountAccess(requiresSession = false)
        val pending = newPending(AuthFlow.RESET_PASSWORD)
        pendingAuthStore.save(pending)
        transport.requestPasswordReset(
            email = email,
            pkceChallenge = Pkce.challengeS256(pending.verifier),
            redirectTo = AuthRedirects.RESET_PASSWORD,
        )
    }

    /**
     * Handle a confirmation/reset deep link. A rejected link changes
     * nothing — in particular it never replaces an existing session.
     */
    suspend fun handleAuthLink(link: String, expectedFlow: AuthFlow): CallbackResult {
        requireAccountAccess(requiresSession = false)
        val result = AuthCallbackParser.parse(
            link = link,
            expectedFlow = expectedFlow,
            store = pendingAuthStore,
            nowEpochMs = clock(),
        )
        if (result is CallbackResult.Accepted) {
            val startGeneration = generation
            val session = transport.exchangeCode(
                code = result.callback.code,
                verifier = result.callback.verifier,
            )
            if (generation == startGeneration) adopt(session)
        }
        return result
    }

    /**
     * Single-flight refresh. Concurrent callers share one rotation;
     * a revoked/reused refresh token ends cloud work with the local
     * library intact.
     */
    suspend fun refreshIfNeeded(force: Boolean = false): Session {
        requireAccountAccess(requiresSession = true)
        val before = currentSession
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        if (!force && !before.isAccessExpired(clock())) return before
        return refreshMutex.withLock {
            val current = currentSession
                ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
            if (current.refreshToken != before.refreshToken) {
                return@withLock current // another caller already rotated
            }
            if (!force && !current.isAccessExpired(clock())) return@withLock current
            val startGeneration = generation
            val refreshed = try {
                transport.refresh(current.refreshToken)
            } catch (e: AuthException) {
                if (e.failure == AuthFailure.SESSION_EXPIRED) {
                    clearLocalSession()
                    _state.value = AuthState.ReauthRequired(ReauthReason.REFRESH_REVOKED)
                }
                throw e
            }
            if (generation != startGeneration ||
                refreshed.accountId != current.accountId
            ) {
                // Account switched while refreshing: discard, never adopt.
                throw AuthException(AuthFailure.SESSION_EXPIRED)
            }
            val merged = refreshed.copy(
                authenticatedAtEpochMs = current.authenticatedAtEpochMs,
            )
            sessionStore.save(merged)
            _state.value = AuthState.SignedIn(merged)
            merged
        }
    }

    /** Local tokens die even if the network call fails. */
    suspend fun signOut(scope: SignOutScope = SignOutScope.LOCAL) {
        val session = currentSession
        generation++
        try {
            if (session != null && profileProvider() == ProfileKind.ACCOUNT) {
                transport.signOut(session.accessToken, scope)
            }
        } finally {
            clearLocalSession()
            _state.value = AuthState.SignedOut
        }
    }

    /**
     * Account switch A→B: stop everything account-scoped first, then
     * sign in fresh. The caller must also stop sync/realtime and clear
     * account-scoped caches (integration contract); the generation bump
     * here invalidates any in-flight completion from account A.
     */
    suspend fun switchAccount(email: String, password: String) {
        generation++
        clearLocalSession()
        _state.value = AuthState.ReauthRequired(ReauthReason.ACCOUNT_SWITCHED)
        signIn(email, password)
    }

    suspend fun changePassword(newPassword: String, confirm: String) {
        requireAccountAccess(requiresSession = true)
        val session = currentSession
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        if (!session.hasRecentAuth(clock())) {
            throw AuthException(AuthFailure.REAUTH_REQUIRED)
        }
        CredentialPolicy.passwordProblem(newPassword)?.let { throw AuthException(it) }
        if (newPassword != confirm) {
            throw AuthException(AuthFailure.CONFIRMATION_MISMATCH)
        }
        transport.updatePassword(session.accessToken, newPassword)
    }

    /**
     * Account deletion. Requires recent re-auth and the typed
     * confirmation phrase (UI collects both; the repository re-checks).
     * [DeletionOutcome.RpcMissing] / [DeletionOutcome.Unproven] surface
     * as [AuthFailure.DELETION_UNPROVEN] with the session left intact —
     * erasure is never faked (audit §9 no-ship list).
     */
    suspend fun deleteAccount(typedConfirmation: String) {
        requireAccountAccess(requiresSession = true)
        val session = currentSession
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        if (!session.hasRecentAuth(clock())) {
            throw AuthException(AuthFailure.REAUTH_REQUIRED)
        }
        if (typedConfirmation.trim() != DELETE_CONFIRMATION_PHRASE) {
            throw AuthException(AuthFailure.CONFIRMATION_MISMATCH)
        }
        when (transport.deleteAccount(session.accessToken)) {
            DeletionOutcome.Deleted -> {
                generation++
                clearLocalSession()
                _state.value = AuthState.SignedOut
            }
            DeletionOutcome.RpcMissing, DeletionOutcome.Unproven ->
                throw AuthException(AuthFailure.DELETION_UNPROVEN)
        }
    }

    private fun adopt(session: Session) {
        generation++
        // A live session supersedes any pending email flow.
        pendingAuthStore.clear()
        sessionStore.save(session)
        _state.value = AuthState.SignedIn(session)
    }

    private fun clearLocalSession() {
        sessionStore.clear()
        pendingAuthStore.clear()
    }

    private fun newPending(flow: AuthFlow): PendingAuth = PendingAuth(
        flow = flow,
        verifier = Pkce.newVerifier(),
        state = Pkce.newState(),
        createdAtEpochMs = clock(),
    )

    companion object {
        const val DELETE_CONFIRMATION_PHRASE = "DELETE"
    }
}
