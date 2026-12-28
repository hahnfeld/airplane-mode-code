package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject

/*
 * Tool calls as text: written into the prompt for a model without function calling ([TextTools]), and read back
 * out of what a model writes, in that form or in Gemma's own markup ([CallMarkup]).
 */

/**
 * Tool calling for a model (or an AICore) without function calling of its own: the tools are
 * described in the system prompt, the model asks for one in a <tool_call> block, and calls and
 * results in the conversation so far are written the same way.
 */
internal object TextTools {
    private const val OPEN = "<tool_call>"
    private const val CLOSE = "</tool_call>"

    /** What the system prompt gains: how to call a tool, and each tool with its arguments. */
    fun instructions(chat: Chat): String = buildString {
        append("# Tools\n\nYou can call the tools below. To call one, write a block exactly like this and then stop:\n\n")
        append("$OPEN\n{\"name\": \"<tool name>\", \"input\": {<its arguments, as JSON>}}\n$CLOSE\n\n")
        append("You're given the result in the next message. Call one tool at a time, and only these tools. ")
        append("When you have what you need, answer in plain text without a block.\n")
        chat.forcedTool?.let { append("For this reply you must call the $it tool.\n") }
        for (tool in chat.tools) {
            append("\n## ${tool.name}\n${tool.description}\n")
            val properties = tool.schema.optJSONObject("properties") ?: continue
            val required = tool.schema.optJSONArray("required").strings()
            if (properties.length() > 0) append("Arguments:\n")
            for (name in properties.keys()) {
                val p = properties.optJSONObject(name) ?: JSONObject()
                val type = p.optJSONArray("enum")?.strings()?.joinToString(" | ") { JSONObject.quote(it) } ?: p.optString("type", "any")
                append("- $name ($type${if (name in required) ", required" else ""})")
                p.optString("description").takeIf { it.isNotBlank() }?.let { append(": ${it.replace('\n', ' ')}") }
                append('\n')
            }
        }
    }

    fun call(piece: Piece.Call) = "$OPEN\n${JSONObject().put("name", piece.name).put("input", piece.input)}\n$CLOSE"

    fun result(piece: Piece.Result) =
        "<tool_result name=\"${piece.name}\"${if (piece.error) " error=\"true\"" else ""}>\n${piece.text}\n</tool_result>"

    /**
     * Reads the model's reply as it arrives: text goes to [onText] at once, except a tail that might
     * be the start of a <tool_call>, and everything from the first block on is kept for [finish].
     */
    class Scanner(private val onText: (String) -> Unit) {
        private val held = StringBuilder()
        private var calling = false

        fun feed(chunk: String) {
            held.append(chunk)
            if (calling) return
            val at = held.indexOf(OPEN)
            if (at >= 0) {
                calling = true
                emit(at)
                return
            }
            emit(held.length - held.partly(OPEN))
        }

        private fun emit(upTo: Int) {
            if (upTo <= 0) return
            onText(held.substring(0, upTo))
            held.delete(0, upTo)
        }

        /** The calls the reply ended with. A block that isn't a call after all is passed on as text. */
        fun finish(): List<Piece.Call> {
            if (!calling) {
                emit(held.length)
                return emptyList()
            }
            val calls = held.split(OPEN).drop(1).mapNotNull { block ->
                val json = firstObject(block.substringBefore(CLOSE)) ?: return@mapNotNull null
                val name = json.optString("name").ifBlank { json.optString("tool") }.ifBlank { return@mapNotNull null }
                // The arguments, under any of the names models give them, and as an object or one written out as a string.
                val input = listOf("input", "arguments", "parameters").firstNotNullOfOrNull { key ->
                    json.optJSONObject(key) ?: (json.opt(key) as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
                } ?: JSONObject()
                Piece.Call(newId(), name, input)
            }
            if (calls.isEmpty()) emit(held.length)
            return calls
        }

        /** The first complete JSON object in [text], whatever the model wrapped it in (a code fence, a word of preamble). */
        private fun firstObject(text: String): JSONObject? {
            val start = text.indexOf('{')
            if (start < 0) return null
            var depth = 0
            var quoted = false
            var i = start
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '\\' -> i++
                    c == '"' -> quoted = !quoted
                    !quoted && c == '{' -> depth++
                    !quoted && c == '}' -> if (--depth == 0) return runCatching { JSONObject(text.substring(start, i + 1)) }.getOrNull()
                }
                i++
            }
            return null
        }
    }
}

