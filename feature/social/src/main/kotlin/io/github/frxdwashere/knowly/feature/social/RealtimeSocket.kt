package io.github.frxdwashere.knowly.feature.social

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal WebSocket transport for the Supabase Realtime (Phoenix)
 * client. Android ships no WebSocket client and this module takes no
 * new dependency for one (strict verification metadata), so
 * [TlsWebSocket] is a small RFC 6455 client over [SSLSocket]:
 * TLS with SNI + hostname verification, HTTP Upgrade handshake with
 * `Sec-WebSocket-Accept` validation, masked client frames, fragmented
 * message reassembly, ping→pong, and a close handshake. Text frames
 * only — Phoenix vsn 1.0.0 is JSON text.
 *
 * The interface is the test seam: unit tests drive the Phoenix client
 * with a fake socket and never touch the network.
 */
interface RealtimeSocket {
    /**
     * Connect and start delivering text messages. Blocking (TLS +
     * handshake); call off the main thread. [onText] / [onClosed] may
     * fire on any thread; [onClosed] fires exactly once, with null on
     * a clean close. Throws on connect/handshake failure, in which
     * case neither callback fires.
     */
    fun connect(
        url: String,
        onText: (String) -> Unit,
        onClosed: (Throwable?) -> Unit,
    )

    /** Queue one text message. False when the socket is not open. */
    fun send(text: String): Boolean

    /** Idempotent. Sends a close frame best-effort, then closes. */
    fun close()
}

/** RFC 6455 opcodes this client speaks. */
internal object WsOpcode {
    const val CONTINUATION = 0x0
    const val TEXT = 0x1
    const val BINARY = 0x2
    const val CLOSE = 0x8
    const val PING = 0x9
    const val PONG = 0xA
}

/**
 * Encode one client frame. Client frames MUST be masked (RFC 6455
 * §5.3); [mask] is 4 bytes. Pure function so tests can pin the wire
 * format.
 */
internal fun encodeClientFrame(
    opcode: Int,
    payload: ByteArray,
    mask: ByteArray,
    fin: Boolean = true,
): ByteArray {
    require(mask.size == 4) { "mask must be 4 bytes" }
    val out = ByteArrayOutputStream(payload.size + 14)
    out.write((if (fin) 0x80 else 0x00) or opcode)
    when {
        payload.size < 126 -> out.write(0x80 or payload.size)
        payload.size <= 0xFFFF -> {
            out.write(0x80 or 126)
            out.write(payload.size ushr 8)
            out.write(payload.size)
        }
        else -> {
            out.write(0x80 or 127)
            var shift = 56
            while (shift >= 0) {
                out.write((payload.size.toLong() ushr shift).toInt())
                shift -= 8
            }
        }
    }
    out.write(mask)
    for (i in payload.indices) {
        out.write(payload[i].toInt() xor mask[i % 4].toInt())
    }
    return out.toByteArray()
}

/** One decoded frame (payload already unmasked). */
internal class WsFrame(val fin: Boolean, val opcode: Int, val payload: ByteArray)

/**
 * Streaming frame decoder: feed bytes as they arrive, get complete
 * frames back. Rejects oversized payloads and RSV bits (no extensions
 * are negotiated, so any RSV bit is a protocol error).
 */
