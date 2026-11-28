package app.cinder.module.offline

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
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
 *   GET  /cinder/status             the model and what it can do (`offline status`)
 *   POST /cinder/test               tries the model out (`offline test`), as lines of text
 *   POST /cinder/download?MODEL     has AICore fetch a model (`offline download`), as lines of progress
 *   POST /cinder/warm?MODEL         has AICore load a model, as claude-offline starts
 *   GET  /cinder/online             whether the phone has a working connection (the offline guard asks, at each command)
 *   POST /cinder/set?key=value      a setting (`offline set`)
 *   POST /cinder/replay?HOW         the last request answered with nothing, given to the model again (`offline check empty`)
 *
 * One request per connection, and the model takes one at a time: the engine queues the rest.
 */
class Bridge(private val engine: Engine, private val log: (String) -> Unit) {
    private val server = ServerSocket(0, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    val port: Int get() = server.localPort
    val token: String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun start() {
        thread(name = "offline-bridge", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: SocketException) { break }
                thread(name = "offline-request", isDaemon = true) {
                    socket.use { runCatching { serve(it) }.onFailure { e -> log("request failed: $e") } }
                }
            }
        }
    }

    fun stop() = runCatching { server.close() }

    private class Request(val method: String, val path: String, val query: String, val headers: Map<String, String>, val body: ByteArray)

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true   // events are small and should arrive as they're written
        val out = socket.getOutputStream()
        val request = read(socket.getInputStream()) ?: return out.send(400, "invalid_request_error", "not an HTTP request the bridge reads")
        // Before anything else, and without saying which part was wrong.
        val given = request.headers["authorization"]?.removePrefix("Bearer ")?.trim() ?: request.headers["x-api-key"].orEmpty()
        if (!MessageDigest.isEqual(given.toByteArray(), token.toByteArray()))
            return out.send(401, "authentication_error", "this isn't the bridge's token: start Claude Code with claude-offline")
        when ("${request.method} ${request.path}") {
            "POST /v1/messages" -> messages(request, out)
            "POST /v1/messages/count_tokens" ->
                out.json(JSONObject().put("input_tokens", engine.count(Chat.parse(JSONObject(String(request.body))))))
            "GET /cinder/status" -> out.json(engine.status())
            "GET /cinder/online" -> out.json(JSONObject().put("online", engine.online()))
            "POST /cinder/test", "POST /cinder/download" -> {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nConnection: close\r\n\r\n".toByteArray())
                // A closed terminal ends it at its next line.
                val line = { line: String -> out.write("$line\n".toByteArray()); out.flush() }
                if (request.path.endsWith("test")) engine.test(line) else engine.download(request.query, line)
            }
            "POST /cinder/warm" -> {
                out.json(JSONObject().put("message", "warming"))
                engine.warm(request.query)
            }
            "POST /cinder/set" -> {
                val (key, value) = request.query.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                out.json(JSONObject().put("message", engine.set(key, value)))
            }
            "POST /cinder/replay" -> out.json(engine.replay(request.query))
            else -> out.send(404, "not_found_error", "the offline bridge has no ${request.method} ${request.path}")
        }
    }

    private fun messages(request: Request, out: OutputStream) {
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
        // The model can take a minute over a long prompt before its first word, and longer queued behind another request.
        val pinger = thread(name = "offline-ping", isDaemon = true) {
            runCatching { while (true) { Thread.sleep(PING_MS); reply.ping() } }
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

    /** One request: its line, headers and body, by Content-Length or chunked. Null if it isn't one, or is too big. */
    private fun read(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        var state = 0   // how much of \r\n\r\n has been seen
        while (state < 4) {
            val b = input.read()
            if (b < 0 || head.size() > MAX_HEAD) return null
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
        val body = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunked(input) ?: return null
            else -> {
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length < 0 || length > MAX_BODY) return null
                exactly(input, length) ?: return null
            }
        }
        return Request(method, target.substringBefore('?'), target.substringAfter('?', ""), headers, body)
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

    private fun OutputStream.json(body: JSONObject) { write(Reply.httpJson(200, body).toByteArray()); flush() }

    private fun OutputStream.send(status: Int, type: String, message: String) {
        val body = JSONObject().put("type", "error").put("error", JSONObject().put("type", type).put("message", message))
        write(Reply.httpJson(status, body).toByteArray())
        flush()
    }

    private companion object {
        const val MAX_HEAD = 64 shl 10
        const val MAX_BODY = 64 shl 20   // a long conversation with files read into it is a few MB
        const val PING_MS = 10_000L
    }
}