/**
 * Gemma's own way of asking for a tool, in the control tokens AICore spells out as text:
 *   <ctrl42>call:Bash{command:<ctrl46>ls -la /<ctrl46>}<ctrl43>
 * (<ctrl42> and <ctrl43> open and close a call; <ctrl46> quotes a string). AICore's function calling
 * hands the call over properly and also streams this, which Claude Code would show as the model's
 * words. Asked to write a <tool_call> block instead, the full model writes this anyway. So it's
 * always taken out of the text, and read as a call when AICore didn't supply one.
 */
internal class CallMarkup(private val onText: (String) -> Unit) {
    private val held = StringBuilder()
    private val calls = mutableListOf<Piece.Call>()
    private var inside = false

    fun feed(chunk: String) {
        held.append(chunk)
        while (true) {
            if (inside) {
                val end = held.indexOf(CLOSE)
                if (end < 0) return
                val span = held.substring(0, end)
                held.delete(0, end + CLOSE.length)
                inside = false
                // Markup that doesn't read as a call is the text it is, where it was written.
                parse(span)?.let { calls += it } ?: onText(OPEN + span + CLOSE)
            } else {
                val at = held.indexOf(OPEN)
                if (at < 0) return emit(held.length - held.partly(OPEN))
                emit(at)
                held.delete(0, OPEN.length)
                inside = true
            }
        }
    }

    private fun emit(upTo: Int) {
        if (upTo <= 0) return
        onText(held.substring(0, upTo))
        held.delete(0, upTo)
    }

    /** The calls that were written out. One the model never closed still counts, if it reads as a call. */
    fun finish(): List<Piece.Call> {
        if (inside) held.toString().let { span -> parse(span)?.let { calls += it } ?: onText(OPEN + span) } else emit(held.length)
        held.setLength(0)
        inside = false
        return calls.toList()
    }

    private fun parse(span: String): Piece.Call? {
        val match = Regex("""^\s*call:([\w.-]+)\s*\{(.*)\}\s*$""", RegexOption.DOT_MATCHES_ALL).find(span) ?: return null
        return runCatching { Piece.Call(newId(), match.groupValues[1], Reader(match.groupValues[2]).members(end = null)) }.getOrNull()
    }

    /** The arguments: JSON's shape, but with bare keys, <ctrl46> for quotes (or JSON's own), and sometimes no quotes at all. */
    private class Reader(private val s: String) {
        private var i = 0

        fun members(end: Char?): JSONObject {
            val out = JSONObject()
            while (true) {
                skipSpace()
                if (i >= s.length || s[i] == end) { i++; return out }
                val colon = s.indexOf(':', i).takeIf { it >= 0 } ?: error("no key")
                val key = s.substring(i, colon).trim().trim('"').removeSurrounding(QUOTE)
                i = colon + 1
                out.put(key, value(inObject = true))
                skipSpace()
                if (i < s.length && s[i] == ',') i++
            }
        }

