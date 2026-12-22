package io.github.frxdwashere.knowly.core.identity

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Adapter boundary for account operations (audit §5.1). Two
 * implementations: [FakeAuthTransport] (in-memory, the default in
 * tests/debug/demo — it cannot touch a network) and
 * [SupabaseAuthTransport] (real REST code, unconstructable until the
 * ACCOUNT gate opens with recorded harness evidence).
 *
 * Passwords pass through exactly once, to the transport; they are
 * never stored, logged, or placed in state.
 */
interface AuthTransport {
    /** Returns a session, or null when mailbox confirmation is required. */
    suspend fun signUp(
        email: String,
        password: String,
        pkceChallenge: String,
        redirectTo: String,
    ): Session?

    suspend fun signIn(email: String, password: String): Session

    /**
     * Enumeration-safe: always succeeds from the caller's view. The
     * fresh PKCE challenge + redirect ride along so the resent email
     * returns to the app as a code, exactly like the first one —
     * without them GoTrue falls back to the Site URL / implicit
     * fragment, which this app rejects by design.
     */
    suspend fun resendConfirmation(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    )

    /** Enumeration-safe: always succeeds from the caller's view. */
    suspend fun requestPasswordReset(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    )

    suspend fun exchangeCode(code: String, verifier: String): Session

    /** Rotating refresh: the presented token dies on use. */
    suspend fun refresh(refreshToken: String): Session

    suspend fun signOut(accessToken: String, scope: SignOutScope)

    suspend fun updatePassword(accessToken: String, newPassword: String)

    /** Never fakes success: see [DeletionOutcome]. */
    suspend fun deleteAccount(accessToken: String): DeletionOutcome
}

/**
 * In-memory auth server for tests, previews, and the local demo. It
 * models the security-relevant server behaviours the client depends
 * on: confirmation gating, enumeration-safe errors, refresh rotation
 * with reuse detection (replaying a rotated token revokes the whole
 * session family), and a deletable/missing delete RPC.
 */
class FakeAuthTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    var confirmationRequired: Boolean = true,
    var deleteRpcPresent: Boolean = true,
) : AuthTransport {

    /** Every call increments this; demo zero-network tests assert on it. */
    var requestCount: Int = 0
        private set

    /** When true, the next call fails as a network error (once). */
    var failNextWithNetwork: Boolean = false

    private data class FakeUser(
        val accountId: AccountId,
        val email: String,
        var password: String,
        var confirmed: Boolean,
    )

    private val usersByEmail = mutableMapOf<String, FakeUser>()
    private val liveRefreshTokens = mutableMapOf<String, AccountId>()
    private val rotatedRefreshTokens = mutableSetOf<String>()
    private val pendingCodes = mutableMapOf<String, String>() // code -> email
    private var sequence = 0

    private fun gate() {
        requestCount++
        if (failNextWithNetwork) {
            failNextWithNetwork = false
            throw AuthException(AuthFailure.NETWORK)
        }
    }

    private fun newSession(user: FakeUser, authenticatedAt: Long): Session {
        sequence++
        val refresh = "fake-refresh-$sequence"
        liveRefreshTokens[refresh] = user.accountId
        return Session(
            accountId = user.accountId,
            email = user.email,
            accessToken = "fake-access-$sequence",
            refreshToken = refresh,
            expiresAtEpochMs = clock() + 60 * 60_000,
            authenticatedAtEpochMs = authenticatedAt,
        )
    }

    /** Test hook: simulate the user clicking the confirmation link. */
    fun confirmEmail(email: String) {
        usersByEmail[email.trim().lowercase()]?.confirmed = true
    }

    /** Test hook: mint a one-time PKCE code as the mail link would carry. */
    fun issueCode(email: String): String {
        sequence++
        val code = "fake-code-$sequence"
        pendingCodes[code] = email.trim().lowercase()
        return code
    }

    override suspend fun signUp(
        email: String,
        password: String,
        pkceChallenge: String,
        redirectTo: String,
    ): Session? {
        gate()
        val normalized = email.trim().lowercase()
        CredentialPolicy.passwordProblem(password)?.let { throw AuthException(it) }
        val existing = usersByEmail[normalized]
        if (existing != null) {
            // Enumeration-safe: indistinguishable from a fresh sign-up
            // that needs confirmation.
            return if (confirmationRequired) null else newSession(existing, clock())
        }
        sequence++
        val user = FakeUser(
            accountId = AccountId("fake-account-$sequence"),
            email = normalized,
            password = password,
            confirmed = !confirmationRequired,
        )
        usersByEmail[normalized] = user
        return if (confirmationRequired) null else newSession(user, clock())
    }

    override suspend fun signIn(email: String, password: String): Session {
        gate()
        val user = usersByEmail[email.trim().lowercase()]
        if (user == null || user.password != password || !user.confirmed) {
            throw AuthException(AuthFailure.INVALID_CREDENTIALS_OR_UNCONFIRMED)
        }
        return newSession(user, clock())
    }

    override suspend fun resendConfirmation(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    ) {
        gate()
    }

    override suspend fun requestPasswordReset(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    ) {
        gate()
    }

    override suspend fun exchangeCode(code: String, verifier: String): Session {
        gate()
        val email = pendingCodes.remove(code)
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        val user = usersByEmail[email]
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        user.confirmed = true
        return newSession(user, clock())
    }

    override suspend fun refresh(refreshToken: String): Session {
        gate()
        if (refreshToken in rotatedRefreshTokens) {
            // Reuse of a rotated token = probable theft: revoke family.
            val account = liveRefreshTokens.values.firstOrNull()
            liveRefreshTokens.entries.removeAll { it.value == account }
            throw AuthException(AuthFailure.SESSION_EXPIRED)
        }
        val accountId = liveRefreshTokens.remove(refreshToken)
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        rotatedRefreshTokens += refreshToken
        val user = usersByEmail.values.firstOrNull { it.accountId == accountId }
            ?: throw AuthException(AuthFailure.SESSION_EXPIRED)
        // Refresh does not refresh password-proof freshness.
        return newSession(user, authenticatedAt = 0L)
    }

    override suspend fun signOut(accessToken: String, scope: SignOutScope) {
        gate()
        if (scope == SignOutScope.GLOBAL) {
            liveRefreshTokens.clear()
        }
    }

    override suspend fun updatePassword(accessToken: String, newPassword: String) {
        gate()
        CredentialPolicy.passwordProblem(newPassword)?.let { throw AuthException(it) }
    }

    override suspend fun deleteAccount(accessToken: String): DeletionOutcome {
        gate()
        if (!deleteRpcPresent) return DeletionOutcome.RpcMissing
        // The fake models a complete deletion of its own records only;
        // it proves nothing about the live backend (audit §7 DEL-31…33).
        usersByEmail.clear()
        liveRefreshTokens.clear()
        return DeletionOutcome.Deleted
    }
}

