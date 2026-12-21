package io.github.frxdwashere.knowly.core.identity

/**
 * Anonymous reachability proof for the Supabase Auth endpoint.
 *
 * This is deliberately the weakest possible network call: a GET on
 * `/auth/v1/health` carrying only the public publishable key (the same
 * key every client ships), no user credentials, no session token, no
 * study data. It answers exactly one question — "does the configured
 * project answer Auth requests?" — so a build can be proven wired
 * before anyone signs in with real credentials.
 *
 * The result never carries the response body, the project URL, or the
 * key, so it is safe to surface in diagnostics/logs. Nothing runs the
 * probe automatically at startup; callers invoke it explicitly (login
 * screen diagnostics, maintainer proof), keeping config-absent and
 * local/demo use at zero network requests.
 */
sealed interface AuthProbeResult {
    /** No valid public config was compiled in; no request was made. */
    data object NotConfigured : AuthProbeResult

    /** The Auth endpoint answered; [status] is the HTTP status only. */
    data class Reachable(val status: Int) : AuthProbeResult {
        val healthy: Boolean get() = status in 200..299
    }

    /** Transport failed before an HTTP answer; class name only. */
    data class Unreachable(val failure: String) : AuthProbeResult
}

class SupabaseAuthProbe(
    private val config: CloudConfig?,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
) {
    suspend fun probe(): AuthProbeResult {
        val valid = config?.takeIf { it.isValid }
            ?: return AuthProbeResult.NotConfigured
        val base = valid.projectUrl.trimEnd('/')
        return try {
            val response = http.execute(
                HttpRequest(
                    method = "GET",
                    url = "$base/auth/v1/health",
                    headers = supabaseHeaders(valid, accessToken = null),
                ),
            )
            AuthProbeResult.Reachable(response.status)
        } catch (e: Exception) {
            // Class name only: messages can embed the URL/host, and
            // the probe result is allowed in logs/diagnostics.
            AuthProbeResult.Unreachable(e.javaClass.simpleName)
        }
    }
}