internal class WsFrameDecoder(
    private val maxPayloadBytes: Int = MAX_WS_MESSAGE_BYTES,
) {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<WsFrame> {
        if (length > 0) buffer += bytes.copyOf(length)
        val frames = mutableListOf<WsFrame>()
        while (true) {
            val frame = tryDecode() ?: break
            frames += frame
        }
        return frames
    }

    private fun tryDecode(): WsFrame? {
        if (buffer.size < 2) return null
        val b0 = buffer[0].toInt() and 0xFF
        val b1 = buffer[1].toInt() and 0xFF
        if (b0 and 0x70 != 0) throw IOException("websocket RSV bits set")
        val fin = b0 and 0x80 != 0
        val opcode = b0 and 0x0F
        val masked = b1 and 0x80 != 0
        var length = (b1 and 0x7F).toLong()
        var offset = 2
        when (length) {
            126L -> {
                if (buffer.size < offset + 2) return null
                length = ((buffer[offset].toInt() and 0xFF) shl 8 or
                    (buffer[offset + 1].toInt() and 0xFF)).toLong()
                offset += 2
            }
            127L -> {
                if (buffer.size < offset + 8) return null
                length = 0
                repeat(8) {
                    length = (length shl 8) or
                        (buffer[offset + it].toInt() and 0xFF).toLong()
                }
                offset += 8
            }
        }
        if (length < 0 || length > maxPayloadBytes) {
            throw IOException("websocket frame too large")
        }
        val mask = if (masked) {
            if (buffer.size < offset + 4) return null
            buffer.copyOfRange(offset, offset + 4).also { offset += 4 }
        } else {
            null
        }
        if (buffer.size < offset + length) return null
        val payload = buffer.copyOfRange(offset, offset + length.toInt())
        if (mask != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        buffer = buffer.copyOfRange(offset + length.toInt(), buffer.size)
        return WsFrame(fin, opcode, payload)
    }
}

internal const val MAX_WS_MESSAGE_BYTES: Int = 1_048_576

/** `Sec-WebSocket-Accept` value for [key] (RFC 6455 §1.3). */
internal fun webSocketAccept(key: String): String {
    val digest = MessageDigest.getInstance("SHA-1")
        .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
    return Base64.getEncoder().encodeToString(digest)
}

/**
 * Production [RealtimeSocket]: wss:// only. A plaintext ws:// URL is
 * refused outright — the socket carries the user's JWT in join
 * payloads, so it never travels unencrypted.
 */
class TlsWebSocket(
    private val connectTimeoutMs: Int = 15_000,
    private val random: SecureRandom = SecureRandom(),
) : RealtimeSocket {

    private val lock = Any()
    private var socket: SSLSocket? = null
    private var output: OutputStream? = null
    private var closed = false
    private var closeNotified = false
    private var onClosed: ((Throwable?) -> Unit)? = null

    override fun connect(
        url: String,
        onText: (String) -> Unit,
        onClosed: (Throwable?) -> Unit,
    ) {
        val uri = URI(url)
        require(uri.scheme == "wss") { "realtime socket must be wss" }
        val host = requireNotNull(uri.host) { "realtime url needs a host" }
        val port = if (uri.port == -1) 443 else uri.port
        val path = buildString {
            append(uri.rawPath.ifEmpty { "/" })
            uri.rawQuery?.let { append('?').append(it) }
        }
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket() as SSLSocket
        try {
            ssl.soTimeout = connectTimeoutMs
            ssl.connect(java.net.InetSocketAddress(host, port), connectTimeoutMs)
            ssl.sslParameters = SSLParameters().apply {
                serverNames = listOf(SNIHostName(host))
                endpointIdentificationAlgorithm = "HTTPS"
            }
            ssl.startHandshake()
            val out = ssl.outputStream
            val input = BufferedInputStream(ssl.inputStream)
            val keyBytes = ByteArray(16).also { random.nextBytes(it) }
            val key = Base64.getEncoder().encodeToString(keyBytes)
            val request = buildString {
                append("GET ").append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(host)
                if (port != 443) append(':').append(port)
                append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("\r\n")
            }
            out.write(request.toByteArray(Charsets.US_ASCII))
            out.flush()
            val leftover = readHandshakeResponse(input, key)
            ssl.soTimeout = 0
            synchronized(lock) {
                socket = ssl
                output = out
                this.onClosed = onClosed
            }
            val reader = Thread({ readLoop(input, leftover, onText) }, "knowly-realtime-ws")
            reader.isDaemon = true
            reader.start()
        } catch (failure: Throwable) {
            runCatching { ssl.close() }
            throw failure
        }
    }

    /**
     * Read the HTTP response head; returns any bytes already read past
     * the header terminator (the server may pipeline the first frame).
     */
    private fun readHandshakeResponse(input: InputStream, key: String): ByteArray {
        val head = ByteArrayOutputStream()
        val terminator = byteArrayOf(13, 10, 13, 10)
        var matched = 0
        while (head.size() < 16_384) {
            val next = input.read()
            if (next == -1) throw IOException("websocket handshake EOF")
            head.write(next)
            matched = if (next.toByte() == terminator[matched]) matched + 1 else 0
            if (matched == terminator.size) break
        }
        val text = head.toString(Charsets.US_ASCII.name())
        val statusLine = text.lineSequence().firstOrNull().orEmpty()
        if (!statusLine.contains(" 101")) {
            throw IOException("websocket upgrade refused: $statusLine")
        }
        val accept = text.lineSequence()
            .firstOrNull { it.startsWith("sec-websocket-accept:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
        if (accept != webSocketAccept(key)) {
            throw IOException("websocket accept mismatch")
        }
        return ByteArray(0)
    }

    private fun readLoop(input: InputStream, leftover: ByteArray, onText: (String) -> Unit) {
        var failure: Throwable? = null
        try {
            val decoder = WsFrameDecoder()
            var fragments: ByteArrayOutputStream? = null
            var fragmentOpcode = -1
            fun handle(frame: WsFrame) {
                when (frame.opcode) {
                    WsOpcode.PING -> writeFrame(WsOpcode.PONG, frame.payload)
                    WsOpcode.PONG -> Unit
                    WsOpcode.CLOSE -> {
                        writeFrame(WsOpcode.CLOSE, ByteArray(0))
                        throw CleanClose()
                    }
                    WsOpcode.TEXT, WsOpcode.BINARY -> {
                        if (frame.fin) {
                            if (frame.opcode == WsOpcode.TEXT) {
                                onText(String(frame.payload, Charsets.UTF_8))
                            }
                        } else {
                            fragments = ByteArrayOutputStream().apply { write(frame.payload) }
                            fragmentOpcode = frame.opcode
                        }
                    }
                    WsOpcode.CONTINUATION -> {
                        val sink = fragments
                            ?: throw IOException("continuation without start frame")
                        sink.write(frame.payload)
                        if (sink.size() > MAX_WS_MESSAGE_BYTES) {
                            throw IOException("websocket message too large")
                        }
                        if (frame.fin) {
                            val payload = sink.toByteArray()
                            fragments = null
                            if (fragmentOpcode == WsOpcode.TEXT) {
                                onText(String(payload, Charsets.UTF_8))
                            }
                            fragmentOpcode = -1
                        }
                    }
                    else -> throw IOException("unknown websocket opcode ${frame.opcode}")
                }
            }
            if (leftover.isNotEmpty()) decoder.feed(leftover).forEach(::handle)
            val chunk = ByteArray(16_384)
            while (true) {
                val read = input.read(chunk)
                if (read == -1) break
                decoder.feed(chunk, read).forEach(::handle)
            }
        } catch (clean: CleanClose) {
            failure = null
        } catch (error: Throwable) {
            failure = if (isClosed()) null else error
        } finally {
            notifyClosed(failure)
            runCatching { synchronized(lock) { socket }?.close() }
        }
    }

    private class CleanClose : Exception()

    private fun isClosed(): Boolean = synchronized(lock) { closed }

    private fun notifyClosed(failure: Throwable?) {
        val callback = synchronized(lock) {
            if (closeNotified) return
            closeNotified = true
            onClosed
        }
        callback?.invoke(failure)
    }

    private fun writeFrame(opcode: Int, payload: ByteArray): Boolean {
        val mask = ByteArray(4).also { random.nextBytes(it) }
        val frame = encodeClientFrame(opcode, payload, mask)
        synchronized(lock) {
            if (closed) return false
            val out = output ?: return false
            return try {
                out.write(frame)
                out.flush()
                true
            } catch (error: IOException) {
                false
            }
        }
    }

    override fun send(text: String): Boolean =
        writeFrame(WsOpcode.TEXT, text.toByteArray(Charsets.UTF_8))

    override fun close() {
        val first = synchronized(lock) {
            if (closed) false else {
                closed = true
                true
            }
        }
        if (!first) return
        // Best-effort close frame, then drop the socket; the reader
        // loop observes EOF and fires onClosed exactly once.
        runCatching {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            synchronized(lock) {
                output?.write(encodeClientFrame(WsOpcode.CLOSE, ByteArray(0), mask))
                output?.flush()
            }
        }
        runCatching { synchronized(lock) { socket }?.close() }
        notifyClosed(null)
    }
}