        private fun value(inObject: Boolean): Any {
            skipSpace()
            return when {
                s.startsWith(QUOTE, i) -> {
                    val close = s.indexOf(QUOTE, i + QUOTE.length).takeIf { it >= 0 } ?: s.length
                    s.substring(i + QUOTE.length, close).also { i = minOf(s.length, close + QUOTE.length) }
                }
                i < s.length && s[i] == '"' && quoted() != null -> quoted()!!.let { (text, after) -> i = after; text }
                i < s.length && s[i] == '{' -> { i++; members(end = '}') }
                i < s.length && s[i] == '[' -> {
                    i++
                    val out = JSONArray()
                    while (true) {
                        skipSpace()
                        if (i >= s.length || s[i] == ']') { i++; break }
                        out.put(value(inObject = false))
                        skipSpace()
                        if (i < s.length && s[i] == ',') i++
                    }
                    out
                }
                else -> {
                    // Unquoted: a number or true/false, or a string the model didn't quote, which runs to
                    // the next "key:" (it may have commas of its own) or the closing bracket.
                    val rest = s.substring(i)
                    val stop = (if (inObject) Regex(""",\s*[\w-]+\s*:|\}""") else Regex("""[,\]]""")).find(rest)?.range?.first ?: rest.length
                    val bare = rest.substring(0, stop).trim()
                    i += stop
                    bare.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
                        ?: bare.takeIf { NUMBER.matches(it) }?.toDoubleOrNull()?.takeIf { it.isFinite() }
                        ?: when (bare) { "true" -> true; "false" -> false; "null" -> JSONObject.NULL; else -> bare.trim('"') }
                }
            }
        }

        /**
         * The string in JSON's quotes that starts here, and where it ends: but only one that the value ends with
         * (a comma, a bracket or the end comes next). Anything else in quotes is read as the bare text it may be.
         */
        private fun quoted(): Pair<String, Int>? {
            val out = StringBuilder()
            var j = i + 1
            while (j < s.length && s[j] != '"') {
                if (s[j] == '\\' && j + 1 < s.length) {
                    j++
                    out.append(when (s[j]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> s[j] })
                } else out.append(s[j])
                j++
            }
            if (j >= s.length) return null
            var next = j + 1
            while (next < s.length && s[next].isWhitespace()) next++
            return if (next >= s.length || s[next] in ",}]") out.toString() to j + 1 else null
        }

        private fun skipSpace() { while (i < s.length && s[i].isWhitespace()) i++ }
    }

    private companion object {
        const val OPEN = "<ctrl42>"
        const val CLOSE = "<ctrl43>"
        const val QUOTE = "<ctrl46>"
        val NUMBER = Regex("""-?\d+(\.\d+)?([eE][+-]?\d+)?""")
    }
}

/**
 * [calls] as the tools they name take them: each tool's name as it was offered (a small model will call bash for
 * Bash), and an argument the tool takes as text given as text (a model that leaves the quotes off writes
 * old_string:0, and Claude Code turns away a number where it wants a string).
 */
internal fun List<Piece.Call>.named(tools: List<Tool>): List<Piece.Call> = map { call ->
    val tool = tools.firstOrNull { it.name.equals(call.name, ignoreCase = true) } ?: return@map call
    val properties = tool.schema.optJSONObject("properties")
    val unquoted = call.input.keys().asSequence().toList().filter { key ->
        properties?.optJSONObject(key)?.opt("type") == "string" && call.input.opt(key).let { it is Number || it is Boolean }
    }
    if (tool.name == call.name && unquoted.isEmpty()) return@map call
    val input = JSONObject(call.input.toString())
    unquoted.forEach { input.put(it, call.input.opt(it).toString()) }
    Piece.Call(call.id, tool.name, input)
}

/**
 * How many characters at the end of what's held could still grow into [tag] as more of the reply arrives:
 * those are kept back, and everything before them can be passed on.
 */
private fun StringBuilder.partly(tag: String): Int {
    var keep = minOf(length, tag.length - 1)
    while (keep > 0 && !tag.startsWith(substring(length - keep))) keep--
    return keep
}

private val idChars = ('a'..'z') + ('A'..'Z') + ('0'..'9')

/** A tool_use id in Anthropic's shape, for calls the model didn't number itself. */
internal fun newId() = "toolu_" + (1..24).map { idChars.random() }.joinToString("")