/**
 * Real Supabase Auth REST transport. Construction is the gate: without
 * the ACCOUNT flag, recorded harness evidence, and a valid public
 * config this throws [GateClosedException] before any socket exists.
 * Use [createOrNull] at wiring time so a closed gate simply means the
 * account UI is absent.
 *
 * Endpoints follow the documented GoTrue REST API with PKCE
 * (`flowType: "pkce"` on web). Live behaviour (confirmation policy,
 * rate limits, redirect allowlist) is unproven until blockers B1/B3
 * close and the AUTH harness cases pass — that is exactly what the
 * gate encodes.
 */
class SupabaseAuthTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : AuthTransport {

    init {
        NetworkPolicy.requireConstructable(CloudFeature.ACCOUNT, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private suspend fun post(
        path: String,
        body: JsonObject,
        accessToken: String? = null,
    ): HttpResponse = http.execute(
        HttpRequest(
            method = "POST",
            url = "$base$path",
            headers = supabaseHeaders(config, accessToken),
            body = body.toString(),
        ),
    )

    override suspend fun signUp(
        email: String,
        password: String,
        pkceChallenge: String,
        redirectTo: String,
    ): Session? {
        val response = post(
            "/auth/v1/signup?redirect_to=${urlEncode(redirectTo)}",
            buildJsonObject {
                put("email", email.trim())
                put("password", password)
                put("code_challenge", pkceChallenge)
                put("code_challenge_method", "s256")
            },
        )
        throwOnFailure(response)
        // With confirmation required the response has no session.
        return parseSessionOrNull(response.body)
    }

    override suspend fun signIn(email: String, password: String): Session {
        val response = post(
            "/auth/v1/token?grant_type=password",
            buildJsonObject {
                put("email", email.trim())
                put("password", password)
            },
        )
        if (response.status == 400 || response.status == 401) {
            throw AuthException(AuthFailure.INVALID_CREDENTIALS_OR_UNCONFIRMED)
        }
        throwOnFailure(response)
        return parseSession(response.body)
    }

    override suspend fun resendConfirmation(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    ) {
        // Enumeration-safe: result is intentionally ignored.
        runCatching {
            post(
                "/auth/v1/resend?redirect_to=${urlEncode(redirectTo)}",
                buildJsonObject {
                    put("type", "signup")
                    put("email", email.trim())
                    put("code_challenge", pkceChallenge)
                    put("code_challenge_method", "s256")
                },
            )
        }
    }

    override suspend fun requestPasswordReset(
        email: String,
        pkceChallenge: String,
        redirectTo: String,
    ) {
        runCatching {
            post(
                "/auth/v1/recover?redirect_to=${urlEncode(redirectTo)}",
                buildJsonObject {
                    put("email", email.trim())
                    put("code_challenge", pkceChallenge)
                    put("code_challenge_method", "s256")
                },
            )
        }
    }

    override suspend fun exchangeCode(code: String, verifier: String): Session {
        val response = post(
            "/auth/v1/token?grant_type=pkce",
            buildJsonObject {
                put("auth_code", code)
                put("code_verifier", verifier)
            },
        )
        if (response.status in 400..499) {
            throw AuthException(AuthFailure.SESSION_EXPIRED)
        }
        throwOnFailure(response)
        return parseSession(response.body)
    }

    override suspend fun refresh(refreshToken: String): Session {
        val response = post(
            "/auth/v1/token?grant_type=refresh_token",
            buildJsonObject { put("refresh_token", refreshToken) },
        )
        if (response.status in 400..499) {
            throw AuthException(AuthFailure.SESSION_EXPIRED)
        }
        throwOnFailure(response)
        // Password-proof freshness is preserved by the repository,
        // which knows the previous session; 0 marks "not re-proven".
        return parseSession(response.body, authenticatedAt = 0L)
    }

    override suspend fun signOut(accessToken: String, scope: SignOutScope) {
        val scopeParam = if (scope == SignOutScope.GLOBAL) "global" else "local"
        post("/auth/v1/logout?scope=$scopeParam", buildJsonObject {}, accessToken)
    }

    override suspend fun updatePassword(accessToken: String, newPassword: String) {
        val response = http.execute(
            HttpRequest(
                method = "PUT",
                url = "$base/auth/v1/user",
                headers = supabaseHeaders(config, accessToken),
                body = buildJsonObject { put("password", newPassword) }.toString(),
            ),
        )
        if (response.status == 422) throw AuthException(AuthFailure.WEAK_PASSWORD)
        throwOnFailure(response)
    }

    override suspend fun deleteAccount(accessToken: String): DeletionOutcome {
        val response = runCatching {
            post("/rest/v1/rpc/delete_my_account", buildJsonObject {}, accessToken)
        }.getOrNull() ?: return DeletionOutcome.Unproven
        return when {
            response.isSuccess -> DeletionOutcome.Deleted
            // PostgREST: function not in schema cache / not found.
            response.status == 404 -> DeletionOutcome.RpcMissing
            else -> DeletionOutcome.Unproven
        }
    }

    private fun throwOnFailure(response: HttpResponse) {
        when {
            response.isSuccess -> Unit
            response.status == 429 -> throw AuthException(AuthFailure.RATE_LIMITED)
            response.status == 422 -> throw AuthException(AuthFailure.WEAK_PASSWORD)
            response.status >= 500 -> throw AuthException(AuthFailure.NETWORK)
            else -> throw AuthException(AuthFailure.UNKNOWN)
        }
    }

    private fun parseSessionOrNull(body: String): Session? {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return null
        if (root["access_token"] == null) return null
        return parseSession(body)
    }

    private fun parseSession(body: String, authenticatedAt: Long = clock()): Session {
        val root = Json.parseToJsonElement(body).jsonObject
        val user = root["user"]?.jsonObject
            ?: throw AuthException(AuthFailure.UNKNOWN)
        val expiresIn = root["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600
        return Session(
            accountId = AccountId(
                user["id"]?.jsonPrimitive?.content
                    ?: throw AuthException(AuthFailure.UNKNOWN),
            ),
            email = user["email"]?.jsonPrimitive?.content.orEmpty(),
            accessToken = root["access_token"]?.jsonPrimitive?.content
                ?: throw AuthException(AuthFailure.UNKNOWN),
            refreshToken = root["refresh_token"]?.jsonPrimitive?.content
                ?: throw AuthException(AuthFailure.UNKNOWN),
            expiresAtEpochMs = clock() + expiresIn * 1000,
            authenticatedAtEpochMs = authenticatedAt,
        )
    }

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    companion object {
        /** Null when the gate is closed — account UI stays absent. */
        fun createOrNull(
            config: CloudConfig?,
            gates: FeatureGates,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): SupabaseAuthTransport? {
            if (config == null) return null
            return runCatching { SupabaseAuthTransport(config, gates, http) }.getOrNull()
        }
    }
}
