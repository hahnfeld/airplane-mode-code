package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject

/*
 * Anthropic's Messages API as Claude Code speaks it, read into what the model is given: a [Chat] of [Turn]s
 * made of [Piece]s. Nothing here knows about Android or the model: [Bridge] serves it and an [Engine] answers it.
 * What a small on-device model can take of it is in Fitting.kt, tools written as text in TextTools.kt, and the
 * answer in Reply.kt.
 */

/** A tool Claude Code offers the model: its name, what it's for, and its arguments as a JSON schema. */
internal class Tool(val name: String, val description: String, val schema: JSONObject) {
    val size by lazy { name.length + description.length + schema.toString().length }
}

/** One part of a turn. */
internal sealed class Piece {
    class Text(var text: String) : Piece()
    /** The model asked for a tool. */
    class Call(val id: String, val name: String, val input: JSONObject) : Piece() {
        /** Its size in characters: its arguments are never changed, and writing them out to measure them isn't free. */
        val size by lazy { name.length + input.toString().length }
    }
    /** What the tool gave back, in the user's next turn. */
    class Result(val id: String, val name: String, var text: String, val error: Boolean) : Piece()
    /** A picture: one the user attached, or one a tool gave back (Read, of an image file). [bytes] is the file, PNG or JPEG. */
    class Image(val bytes: ByteArray, val type: String) : Piece()
}

internal class Turn(val user: Boolean, val pieces: MutableList<Piece>)

