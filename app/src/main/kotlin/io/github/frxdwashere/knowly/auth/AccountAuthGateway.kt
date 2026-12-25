package io.github.frxdwashere.knowly.auth

import android.content.Context
import io.github.frxdwashere.knowly.BuildConfig
import io.github.frxdwashere.knowly.core.identity.AesGcmSessionCodec
import io.github.frxdwashere.knowly.core.identity.AndroidKeystoreSessionKeyProvider
import io.github.frxdwashere.knowly.core.identity.AuthDeepLinkRouter
import io.github.frxdwashere.knowly.core.identity.AuthException
import io.github.frxdwashere.knowly.core.identity.AuthFailure
import io.github.frxdwashere.knowly.core.identity.AuthFlow
import io.github.frxdwashere.knowly.core.identity.AuthProbeResult
import io.github.frxdwashere.knowly.core.identity.AuthState
import io.github.frxdwashere.knowly.core.identity.CloudDiagnostics
import io.github.frxdwashere.knowly.core.identity.AuthTransport
import io.github.frxdwashere.knowly.core.identity.CallbackResult
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.FilePendingAuthStore
import io.github.frxdwashere.knowly.core.identity.FileSessionStore
import io.github.frxdwashere.knowly.core.identity.GateEvidence
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.IdentityRepository
import io.github.frxdwashere.knowly.core.identity.LiveProofReport
import io.github.frxdwashere.knowly.core.identity.LiveProofRunner
import io.github.frxdwashere.knowly.core.identity.PendingAuthStore
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import io.github.frxdwashere.knowly.core.identity.SessionStore
import io.github.frxdwashere.knowly.core.identity.SignOutScope
import io.github.frxdwashere.knowly.core.identity.SupabaseAuthProbe
import io.github.frxdwashere.knowly.core.identity.SupabaseAuthTransport
import io.github.frxdwashere.knowly.core.identity.UrlConnectionHttpExecutor
import io.github.frxdwashere.knowly.core.sync.SyncReadiness
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * App-level integration point for optional Supabase account login.
 *
 * Wiring contract for the shell/onboarding (this class owns no UI):
 * - Inject the singleton from Hilt (`AccountAuthGateway`).
 * - Render sign-in affordances only when [isConfigured]; otherwise the
 *   app is local-only and no account UI should appear.
 * - Call [beginAccountFlow] with the profile the user is leaving when
 *   they explicitly choose to sign in. Demo is refused here and again
 *   inside [IdentityRepository]; a local library is never uploaded,
 *   adopted, or merged by signing in.
 * - Forward deep links from `onCreate`/`onNewIntent`: first
 *   `beginAccountFlow(currentProfile)` (demo is refused), then
 *   `handleDeepLink(intent.dataString)`. It returns null for
 *   non-auth links. On launch, `beginAccountFlow` + [restore] is how
 *   the shell learns a persisted session exists (no network).
 * - Observe [state] for SignedOut / AwaitingConfirmation / SignedIn /
 *   ReauthRequired. Passwords pass through once and are never stored.
 *
 * Fail-closed: the public client config arrives via BuildConfig from
 * gradle properties / environment / CI variables (see
 * docs/SUPABASE-AUTH.md). Absent, half, or invalid config (including a
 * secret/service-role key) leaves [repository] null, every operation
 * throws [AuthFailure.GATE_CLOSED], and no network request is made.
 * Only the ACCOUNT feature opens, and only with valid config; sync,
 * social, realtime, and every data feature stay gated until their
 * authorization-harness evidence exists.
 */
