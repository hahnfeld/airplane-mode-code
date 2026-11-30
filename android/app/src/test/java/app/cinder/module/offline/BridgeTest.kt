package app.cinder.module.offline

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * The bridge as Claude Code meets it: a real connection to its port, with an engine that answers by rule in
 * place of the phone's model. What's checked is the door: who is let in, which paths there are, and that an
 * answer goes out as the events Claude Code reads.
 */
class BridgeTest {
    /** Says "Hello" in two pieces, or calls a tool if asked to, and remembers what it was asked. */
    private class Scripted : Engine {
        val asked = mutableListOf<Chat>()
        val settings = mutableListOf<String>()
        var online = true
        override fun answer(chat: Chat, reply: Reply) {
            asked += chat
            val last = chat.turns.last().pieces.filterIsInstance<Piece.Text>().joinToString(" ") { it.text }
            if ("too long" in last) return reply.error("invalid_request_error", "prompt is too long: 9 tokens > 1 maximum")
            reply.start(7)
            if ("list" in last) {
                reply.call(Piece.Call("toolu_test", "Bash", JSONObject().put("command", "ls")))
                return reply.finish("tool_use", 7)
            }
            reply.text("Hel"); reply.text("lo")
            reply.finish("end_turn", 7)
        }
        override fun estimate(chat: Chat) = chat.chars() / 4
        override fun count(chat: Chat) = 42
        override fun status() = JSONObject().put("models", JSONArray()).put("online", online)
        override fun test(out: (String) -> Unit) { out("one"); out("two") }
        override fun online() = online
        override fun download(model: String, out: (String) -> Unit) = out("asked for $model")
        override fun set(key: String, value: String) = "$key is now $value".also { settings += it }
    }

    private val engine = Scripted()
    private lateinit var bridge: Bridge

    @BeforeEach fun start() { bridge = Bridge(engine) {}.also { it.start() } }
    @AfterEach fun stop() { bridge.stop() }

    private class Answer(val status: Int, val type: String, val body: String) {
        val events get() = body.split("\n\n").filter { it.startsWith("event:") }.map { it.substringAfter("event: ").substringBefore("\n") }
    }

    private fun call(method: String, path: String, body: String? = null, token: String? = bridge.token, key: Boolean = false): Answer {
        val c = URL("http://127.0.0.1:${bridge.port}$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5000; c.readTimeout = 10000
        if (token != null) c.setRequestProperty(if (key) "x-api-key" else "Authorization", if (key) token else "Bearer $token")
        if (body != null) { c.doOutput = true; c.setRequestProperty("content-type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        return Answer(status, c.contentType.orEmpty(), text)
    }

    private fun message(text: String, stream: Boolean = true, maxTokens: Int = 100) = JSONObject().put("model", "nano-full-stable")
        .put("max_tokens", maxTokens).put("stream", stream)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text))).toString()

    @Test fun `nobody is let in without the token`() {
        for (path in listOf("/cinder/status", "/v1/messages", "/cinder/online")) {
            val refused = call(if (path == "/v1/messages") "POST" else "GET", path, if (path == "/v1/messages") message("hi") else null, token = null)
            assertEquals(401, refused.status, "no token, $path")
        }
        assertEquals(401, call("GET", "/cinder/status", token = "0".repeat(48)).status, "a wrong token")
        assertEquals(401, call("GET", "/cinder/status", token = bridge.token + "0").status, "the right token with one character more")
        assertTrue(engine.asked.isEmpty(), "nothing was asked of the model for any of them")
    }

    @Test fun `the token is taken either way Claude Code may send it`() {
        assertEquals(200, call("GET", "/cinder/status").status)
        assertEquals(200, call("GET", "/cinder/status", key = true).status)
        assertTrue(Regex("[0-9a-f]{48}").matches(bridge.token), "a token of 24 bytes, in hex")
    }

    @Test fun `an answer goes out as the events Claude Code reads`() {
        val answer = call("POST", "/v1/messages?beta=true", message("hi"))
        assertEquals(200, answer.status)
        assertTrue(answer.type.startsWith("text/event-stream"))
        assertEquals(listOf("message_start", "content_block_start", "content_block_delta", "content_block_delta", "content_block_stop", "message_delta", "message_stop"), answer.events)
        assertTrue("\"text\":\"Hel\"" in answer.body && "\"text\":\"lo\"" in answer.body && "\"stop_reason\":\"end_turn\"" in answer.body, "with what was written in it")
        assertEquals("hi", (engine.asked.single().turns.single().pieces.single() as Piece.Text).text, "the model was asked what was sent")
    }

    @Test fun `a tool call goes out as one`() {
        val answer = call("POST", "/v1/messages", message("list the files"))
        assertTrue(answer.events.containsAll(listOf("content_block_start", "content_block_delta", "content_block_stop", "message_delta")))
        assertTrue("\"type\":\"tool_use\"" in answer.body && "\"name\":\"Bash\"" in answer.body && "\"stop_reason\":\"tool_use\"" in answer.body)
    }

    @Test fun `an answer not asked for as a stream is one message`() {
        val answer = call("POST", "/v1/messages", message("hi", stream = false))
        val json = JSONObject(answer.body)
        assertEquals("Hello", json.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("end_turn", json.getString("stop_reason"))
    }

    @Test fun `a request too long is refused in words Claude Code acts on`() {
        val answer = call("POST", "/v1/messages", message("this one is too long"))
        assertEquals(400, answer.status)
        val error = JSONObject(answer.body).getJSONObject("error")
        assertEquals("invalid_request_error", error.getString("type"))
        assertTrue(error.getString("message").startsWith("prompt is too long"))
    }

    @Test fun `Claude Codes one-token probe doesnt wake the model`() {
        val answer = call("POST", "/v1/messages", message("quota", maxTokens = 1))
        assertEquals(200, answer.status)
        assertTrue("\"stop_reason\":\"max_tokens\"" in answer.body)
        assertTrue(engine.asked.isEmpty())
    }

    @Test fun `what cant be read is refused and not passed on`() {
        assertEquals(400, call("POST", "/v1/messages", "{not json").status, "not JSON")
        assertEquals(400, call("POST", "/v1/messages", JSONObject().put("model", "m").put("max_tokens", 10).put("messages", JSONArray()).toString()).status, "no messages")
        assertTrue(engine.asked.isEmpty())
    }

    @Test fun `the other paths`() {
        assertEquals(42, JSONObject(call("POST", "/v1/messages/count_tokens", message("hi")).body).getInt("input_tokens"))
        assertEquals(true, JSONObject(call("GET", "/cinder/online").body).getBoolean("online"))
        engine.online = false
        assertEquals(false, JSONObject(call("GET", "/cinder/online").body).getBoolean("online"))
        assertEquals("one\ntwo\n", call("POST", "/cinder/test").body)
        assertEquals("asked for full\n", call("POST", "/cinder/download?full").body)
        assertEquals("temperature is now 0.2", JSONObject(call("POST", "/cinder/set?temperature=0.2").body).getString("message"))
        assertEquals("model is now a=b", JSONObject(call("POST", "/cinder/set?model=a=b").body).getString("message"), "a value with an = in it is the value's")
        assertEquals(404, call("GET", "/cinder/nothing").status)
        assertEquals(404, call("GET", "/v1/messages").status)
    }
}