/** A /v1/messages request, reduced to what the model is given. */
internal class Chat(
    val model: String,
    var system: String,
    val turns: MutableList<Turn>,
    var tools: List<Tool>,
    val maxTokens: Int,
    val temperature: Float?,
    val stream: Boolean,
    /** tool_choice named one tool: the model has to call it. */
    val forcedTool: String?,
    /** Claude Code's effort setting for the request (/effort: low, medium, high, xhigh, max), if it sent one. */
    val effort: String? = null,
    /**
     * Lab only: what a test asks of the bridge for this one request, in the body's "bridge" object: to take the phone
     * as online or not whatever it is ("online": true or false), or to go without the prefix cache ("caching": off).
     * Claude Code sends none: it's how tools/offline-lab.py plays a lost connection, and how offline check times the cache.
     */
    val lab: Map<String, String> = emptyMap(),
    /** Which of Claude Code's conversations the request belongs to, by its own name for it (the same through a session, and when one is continued). */
    val session: String? = null,
) {
    /** What [fit] has had to leave out of it, which nothing in the conversation shows the user (offline status does). */
    val trimmed = Trimmed()

    /** Its size in characters, the cheap stand-in for tokens. */
    fun chars(): Int = system.length + turns.sumOf { t -> t.pieces.sumOf { it.chars() } } +
        tools.sumOf { it.size }

    companion object {
        /** Reads a request body. Documents, linked images and thinking aren't passed on: the model is given text and pictures. */
        fun parse(body: JSONObject): Chat {
            val system = when (val s = body.opt("system")) {
                is String -> s
                is JSONArray -> s.objects().filter { it.optString("type") == "text" }.map { it.optString("text") }
                    // Claude Code's billing marker, which means nothing to another model.
                    .filterNot { it.startsWith("x-anthropic-billing-header") }.joinToString("\n\n")
                else -> ""
                // The line Claude Code opens every system prompt with, even one given to it whole ("You are Claude
                // Code, Anthropic's official CLI for Claude."): this model isn't, and is told what it is.
            }.replace(Regex("""\AYou are (Claude Code, Anthropic's official CLI for Claude|a Claude agent, built on Anthropic's Claude Agent SDK)[^\n]*\n*"""), "")
            val names = mutableMapOf<String, String>()   // tool_use id -> tool name, for its result
            val turns = mutableListOf<Turn>()
            for (message in body.optJSONArray("messages").objects()) {
                val user = message.optString("role") != "assistant"
                val pieces = mutableListOf<Piece>()
                when (val content = message.opt("content")) {
                    is String -> if (content.isNotBlank()) pieces += Piece.Text(content)
                    is JSONArray -> for (block in content.objects()) when (block.optString("type")) {
                        "text" -> block.optString("text").takeIf { it.isNotBlank() }?.let { pieces += Piece.Text(it) }
                        "tool_use" -> {
                            val id = block.optString("id")
                            names[id] = block.optString("name")
                            pieces += Piece.Call(id, block.optString("name"), block.optJSONObject("input") ?: JSONObject())
                        }
                        "tool_result" -> {
                            val id = block.optString("tool_use_id")
                            pieces += Piece.Result(id, names[id] ?: "tool", plain(block.opt("content")), block.optBoolean("is_error"))
                            // A picture a tool gave back follows its result: a result itself is text.
                            (block.opt("content") as? JSONArray).objects().mapNotNullTo(pieces, ::image)
                        }
                        "image" -> pieces += image(block) ?: Piece.Text(OMITTED)
                        "document" -> pieces += Piece.Text(OMITTED)
                    }
                }
                if (pieces.isEmpty()) continue
                // The model takes strictly alternating turns.
                if (turns.lastOrNull()?.user == user) turns.last().pieces += pieces else turns += Turn(user, pieces)
            }
            val choice = body.optJSONObject("tool_choice")
            val tools = if (choice?.optString("type") == "none") emptyList() else
                body.optJSONArray("tools").objects().filter { it.has("input_schema") }   // not Anthropic's server-side tools
                    .map { Tool(it.optString("name"), it.optString("description"), it.getJSONObject("input_schema")) }
            return Chat(
                model = body.optString("model"), system = system, turns = turns, tools = tools,
                maxTokens = body.optInt("max_tokens", 4096),
                temperature = if (body.has("temperature")) body.optDouble("temperature").toFloat() else null,
                stream = body.optBoolean("stream"),
                forcedTool = choice?.takeIf { it.optString("type") == "tool" }?.optString("name"),
                effort = body.optJSONObject("output_config")?.optString("effort")?.ifBlank { null },
                lab = body.optJSONObject("bridge")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty(),
                // Claude Code's metadata is an object written out as a string, with the session among its fields.
                session = body.optJSONObject("metadata")?.optString("user_id")?.ifBlank { null }?.let { id ->
                    runCatching { JSONObject(id).optString("session_id").ifBlank { null } }.getOrNull() ?: id
                },
            )
        }

        private const val OMITTED = "[A document, or an image in a form the on-device model isn't given, was attached here.]"

        /** An image block as a [Piece.Image], if it carries the picture itself (base64) and not a link to one. */
        private fun image(block: JSONObject): Piece.Image? {
            val source = block.takeIf { it.optString("type") == "image" }?.optJSONObject("source") ?: return null
            if (source.optString("type") != "base64") return null
            val bytes = runCatching { java.util.Base64.getDecoder().decode(source.optString("data")) }.getOrNull() ?: return null
            return Piece.Image(bytes, source.optString("media_type"))
        }

        /** A tool result's text. Its content is a string or a list of blocks; a picture among them is given after it ([image]). */
        private fun plain(content: Any?): String = when (content) {
            is String -> content
            is JSONArray -> content.objects().joinToString("\n") {
                when {
                    it.optString("type") == "text" -> it.optString("text")
                    it.optString("type") == "image" && it.optJSONObject("source")?.optString("type") == "base64" -> "(an image, which follows)"
                    else -> OMITTED
                }
            }
            else -> ""
        }
    }
}

/** What was left out of a [Chat] to fit the model: turns dropped from after its first (for a summary only), and the pieces cut short. */
internal class Trimmed {
    var turns = 0
    /** A result cut twice is one result, and one whose turn was then dropped is no longer in the chat. */
    val cut = mutableSetOf<Piece>()
    /** Each cut piece as it was before: a second cut is made from that, so its note counts everything that went. */
    internal val whole = mutableMapOf<Piece, String>()
    var system = false
    /** Files Claude Code put back after compacting, cut to their share of the model's context ([Chat.capRestored]). */
    var restored = 0
    val any get() = turns > 0 || cut.isNotEmpty() || system || restored > 0
}

private fun Piece.chars() = when (this) {
    is Piece.Text -> text.length
    is Piece.Call -> size
    is Piece.Result -> text.length
    // What a picture costs in tokens AICore doesn't say, short of counting the request: this is for the estimate.
    is Piece.Image -> 1000
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Each element as a string: a schema's "required", "enum" or "type" list. */
internal fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }
