package app.airplanemodecode.module.offline

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Anthropic's Messages API on 127.0.0.1, answered by an [Engine]: what Claude Code is pointed at
 * (ANTHROPIC_BASE_URL) to run on the phone's own model. Claude Code only speaks HTTP, so unlike rish
 * this can't be a Unix socket in app-private storage, and any app on the phone can connect to a
 * loopback port. So every request has to carry [token], made fresh each time the bridge starts and
 * handed to the sandbox in a file only this app can read.
 *
 *   POST /v1/messages               a conversation, answered as a stream of events (or one message)
 *   POST /v1/messages/count_tokens  its size, as the model counts it
 *   GET  /bridge/status             the model and what it can do (`offline status`)
 *   POST /bridge/test               tries the model out (`offline test`), as lines of text
 *   POST /bridge/download?MODEL     has AICore fetch a model (`offline download`), as lines of progress
 *   POST /bridge/warm?MODEL         has AICore load a model, as claude-offline starts
 *   GET  /bridge/online             whether the phone has a working connection (the offline guard asks, at each command)
 *   POST /bridge/set?key=value      a setting (`offline set`)
 *
 * One request per connection, and the model takes one at a time: the engine queues the rest. Since any app
 * can connect, nothing is read past a request's headers until its token has been seen, a connection that
 * sends nothing is dropped, and there are only so many at once.
 */
