package io.github.frxdwashere.knowly.core.identity

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Minimal HTTP boundary shared by the gated Supabase transports.
 * Keeping it an interface means request shape (headers, CAS filters,
 * private-channel descriptors) is unit-testable with zero network, and
 * the eventual supabase-kt spike (audit §5.2) can replace the
 * implementation without touching domain code.
 *
 * No request ever carries a service-role key: transports build headers
 * from [CloudConfig.publishableKey] + the user's own access token, and
 * [CloudConfig] rejects privileged keys at validation time.
 */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
) {
    /** Redacted: Authorization/apikey values never render. */
    override fun toString(): String {
        val safeHeaders = headers.keys.joinToString(",")
        return "HttpRequest($method $url headers=[$safeHeaders] body=${body?.length ?: 0} chars)"
    }
}

data class HttpResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
) {
    val isSuccess: Boolean get() = status in 200..299
}

interface HttpExecutor {
    suspend fun execute(request: HttpRequest): HttpResponse
}

/**
 * HttpURLConnection implementation. Redirects are NOT followed
 * automatically (an auth endpoint must never bounce a token-bearing
 * request to another origin), cleartext is refused, and timeouts are
 * bounded so a hung network cannot wedge sync. The app manifest has
 * no INTERNET permission until the 0.4 gate change, so even a
 * constructed transport cannot reach the network in current builds.
 */
class UrlConnectionHttpExecutor(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) : HttpExecutor {
    override suspend fun execute(request: HttpRequest): HttpResponse =
        withContext(Dispatchers.IO) {
            val url = URL(request.url)
            require(url.protocol == "https") { "cloud requests must be https" }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = request.method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                request.headers.forEach { (name, value) -> setRequestProperty(name, value) }
                if (request.body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            try {
                if (request.body != null) {
                    connection.outputStream.use {
                        it.write(request.body.toByteArray(Charsets.UTF_8))
                    }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    .orEmpty()
                val headers = connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { (_, values) -> values.joinToString(",") }
                HttpResponse(status = status, body = body, headers = headers)
            } finally {
                connection.disconnect()
            }
        }
}

/** Header set for every Supabase REST/Auth call. Never privileged. */
fun supabaseHeaders(
    config: CloudConfig,
    accessToken: String?,
    extra: Map<String, String> = emptyMap(),
): Map<String, String> = buildMap {
    put("apikey", config.publishableKey)
    put("Authorization", "Bearer ${accessToken ?: config.publishableKey}")
    put("Accept", "application/json")
    putAll(extra)
}
