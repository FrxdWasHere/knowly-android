package io.github.frxdwashere.knowly.core.identity

import java.io.IOException
import java.io.InputStream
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
 * A response body past [IdentityLimits.MAX_HTTP_RESPONSE_BYTES].
 * An [IOException] so every transport treats it as a failed call
 * (fail-closed: no partial body is ever parsed or applied).
 */
class HttpResponseTooLargeException(
    val status: Int,
    val maxBytes: Int,
) : IOException("cloud response exceeds $maxBytes byte ceiling (HTTP $status)")

/**
 * HttpURLConnection implementation. Redirects are NOT followed
 * automatically (an auth endpoint must never bounce a token-bearing
 * request to another origin), cleartext is refused, timeouts are
 * bounded so a hung network cannot wedge sync, and the response
 * body is capped while reading (IdentityLimits
 * .MAX_HTTP_RESPONSE_BYTES) so a hostile/broken endpoint cannot
 * OOM the app with an endless body. The manifest's network
 * security config refuses cleartext and user CAs as a second layer.
 */
class UrlConnectionHttpExecutor(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
    private val maxResponseBytes: Int = IdentityLimits.MAX_HTTP_RESPONSE_BYTES,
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
                if (connection.contentLengthLong > maxResponseBytes) {
                    throw HttpResponseTooLargeException(status, maxResponseBytes)
                }
                val body = stream?.use {
                    readResponseBody(it, status, maxResponseBytes)
                }.orEmpty()
                val headers = connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { (_, values) -> values.joinToString(",") }
                HttpResponse(status = status, body = body, headers = headers)
            } finally {
                connection.disconnect()
            }
        }
}

/**
 * Decode a response body under the byte cap, or throw
 * [HttpResponseTooLargeException] the moment the cap is exceeded —
 * the partial body is discarded, never returned for parsing.
 */
internal fun readResponseBody(
    stream: InputStream,
    status: Int,
    maxBytes: Int,
): String {
    val bytes = readStreamCapped(stream, maxBytes)
        ?: throw HttpResponseTooLargeException(status, maxBytes)
    return String(bytes, Charsets.UTF_8)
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
