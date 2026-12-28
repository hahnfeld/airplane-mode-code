package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream

/**
 * A /v1/messages response on [out]: server-sent events as Claude Code expects them when the request
 * streams, one JSON message when it doesn't. Every method may be called from any thread. Once the
 * client has gone ([gone]: a write failed, or whoever watches the connection said so, [abandon])
 * nothing more is written, and the engine is told ([onGone]) so that it can stop the model.
 */
internal class Reply(private val out: OutputStream, private val stream: Boolean, private val model: String) {
    private val id = "msg_" + newId().removePrefix("toolu_")
    private val text = StringBuilder()
    private val content = JSONArray()   // finished blocks, for the non-streaming answer
    private var index = 0
    private var open = false            // a text block is open at [index]
    private val thought = StringBuilder()
    private var thinking = false        // a thinking block is open at [index]
    private var thoughtChars = 0
    private var said = false            // the answer's text has begun
    private var started = false
    private var finished = false
    private var outputChars = 0
    private var solid = false           // something other than blank space has been written
    private val left = java.util.concurrent.atomic.AtomicBoolean()
    val gone get() = left.get()
    /** Called once, on whatever thread finds out, when the client has gone. */
    @Volatile var onGone: (() -> Unit)? = null

    /** The client has hung up: nothing more is written, and the engine is told. (Takes no lock: a write may be holding it.) */
    fun abandon() {
        if (left.compareAndSet(false, true)) runCatching { onGone?.invoke() }
    }

    /**
     * Whether the model has given the client an answer, or part of one: before that, a failed attempt can be
     * retried. Blank space is no answer (a reply of one newline is the model stopping without a word).
     */
    val answered get() = synchronized(this) { solid }
    /** How much the model has written, in characters. */
    val written get() = synchronized(this) { outputChars }

    /** Sends the response head, so the client knows it was heard while the model reads the prompt. */
    @Synchronized fun start(inputTokens: Int) {
        if (started) return
        started = true
        if (!stream) return
        raw("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n")
        event("message_start", JSONObject().put("message", JSONObject()
            .put("id", id).put("type", "message").put("role", "assistant").put("model", model)
            .put("content", JSONArray()).put("stop_reason", JSONObject.NULL).put("stop_sequence", JSONObject.NULL)
            .put("usage", usage(inputTokens, 0))))
    }

    /** Keeps the connection alive while nothing else is being sent. */
    @Synchronized fun ping() {
        if (stream && started && !finished) event("ping", JSONObject())
    }

    /** How much the model has thought, in characters: not part of what it [written]. */
    val thoughts get() = synchronized(this) { thoughtChars }

    /**
     * What the model thinks before it answers, when thinking is on: Claude Code shows it as it shows
     * Claude's own thinking, folded away. It's sent back with the conversation, and not passed on to
     * the model again ([Chat.parse] leaves thinking out).
     */
    @Synchronized fun thought(delta: String) {
        // Once the answer has begun, thinking can't be shown without cutting the answer in two around it.
        if (delta.isEmpty() || finished || said) return
        thoughtChars += delta.length
        thought.append(delta)
        if (!stream) return
        if (!thinking) {
            closeText()
            thinking = true
            event("content_block_start", JSONObject().put("index", index).put("content_block", JSONObject().put("type", "thinking").put("thinking", "")))
        }
        event("content_block_delta", JSONObject().put("index", index).put("delta", JSONObject().put("type", "thinking_delta").put("thinking", delta)))
    }

    private fun closeThought() {
        if (thought.isEmpty()) return
        // Anthropic signs its thinking, and a block without a signature isn't a whole one: this stands in for it.
        content.put(JSONObject().put("type", "thinking").put("thinking", thought.toString()).put("signature", SIGNATURE))
        thought.setLength(0)
        if (stream && thinking) {
            event("content_block_delta", JSONObject().put("index", index).put("delta", JSONObject().put("type", "signature_delta").put("signature", SIGNATURE)))
            event("content_block_stop", JSONObject().put("index", index))
        }
        thinking = false
        index++
    }

    @Synchronized fun text(delta: String) {
        if (delta.isEmpty() || finished) return
        said = true
        if (delta.isNotBlank()) solid = true
        closeThought()
        outputChars += delta.length
        text.append(delta)
        if (!stream) return
        if (!open) {
            open = true
            event("content_block_start", JSONObject().put("index", index).put("content_block", JSONObject().put("type", "text").put("text", "")))
        }
        event("content_block_delta", JSONObject().put("index", index).put("delta", JSONObject().put("type", "text_delta").put("text", delta)))
    }

