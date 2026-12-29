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
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.FilePendingAuthStore
import io.github.frxdwashere.knowly.core.identity.FileSessionStore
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
import io.github.frxdwashere.knowly.core.sync.FileRecoveryStore
import io.github.frxdwashere.knowly.core.sync.FileSyncStateStore
import io.github.frxdwashere.knowly.core.sync.InMemoryRecoveryStore
import io.github.frxdwashere.knowly.core.sync.InMemorySyncStateStore
import io.github.frxdwashere.knowly.core.sync.RecoveryStore
import io.github.frxdwashere.knowly.core.sync.SupabaseSyncTransport
import io.github.frxdwashere.knowly.core.sync.SyncCoordinator
import io.github.frxdwashere.knowly.core.sync.SyncEngine
import io.github.frxdwashere.knowly.core.sync.SyncReadiness
import io.github.frxdwashere.knowly.core.sync.SyncStateStore
import io.github.frxdwashere.knowly.feature.social.SocialRepository
import io.github.frxdwashere.knowly.feature.social.StreakRaceRepository
import io.github.frxdwashere.knowly.feature.social.SupabaseSocialTransport
import io.github.frxdwashere.knowly.feature.social.SupabaseStreakRaceTransport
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
 * The public client config arrives via BuildConfig from gradle
 * properties / environment / CI variables (see docs/SUPABASE-AUTH.md).
 * Absent, half, or invalid config (including a secret/service-role
 * key) leaves [repository] null, every operation throws
 * [AuthFailure.GATE_CLOSED], and no network request is made — that is
 * a missing-backend state, not a feature gate. With valid config,
 * ALL cloud features are live (owner ruling 2026-12-27, "Remove
 * gates"): account, sync, social, rooms, competition, realtime
 * descriptors, and share-token links reach the real Supabase backend
 * for signed-in account users. Demo/local/signed-out still make zero
 * requests; server RLS errors surface in UI.
 */
class AccountAuthGateway internal constructor(
    val config: CloudConfig?,
    private val repository: IdentityRepository?,
    private val probe: SupabaseAuthProbe,
    private val profileGate: ProfileGate,
    private val gates: FeatureGates = FeatureGates.closed(),
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    /**
     * Directory for persistent sync recovery/baseline stores
     * (no-backup files dir in production). Null only in tests,
     * where in-memory stores are used.
     */
    private val syncFilesDir: File? = null,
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
     * Sync readiness, layer by layer. Read-only, makes no request.
     * With valid config + account profile + session this is ready:
     * gates were removed 2026-12-27, no harness evidence is required.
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

    /** Active profile kind the policy checks (DEMO/LOCAL/ACCOUNT). */
    val profileKind: ProfileKind get() = profileGate.active

    /** Feature gates in force (live when configured; see [liveGates]). */
    val featureGates: FeatureGates get() = gates

    /**
     * Mark the account profile active when a session exists, so
     * sync/social policy allows live calls. Returns false for demo
     * (demo never connects) or when signed out/unconfigured. Called
     * by the shell when entering social/account surfaces signed in;
     * the local library is never uploaded by this alone.
     */
    fun activateAccountProfile(from: ProfileKind): Boolean {
        if (!isConfigured || from == ProfileKind.DEMO) return false
        if (currentSession == null) return false
        profileGate.active = ProfileKind.ACCOUNT
        return true
    }

    /**
     * Live social repository (friends/chat/rooms/duels/leagues/
     * activity/profile/share-token/report/block), or null when no
     * valid public config is compiled in. Construction makes no
     * network request; every call still requires account profile +
     * session inside the repository.
     */
    fun socialRepository(): SocialRepository? {
        val cfg = config ?: return null
        val transport = SupabaseSocialTransport.createOrNull(cfg, gates, http)
            ?: return null
        return SocialRepository(
            transport = transport,
            gates = gates,
            config = cfg,
            profileProvider = { profileGate.active },
            sessionProvider = { currentSession },
        )
    }

    /**
     * Live streak-race repository (Track AG), or null when no
     * valid public config is compiled in. The transport ctor
     * throws on invalid config/gates, so construction goes
     * through its runCatching factory. Construction makes no
     * network request; every call still requires account
     * profile + session inside the repository.
     */
    fun streakRaceRepository(): StreakRaceRepository? {
        val cfg = config ?: return null
        val transport = SupabaseStreakRaceTransport.createOrNull(
            cfg, gates, http,
        ) ?: return null
        return StreakRaceRepository(
            transport = transport,
            gates = gates,
            config = cfg,
            profileProvider = { profileGate.active },
            sessionProvider = { currentSession },
        )
    }

    // One recovery/baseline store pair per gateway, persistent in
    // production: a recovery snapshot saved before a pull must
    // survive process death, and the last-synced baseline is what
    // makes push-vs-pull-vs-conflict decidable across launches.
    private val recoveryStore: RecoveryStore by lazy {
        syncFilesDir?.let { FileRecoveryStore(it) } ?: InMemoryRecoveryStore()
    }
    private val syncStateStore: SyncStateStore by lazy {
        syncFilesDir?.let { FileSyncStateStore(it) } ?: InMemorySyncStateStore()
    }

    /**
     * Live sync engine over `user_app_state`/`user_app_state_chunks`,
     * or null when unconfigured.
     */
    fun syncEngine(): SyncEngine? {
        val cfg = config ?: return null
        val transport = SupabaseSyncTransport.createOrNull(cfg, gates, http)
            ?: return null
        return SyncEngine(
            transport = transport,
            recoveryStore = recoveryStore,
            gates = gates,
            config = cfg,
            profileProvider = { profileGate.active },
            sessionProvider = { currentSession },
        )
    }

    /**
     * Whole-library sync coordinator (explicit Sync now / conflict
     * choices), or null when unconfigured. The shell supplies the
     * local backup export/apply seam over the repository; the
     * coordinator owns conversion to the web cloud snapshot,
     * pre-sync recovery persistence, baseline tracking and
     * conflict decisions.
     */
    fun syncCoordinator(appVersion: String): SyncCoordinator? {
        val engine = syncEngine() ?: return null
        return SyncCoordinator(
            engine = engine,
            recoveryStore = recoveryStore,
            stateStore = syncStateStore,
            appVersion = appVersion,
        )
    }

    private fun requireRepository(): IdentityRepository =
        repository ?: throw AuthException(AuthFailure.GATE_CLOSED)

    /** Mutable profile the repository policy checks before every call. */
    internal class ProfileGate {
        @Volatile
        var active: ProfileKind = ProfileKind.LOCAL
    }

    companion object {
        /**
         * Live gate basis (owner ruling 2026-12-27, "Remove gates"):
         * with valid public config every cloud feature is enabled —
         * account, sync, share read/write, social, realtime, rooms,
         * competition, published decks, link preview, GIF, push.
         * No dashboard/moderation/schema/harness evidence is required.
         * Without config everything stays closed because there is no
         * backend to talk to. The evidence record names the ruling;
         * it is not harness proof.
         */
        internal fun liveGates(config: CloudConfig?): FeatureGates =
            if (config == null) FeatureGates.closed() else FeatureGates.live()

        /** Back-compat alias; gates are no longer ACCOUNT-only. */
        internal fun accountLoginGates(config: CloudConfig?): FeatureGates =
            liveGates(config)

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
            val gates = liveGates(config)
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
                syncFilesDir = File(context.noBackupFilesDir, "sync"),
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
            val gates = liveGates(config)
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