internal class Bridge(
    private val engine: Engine,
    /** How long a connection has to send its request's line and headers, in all: any app on the phone can connect. */
    private val readMs: Int = READ_MS,
    private val log: (String) -> Unit,
) {
    private val server = ServerSocket(0, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    val port: Int get() = server.localPort
    val token: String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private val open: MutableSet<Socket> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val slots = java.util.concurrent.Semaphore(CONNECTIONS)

    fun start() {
        thread(name = "offline-bridge", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: java.io.IOException) {
                    // Closed, or out of something for a moment (file descriptors): only the first ends the bridge.
                    if (server.isClosed) break
                    log("couldn't take a connection: $e")
                    Thread.sleep(200)
                    continue
                }
                // More at once than Claude Code and the helpers ever make is someone else's doing: turned away.
                if (!slots.tryAcquire()) { runCatching { socket.close() }; continue }
                try {
                    thread(name = "offline-request", isDaemon = true) {
                        open += socket
                        try {
                            socket.use { runCatching { serve(it) }.onFailure { e -> log("request failed: $e") } }
                        } finally {
                            open -= socket
                            slots.release()
                        }
                    }
                } catch (e: Throwable) {   // no thread to be had
                    slots.release()
                    runCatching { socket.close() }
                    log("couldn't serve a connection: $e")
                }
            }
        }
    }

    /** Stops listening, and hangs up on whatever is being answered: the engine takes that as its client gone, and stops the model. */
    fun stop() {
        runCatching { server.close() }
        open.toList().forEach { runCatching { it.close() } }
    }

    private class Request(val method: String, val path: String, val query: String, val headers: Map<String, String>, var body: ByteArray = ByteArray(0))

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true   // events are small and should arrive as they're written
        socket.soTimeout = readMs   // for the request: a connection that sends none isn't kept
        val input = socket.getInputStream()
        val out = socket.getOutputStream()
        val request = head(input) ?: return out.send(400, "invalid_request_error", "not an HTTP request the bridge reads")
        // Before anything else (the body isn't so much as made room for), and without saying which part was wrong.
        val given = request.headers["authorization"]?.removePrefix("Bearer ")?.trim() ?: request.headers["x-api-key"].orEmpty()
        if (!MessageDigest.isEqual(given.toByteArray(), token.toByteArray())) {
            // What little body there may be is let arrive first, so that the answer isn't lost to a reset connection.
            socket.soTimeout = 2_000
            runCatching { skip(input, minOf(request.headers["content-length"]?.toLongOrNull() ?: 0, MAX_HEAD.toLong())) }
            return out.send(401, "authentication_error", "this isn't the bridge's token: start Claude Code with claude-offline")
        }
        request.body = body(input, request.headers) ?: return out.send(400, "invalid_request_error", "the request's body is cut short, or too big for the bridge")
        socket.soTimeout = 0   // the answer takes as long as the model does
        when ("${request.method} ${request.path}") {
            "POST /v1/messages" -> messages(request, input, out)
            "POST /v1/messages/count_tokens" -> {
                val chat = try {
                    Chat.parse(JSONObject(String(request.body)))
                } catch (e: Exception) {
                    return out.send(400, "invalid_request_error", "couldn't read the request: ${e.message}")
                }
                out.json(JSONObject().put("input_tokens", engine.count(chat)))
            }
            "GET /bridge/status" -> out.json(engine.status())
            "GET /bridge/online" -> out.json(JSONObject().put("online", engine.online()))
            "POST /bridge/test" -> out.lines { engine.test(it) }
            "POST /bridge/download" -> out.lines { engine.download(request.query, it) }
            "POST /bridge/warm" -> {
                out.json(JSONObject().put("message", "warming"))
                engine.warm(request.query)
            }
            "POST /bridge/set" -> {
                val (key, value) = request.query.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                out.json(JSONObject().put("message", engine.set(key, value)))
            }
            else -> out.send(404, "not_found_error", "the offline bridge has no ${request.method} ${request.path}")
        }
    }

    private fun messages(request: Request, input: InputStream, out: OutputStream) {
        val chat = try {
            Chat.parse(JSONObject(String(request.body)))
        } catch (e: Exception) {
            return out.send(400, "invalid_request_error", "couldn't read the request: ${e.message}")
        }
        val reply = Reply(out, chat.stream, chat.model)
        if (chat.turns.isEmpty()) return reply.error("invalid_request_error", "the request has no messages")
        // Claude Code's start-up probe (one token of "quota"): nothing worth waking the model for.
        if (chat.maxTokens <= 1) return reply.finish("max_tokens", 1)
        // The engine starts the reply once it knows the request fits: one that doesn't is refused with a
        // status Claude Code can act on, which it couldn't be after the reply had begun.
        // The model can take a minute over a long prompt before its first word: once the reply has begun, pings keep the connection up.
        val pinger = thread(name = "offline-ping", isDaemon = true) {
            runCatching { while (true) { Thread.sleep(PING_MS); reply.ping() } }
        }
        // Claude Code sends nothing more on this connection, so the end of what it sends is it hanging up: Esc, or
        // it has quit. The engine is told at once, wherever the request has got to (queued, being read, being
        // answered), rather than when a write next fails, which for a request the model is still reading is never.
        thread(name = "offline-watch", isDaemon = true) {
            runCatching { while (input.read() >= 0) { /* nothing is expected */ } }
            reply.abandon()
        }
        try {
            engine.answer(chat, reply)
        } catch (e: Exception) {
            log("couldn't answer: $e")
            reply.error("api_error", "the offline bridge failed: ${e.message ?: e}")
        } finally {
            pinger.interrupt()
        }
    }

    /** A request's line and headers, within [readMs] of the connection, a byte at a time or not. Null if that isn't what arrives. */
    private fun head(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        val until = System.currentTimeMillis() + readMs
        var state = 0   // how much of \r\n\r\n has been seen
        while (state < 4) {
            val b = input.read()
            if (b < 0 || head.size() > MAX_HEAD || System.currentTimeMillis() > until) return null
            head.write(b)
            state = when {
                b == '\r'.code && state % 2 == 0 -> state + 1
                b == '\n'.code && state % 2 == 1 -> state + 1
                else -> 0
            }
        }
        val lines = head.toString("ISO-8859-1").split("\r\n")
        val (method, target) = lines[0].split(' ').takeIf { it.size >= 2 } ?: return null
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        // The query as the helpers send it, URL-encoded (offline set, offline get).
        val query = target.substringAfter('?', "").let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        return Request(method, target.substringBefore('?'), query, headers)
    }

    /** A request's body, by Content-Length or chunked. Null if it's cut short, or too big. */
    private fun body(input: InputStream, headers: Map<String, String>): ByteArray? {
        if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) return chunked(input)
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        return if (length < 0 || length > MAX_BODY) null else exactly(input, length)
    }

    /** Reads up to [n] bytes of [input] and keeps none of them. */
    private fun skip(input: InputStream, n: Long) {
        val buf = ByteArray(8192)
        var left = n
        while (left > 0) {
            val got = input.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
            if (got < 0) return
            left -= got
        }
    }

    private fun chunked(input: InputStream): ByteArray? {
        val body = ByteArrayOutputStream()
        while (true) {
            val size = line(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: return null
            if (size == 0) break
            if (size < 0 || body.size() + size > MAX_BODY) return null
            body.write(exactly(input, size) ?: return null)
            line(input)   // the CRLF after each chunk
        }
        while (line(input)?.isNotEmpty() == true) { /* trailers */ }
        return body.toByteArray()
    }

    /** [n] bytes of [input], or null if it ends first. (InputStream.readNBytes needs Android 13.) */
    private fun exactly(input: InputStream, n: Int): ByteArray? {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val got = input.read(buf, read, n - read)
            if (got < 0) return null
            read += got
        }
        return buf
    }

    private fun line(input: InputStream): String? {
        val out = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0 || out.length > MAX_HEAD) return null
            if (b == '\n'.code) return out.toString().trimEnd('\r')
            out.append(b.toChar())
        }
    }

    /** A plain-text answer, written a line at a time as [produce] has them. A closed terminal ends it at its next line. */
    private fun OutputStream.lines(produce: (line: (String) -> Unit) -> Unit) {
        write("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nConnection: close\r\n\r\n".toByteArray())
        produce { line -> write("$line\n".toByteArray()); flush() }
    }

    private fun OutputStream.json(body: JSONObject) { write(Reply.httpJson(200, body).toByteArray()); flush() }

    private fun OutputStream.send(status: Int, type: String, message: String) {
        val body = JSONObject().put("type", "error").put("error", JSONObject().put("type", type).put("message", message))
        write(Reply.httpJson(status, body).toByteArray())
        flush()
    }

    private companion object {
        const val MAX_HEAD = 64 shl 10
        const val MAX_BODY = 32 shl 20   // a long conversation with files and pictures in it is a few MB
        const val PING_MS = 10_000L
        const val READ_MS = 10_000
        /** Connections served at once: Claude Code makes a handful (a request, its background ones, the guard's), the helpers one each. */
        const val CONNECTIONS = 32
    }
}