    @Synchronized fun call(call: Piece.Call) {
        if (finished) return
        closeThought()
        closeText()
        val input = call.input.toString()
        solid = true
        outputChars += call.name.length + input.length
        content.put(JSONObject().put("type", "tool_use").put("id", call.id).put("name", call.name).put("input", call.input))
        if (stream) {
            event("content_block_start", JSONObject().put("index", index).put("content_block",
                JSONObject().put("type", "tool_use").put("id", call.id).put("name", call.name).put("input", JSONObject())))
            event("content_block_delta", JSONObject().put("index", index).put("delta", JSONObject().put("type", "input_json_delta").put("partial_json", input)))
            event("content_block_stop", JSONObject().put("index", index))
        }
        index++
    }

    private fun closeText() {
        if (text.isEmpty()) return
        content.put(JSONObject().put("type", "text").put("text", text.toString()))
        text.setLength(0)
        if (stream && open) event("content_block_stop", JSONObject().put("index", index))
        open = false
        index++
    }

    /** Ends the message. [stopReason] is Anthropic's: end_turn, tool_use or max_tokens. */
    @Synchronized fun finish(stopReason: String, inputTokens: Int) {
        if (finished) return
        start(inputTokens)
        closeThought()
        closeText()
        finished = true
        val outputTokens = (outputChars + 3) / 4
        if (stream) {
            event("message_delta", JSONObject().put("delta", JSONObject().put("stop_reason", stopReason).put("stop_sequence", JSONObject.NULL))
                .put("usage", JSONObject().put("output_tokens", outputTokens)))
            event("message_stop", JSONObject())
        } else {
            json(200, JSONObject().put("id", id).put("type", "message").put("role", "assistant").put("model", model)
                .put("content", content).put("stop_reason", stopReason).put("stop_sequence", JSONObject.NULL)
                .put("usage", usage(inputTokens, outputTokens)))
        }
    }

    /**
     * Ends the message with an error of Anthropic's [type] (overloaded_error, api_error,
     * invalid_request_error, rate_limit_error…), which Claude Code shows the user, or retries.
     */
    @Synchronized fun error(type: String, message: String) {
        if (finished) return
        finished = true
        val body = JSONObject().put("type", "error").put("error", JSONObject().put("type", type).put("message", message))
        if (stream && started) event("error", body.getJSONObject("error").let { JSONObject().put("error", it) }) else json(status(type), body)
    }

    private fun usage(input: Int, output: Int) = JSONObject().put("input_tokens", input).put("output_tokens", output)
        .put("cache_creation_input_tokens", 0).put("cache_read_input_tokens", 0)

    private fun event(name: String, data: JSONObject) = raw("event: $name\ndata: ${data.put("type", name)}\n\n")

    private fun json(status: Int, body: JSONObject) = raw(httpJson(status, body))

    private fun raw(s: String) {
        if (gone) return
        try {
            out.write(s.toByteArray())
            out.flush()
        } catch (e: IOException) {
            abandon()
        }
    }

    companion object {
        private const val SIGNATURE = "offline-model"

        private fun status(type: String) = when (type) {
            "invalid_request_error" -> 400
            "authentication_error" -> 401
            "not_found_error" -> 404
            "rate_limit_error" -> 429
            "overloaded_error" -> 529
            else -> 500
        }

        fun httpJson(status: Int, body: JSONObject): String {
            val bytes = body.toString().toByteArray()
            return "HTTP/1.1 $status ${if (status == 200) "OK" else "Error"}\r\nContent-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n$body"
        }
    }
}

/**
 * Puts a model's thinking before its answer. With thinking on, AICore hands the two over through
 * separate callbacks, and the first words of the answer can arrive before the last of the thinking:
 * passed on as they came, Claude Code showed the start of the answer, then "thought for…", then the
 * rest of it. So the answer is held for as long as thinking was still arriving a moment ago ([grace]
 * milliseconds), and let go once it has stopped, or at the end. A thought that turns up after that is
 * left out of what's shown ([Reply.thought]): it was the model's working, not its answer.
 */
internal class ThoughtsFirst(private val reply: Reply, private val grace: Long = 400, private val clock: () -> Long = System::currentTimeMillis) {
    private val held = StringBuilder()
    private var lastThought = 0L
    private var answering = false

    @Synchronized fun thought(text: String) {
        if (answering) return
        lastThought = clock()
        reply.thought(text)
    }

    @Synchronized fun text(text: String) {
        if (!answering && lastThought != 0L && clock() - lastThought < grace) {
            held.append(text)
            return
        }
        finish()
        reply.text(text)
    }

    /** Lets go of whatever of the answer is still held: the thinking is over. */
    @Synchronized fun finish() {
        answering = true
        if (held.isNotEmpty()) reply.text(held.toString())
        held.setLength(0)
    }
}