class AccountAuthGateway internal constructor(
    val config: CloudConfig?,
    private val repository: IdentityRepository?,
    private val probe: SupabaseAuthProbe,
    private val profileGate: ProfileGate,
    private val gates: FeatureGates = FeatureGates.closed(),
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
) {
    /** True only when a valid public config was compiled in. */
    val isConfigured: Boolean get() = config != null && repository != null

    private val signedOut = MutableStateFlow<AuthState>(AuthState.SignedOut)

    /** Live auth state; permanently SignedOut when not configured. */
    val state: StateFlow<AuthState> get() = repository?.state ?: signedOut

    val currentSession: Session? get() = repository?.currentSession

    /**
     * Explicit user opt-in to the account flow. Returns false (and
     * changes nothing) for the demo profile or when not configured.
     */
    fun beginAccountFlow(from: ProfileKind): Boolean {
        if (!isConfigured || from == ProfileKind.DEMO) return false
        profileGate.active = ProfileKind.ACCOUNT
        return true
    }

    /** Leave the account flow surface; does not sign out by itself. */
    fun endAccountFlow() {
        if (currentSession == null) profileGate.active = ProfileKind.LOCAL
    }

    /** Restore a persisted session. No network, library untouched. */
    fun restore() {
        if (profileGate.active == ProfileKind.ACCOUNT) repository?.restore()
    }

    suspend fun signIn(email: String, password: String) =
        requireRepository().signIn(email, password)

    suspend fun signUp(email: String, password: String, confirm: String) =
        requireRepository().signUp(email, password, confirm)

    suspend fun resendConfirmation(email: String) =
        requireRepository().resendConfirmation(email)

    suspend fun requestPasswordReset(email: String) =
        requireRepository().requestPasswordReset(email)

    suspend fun refreshIfNeeded(force: Boolean = false): Session =
        requireRepository().refreshIfNeeded(force)

    /**
     * Set a new password. This is how a password-reset deep link
     * completes: exchanging the reset code signs the user in, and the
     * shell must then collect the new password and call this (the
     * repository enforces recent-auth + confirmation match). Also
     * usable as a signed-in password change.
     */
    suspend fun changePassword(newPassword: String, confirm: String) =
        requireRepository().changePassword(newPassword, confirm)

    suspend fun signOut(scope: SignOutScope = SignOutScope.LOCAL) {
        repository?.signOut(scope)
        profileGate.active = ProfileKind.LOCAL
    }

    /**
     * Handle an incoming deep link. Null means "not an auth link —
     * route it elsewhere". Auth links require an active account flow
     * (the email link returns to the flow this device started); a
     * rejected link never replaces an existing session.
     */
    suspend fun handleDeepLink(link: String?): CallbackResult? {
        val flow: AuthFlow = AuthDeepLinkRouter.flowFor(link) ?: return null
        if (profileGate.active != ProfileKind.ACCOUNT) {
            // The shell must beginAccountFlow(currentProfile) first;
            // a hostile link alone never activates the account flow
            // (in particular, never out of the demo profile).
            throw AuthException(AuthFailure.GATE_CLOSED)
        }
        return requireRepository().handleAuthLink(link.orEmpty(), flow)
    }

    /**
     * Anonymous Auth-endpoint reachability proof. Explicit-call only;
     * never runs at startup. [AuthProbeResult.NotConfigured] (and zero
     * requests) when no valid config is compiled in.
     */
    suspend fun probeAuthEndpoint(): AuthProbeResult = probe.probe()

    /**
     * Boolean-only cloud diagnostics for support/diagnostics
     * surfaces: config presence/validity and per-feature gate state.
     * Never carries the URL, key, email, or any token. No network.
     */
    fun diagnostics(): CloudDiagnostics = CloudDiagnostics.from(
        config = config,
        gates = gates,
        signedIn = currentSession != null,
    )

    /**
     * Why sync cannot run yet, layer by layer, plus the next proof
     * step. Read-only: evaluating readiness enables nothing and
     * makes no request. A proven login still reports
     * MISSING_EVIDENCE until the sync authorization harness passes.
     */
    fun syncReadiness(): SyncReadiness = SyncReadiness.evaluate(
        config = config,
        gates = gates,
        profile = profileGate.active,
        signedIn = currentSession != null,
    )

    /**
     * Explicit-call, read-only live proof: Auth health, server-side
     * session proof, owner-scoped sync read, anonymous sync-table
     * denial. Never runs at startup, writes nothing, opens no gate,
     * and creates no harness evidence (see LiveProofRunner). The
     * stranger step is SKIPPED in-app; it needs a disposable second
     * account in the manual harness.
     */
    suspend fun runLiveProof(): LiveProofReport =
        LiveProofRunner(config, gates, http).run(owner = currentSession)

    private fun requireRepository(): IdentityRepository =
        repository ?: throw AuthException(AuthFailure.GATE_CLOSED)

    /** Mutable profile the repository policy checks before every call. */
    internal class ProfileGate {
        @Volatile
        var active: ProfileKind = ProfileKind.LOCAL
    }

    companion object {
        /**
         * ACCOUNT-only gate basis, recorded honestly: the maintainer
         * confirmed the Supabase Auth redirect allowlist
         * (`knowly://auth/callback`, `knowly://auth/reset-password`)
         * on 2026-12-22, and supplying the public client config at
         * build time is the deliberate act that enables login. This
         * is NOT authorization-harness evidence and opens no data
         * feature: SYNC/SOCIAL/etc. still require their own harness
         * runs (see feature/social/INTEGRATION.md).
         */
        internal fun accountLoginGates(config: CloudConfig?): FeatureGates =
            if (config == null) {
                FeatureGates.closed()
            } else {
                FeatureGates(
                    enabled = setOf(CloudFeature.ACCOUNT),
                    evidence = mapOf(
                        CloudFeature.ACCOUNT to GateEvidence(
                            feature = CloudFeature.ACCOUNT,
                            harnessRunId = "maintainer-redirect-confirmation-2026-12-22" +
                                " (ACCOUNT login only; not an authorization harness)",
                            environment = "supabase-auth",
                            passedAtEpochMs = 1_797_897_600_000, // 2026-12-22 UTC
                        ),
                    ),
                )
            }

        /**
         * Production wiring from BuildConfig. Constructing this makes
         * no network request and touches no Keystore key until a
         * session/pending flow is actually used.
         */
        fun create(
            context: Context,
            projectUrl: String = BuildConfig.SUPABASE_URL,
            publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): AccountAuthGateway {
            val config = CloudConfig.fromPublicClientValues(projectUrl, publishableKey)
            val gates = accountLoginGates(config)
            val transport = SupabaseAuthTransport.createOrNull(config, gates, http)
            val profileGate = ProfileGate()
            val repository = transport?.let {
                val keyProvider = AndroidKeystoreSessionKeyProvider()
                val noBackup = context.noBackupFilesDir
                repository(
                    transport = it,
                    sessionStore = FileSessionStore(
                        File(noBackup, "session.bin"),
                        AesGcmSessionCodec(keyProvider),
                    ),
                    pendingAuthStore = FilePendingAuthStore(
                        File(noBackup, "pending-auth.bin"),
                        keyProvider,
                    ),
                    gates = gates,
                    config = config,
                    profileGate = profileGate,
                )
            }
            return AccountAuthGateway(
                config = config,
                repository = repository,
                probe = SupabaseAuthProbe(config, http),
                profileGate = profileGate,
                gates = gates,
                http = http,
            )
        }

        /** Test wiring with a fake transport; never used in production. */
        internal fun forTest(
            config: CloudConfig?,
            transport: AuthTransport?,
            sessionStore: SessionStore,
            pendingAuthStore: PendingAuthStore,
            http: HttpExecutor,
            allowFakeTransport: Boolean = true,
        ): AccountAuthGateway {
            val gates = accountLoginGates(config)
            val profileGate = ProfileGate()
            val repository = transport?.let {
                IdentityRepository(
                    transport = it,
                    sessionStore = sessionStore,
                    pendingAuthStore = pendingAuthStore,
                    gates = gates,
                    config = config,
                    profileProvider = { profileGate.active },
                    allowFakeTransportWithoutEvidence = allowFakeTransport,
                )
            }
            return AccountAuthGateway(
                config = config,
                repository = repository,
                probe = SupabaseAuthProbe(config, http),
                profileGate = profileGate,
                gates = gates,
                http = http,
            )
        }

        private fun repository(
            transport: AuthTransport,
            sessionStore: SessionStore,
            pendingAuthStore: PendingAuthStore,
            gates: FeatureGates,
            config: CloudConfig?,
            profileGate: ProfileGate,
        ) = IdentityRepository(
            transport = transport,
            sessionStore = sessionStore,
            pendingAuthStore = pendingAuthStore,
            gates = gates,
            config = config,
            profileProvider = { profileGate.active },
        )
    }
}
