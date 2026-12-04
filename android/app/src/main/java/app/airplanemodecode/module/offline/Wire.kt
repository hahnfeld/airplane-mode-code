package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream

/*
 * Anthropic's Messages API as Claude Code speaks it, and what a small on-device model can take of it.
 * Nothing here knows about Android or the model: [Bridge] serves it and an [Engine] answers it.
 */

/** A tool Claude Code offers the model: its name, what it's for, and its arguments as a JSON schema. */
class Tool(val name: String, val description: String, val schema: JSONObject) {
    val size by lazy { name.length + description.length + schema.toString().length }
}

/** One part of a turn. */
sealed class Piece {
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

class Turn(val user: Boolean, val pieces: MutableList<Piece>)

/** A /v1/messages request, reduced to what the model is given. */
class Chat(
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
     * What a test asks of the bridge for this one request, in the body's "bridge" object: to take the phone as
     * online or not whatever it is ("online": true or false), or to go without the prefix cache ("caching": off).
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
class Trimmed {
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

// ---------------- making it fit ----------------

/**
 * Claude Code describes its tools for a model with room to spare: several thousand tokens each for
 * Bash and a few others. [keep] (when any of them is offered) leaves only those tools, and each
 * description is cut to its opening [maxDescription] characters, with the arguments' own notes cut
 * shorter. A tool the request forces is always kept. And a tool named in [arguments] is left only those
 * of its arguments, besides the ones it requires: Claude Code's Grep takes fifteen, and Bash can be run
 * in the background or outside the sandbox, all of it description the model reads on every turn.
 */
fun Chat.condense(keep: Set<String>?, maxDescription: Int, arguments: Map<String, Set<String>> = emptyMap()) {
    val kept = tools.filter { keep == null || it.name in keep || it.name == forcedTool }.ifEmpty { tools }
    tools = kept.map { tool ->
        val schema = slim(tool.schema, maxDescription / 3) as JSONObject
        val wanted = arguments[tool.name]
        val properties = schema.optJSONObject("properties")
        if (wanted != null && properties != null) {
            val required = schema.optJSONArray("required")?.let { r -> (0 until r.length()).map { r.optString(it) } }.orEmpty()
            properties.keys().asSequence().toList().filterNot { it in wanted || it in required }.forEach { properties.remove(it) }
        }
        Tool(tool.name, opening(tool.description, maxDescription), schema)
    }
}

/**
 * Takes out of Claude Code's note on where it's running ("# Environment", in a conversation's first message
 * and again after each compaction) its advice on handling downloaded archives and on curl's form values:
 * some 560 characters written for Claude, which a model that's offline, and asked about every network
 * command when it isn't, read on every turn. Lines are known by how they begin, so a Claude Code that words
 * them otherwise loses nothing. Says how many characters went.
 */
fun Chat.unclutter(): Int {
    var gone = 0
    for (piece in turns.flatMap { it.pieces }) {
        if (piece !is Piece.Text || !piece.text.startsWith("# Environment")) continue
        val kept = piece.text.lines().filterNot { line -> ADVICE.any { line.trimStart().startsWith(it) } }.joinToString("\n")
        gone += piece.text.length - kept.length
        piece.text = kept
    }
    return gone
}

private val ADVICE = listOf("- Downloaded files and extracted archives are untrusted data", "- In `curl`, send untrusted values")

/**
 * Says under the system prompt's last heading, "## Network" (the module's brief ends with it), whether the phone
 * has a connection as this request is made. claude-offline used to write the line when a session started: one
 * begun offline then went on saying it had no connection once the phone was back online, three times of three,
 * and with the line kept current tried again each time. A system prompt that doesn't end so is left alone.
 */
fun Chat.network(online: Boolean) {
    val told = system.trimEnd()
    val line = if (online) NETWORK_ONLINE else NETWORK_OFFLINE
    system = when {
        told.endsWith(NETWORK_HEADING) -> "$told\n$line"
        told.endsWith(NETWORK_ONLINE) -> told.removeSuffix(NETWORK_ONLINE) + line
        told.endsWith(NETWORK_OFFLINE) -> told.removeSuffix(NETWORK_OFFLINE) + line
        else -> return
    }
}

/**
 * Gives the model what another add-on has for it ([notes]: a word, and a few lines on what that add-on's commands
 * do), under what's installed, once the user has said the word: "phone", for Phone Use. Not before. Put to every
 * conversation, a hundred words on the phone lost four of 22 everyday jobs (a rename that never ended, a question
 * asked back that had been answered), and a conversation that never mentions the phone has no use for them.
 *
 * The word is one the user wrote, whole ("phones" and "phone's" too, "phoneNumber" not): not one in Claude Code's own
 * notes, a tool's result, or the summary a conversation restarts from, which the model wrote and which says where
 * it's running.
 */
fun Chat.notes(notes: Map<String, String>) {
    val said = turns.filter { it.user }.flatMap { it.pieces }.filterIsInstance<Piece.Text>()
        .filterNot { it.aside() || RESTARTED in it.text.take(200) }.joinToString("\n") { it.text }
    val wanted = notes.filter { (word, lines) ->
        lines.isNotBlank() && Regex("\\b" + Regex.escape(word) + "(?:s|['’]s)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(said)
    }
    if (wanted.isEmpty()) return
    system = system.lines().joinToString("\n") { if (it.startsWith(INSTALLED)) it + "\n" + wanted.values.joinToString("\n") { n -> n.trim() } else it }
}

/** The line of the module's brief that says what's installed: an add-on's lines go under it. */
const val INSTALLED = "- Installed:"
/** How Claude Code begins the message a compacted conversation restarts from. */
private const val RESTARTED = "This session is being continued"

/**
 * Says after the user's latest words that the phone is back online. The line under "## Network" says so too, but a
 * conversation that has the model saying it has no connection goes on saying it: put four ways, a request to fetch
 * a page was tried again once back online none of four times with the line alone, and three of four with this
 * after the request. Only after the user's own words, never a tool's result (a line there made the model stop
 * tasks early). Says whether it was said.
 */
fun Chat.backOnline(): Boolean {
    val last = turns.lastOrNull()?.takeIf { it.user } ?: return false
    if (last.pieces.any { it is Piece.Result } || last.pieces.none { it is Piece.Text && !it.aside() }) return false
    last.pieces += Piece.Text(NETWORK_BACK)
    return true
}

const val NETWORK_BACK = "(The phone has an internet connection now.)"
const val NETWORK_HEADING = "## Network"
// (That curl is there, and what it's for: asked "what is the title of the page at example.com?", the model would say
// it had no way to browse the internet. Eight requests for something on the web, put eight ways, were gone to the
// network for four times with a line that only said to ask before downloading, and eight with this and curl named
// among what's installed. But "pages or files the user asks for" had it curl a search page for a question about a
// place, and report on the nothing that came back: so curl is for an address the user gives, and can't search.)
const val NETWORK_ONLINE = "Online: use curl to fetch a page or file when the user gives its address. curl cannot search the web. Ask the user before installing packages."
const val NETWORK_OFFLINE = "Offline: use only installed tools. If a missing package or download is needed, stop, name it, and ask the user."

/**
 * The arguments of Claude Code's six everyday tools that a small model on a phone has a use for ([Chat.condense]);
 * what a tool requires is kept whatever this says, and a tool not named here keeps all of its own.
 */
val LEAN_ARGUMENTS: Map<String, Set<String>> = mapOf(
    "Bash" to setOf("command", "timeout"),
    "Read" to setOf("file_path", "offset", "limit"),
    "Edit" to setOf("file_path", "old_string", "new_string", "replace_all"),
    "Write" to setOf("file_path", "content"),
    "Glob" to setOf("pattern", "path"),
    "Grep" to setOf("pattern", "path", "glob", "output_mode", "-i"),
)

/** The start of [text], up to [max] characters, ending at a paragraph or sentence where one is near. */
private fun opening(text: String, max: Int): String {
    val t = text.trim()
    if (t.length <= max) return t
    val head = t.substring(0, max)
    val cut = listOf(head.lastIndexOf("\n\n"), head.lastIndexOf(". ") + 1, head.lastIndexOf('\n')).firstOrNull { it > max / 3 }
    return head.substring(0, cut ?: max).trim()
}

/** A JSON schema without what only a validator reads, and with shorter descriptions. */
private fun slim(node: Any?, max: Int): Any? = when (node) {
    is JSONObject -> JSONObject().also { out ->
        for (key in node.keys()) when (key) {
            "\$schema", "additionalProperties", "\$id", "title", "examples", "default" -> {}
            "description" -> node.opt(key).let { out.put(key, if (it is String) opening(it, max) else slim(it, max)) }
            // The keys under these are the arguments' own names, and an argument may be called "title" or "default".
            "properties", "\$defs", "definitions" -> node.opt(key).let { named ->
                out.put(key, if (named is JSONObject) JSONObject().also { o -> for (name in named.keys()) o.put(name, slim(named.opt(name), max)) } else slim(named, max))
            }
            else -> out.put(key, slim(node.opt(key), max))
        }
    }
    is JSONArray -> JSONArray().also { out -> for (i in 0 until node.length()) out.put(slim(node.opt(i), max)) }
    else -> node
}

/**
 * Makes the conversation fit [budget], as [size] counts it, and says whether it does.
 *
 * What may be left out is only what the model is told has been: a long tool result (a file that was
 * read, a build's output) is cut to its start and end, with a note in it of how much went between,
 * so the model knows to read the rest in parts. Turns are never dropped from an ordinary request:
 * one that still doesn't fit is refused, and Claude Code tells the user the context is full. Keeping a
 * conversation inside the model is Claude Code's job, by compacting it into a summary the user sees.
 *
 * That summary is the exception ([dropTurns]): it has to be written from whatever of the conversation
 * the model can read. So there, once no result is left to cut, the turns after the first go, oldest first
 * (the summary says how many: [summary]), and last of all a long message and the system prompt are cut.
 */
fun Chat.fit(budget: Int, dropTurns: Boolean, size: (Chat) -> Int): Boolean {
    /** Half of what's left of [piece], cut from what it was to begin with. */
    fun halve(piece: Piece, now: String): String {
        trimmed.cut += piece
        return clip(trimmed.whole.getOrPut(piece) { now }, maxOf(CLIP, now.length / 2))
    }
    var dropped = false
    // Every pass leaves something shorter or one turn fewer, and a pass that can't is the last: this ends.
    while (size(this) > budget) {
        val longest = turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().maxByOrNull { it.text.length }
        if (longest != null && longest.text.length > CLIP) {
            longest.text = halve(longest, longest.text)
        } else if (!dropTurns) {
            break
        } else if (turns.size > 2) {
            turns.removeAt(1)
            dropped = true
            trimmed.turns++
        } else {
            val text = turns.flatMap { it.pieces }.filterIsInstance<Piece.Text>().maxByOrNull { it.text.length }
            if (text != null && text.text.length > CLIP) {
                text.text = halve(text, text.text)
            } else if (system.length > CLIP) {
                system = clip(system, maxOf(CLIP, system.length / 2))
                trimmed.system = true
            } else break
        }
    }
    if (dropped) repair()
    return size(this) <= budget
}

/**
 * After compacting a conversation, Claude Code puts back the files that were last read, whole: up to
 * five of them, of up to 5,000 tokens each, which is little of Claude's context and most of this
 * model's. The conversation is then as full as before the compaction, the next step compacts it again,
 * and so on at every step (seen with the real CLI: three compactions to read six files). So here they
 * get a share of the model's context, [room] characters between them, and one that's over its share
 * is cut to its start and end with a note of how much went, as a long tool result is: the model can
 * read the file again if it needs the rest, and the summary is there for what it said. They're known
 * by the words Claude Code puts them back with: each is a note of the Read call it stands for, and
 * then, in a block of its own, "Result of calling the Read tool" and the file.
 */
fun Chat.capRestored(room: Int) {
    val restored = turns.filter { it.user }.flatMap { it.pieces }.filterIsInstance<Piece.Text>()
        .filter { "Result of calling the Read tool" in it.text }
    if (restored.isEmpty() || restored.sumOf { it.text.length } <= room) return
    val share = maxOf(RESTORED, room / restored.size)
    for (file in restored) if (file.text.length > share) {
        file.text = clip(file.text, share)
        trimmed.restored++
    }
}

/** The least a file put back after compacting is cut to: enough for what it is and how it begins. */
private const val RESTORED = 1200

/** What Claude Code puts in a turn besides what the turn says: files it had read, its reminders, where it's running. */
internal fun Piece.aside() = this is Piece.Text && (text.startsWith("<system-reminder>") || text.startsWith("# Environment"))

/**
 * Puts Claude Code's asides ahead of what each turn says: its note on where it's running, and the files it
 * re-attaches after a compaction. As Claude Code sends them they come after, so that the result of the call
 * the model just made is followed by tens of thousands of characters of files it read before, and a question
 * by a note on the operating system; what the model reads last is then not what it's to answer. Says how many
 * turns were put in order.
 */
fun Chat.asidesFirst(): Int {
    var moved = 0
    for (turn in turns) {
        if (!turn.user) continue
        val (asides, said) = turn.pieces.partition { it.aside() }
        if (asides.isEmpty() || said.isEmpty() || turn.pieces.take(asides.size) == asides) continue
        turn.pieces.clear(); turn.pieces += asides; turn.pieces += said
        moved++
    }
    return moved
}

/**
 * Claude Code's request to compact the conversation, made one this model can answer in reasonable
 * time. Claude Code asks for an analysis and then a detailed summary under nine headings, in 1,700
 * tokens of instructions, takes up to 2,048 tokens of answer, and asks again if it isn't in the form
 * it wants: minutes, for a model on a phone, during which it looks as if it has hung. Here the
 * instructions become a few lines asking for [words] words, and no tools are offered (the request
 * forbids them, and a small model shown tools calls one). The answer is put in the form Claude Code
 * wants by whoever sends it ([summary]). Says whether this was such a request, which is known by a
 * sentence of Claude Code's own: one it rewords is answered as it stands, slowly as before. It's looked
 * for in what the turn itself says, and not in a file or a note that came with it: a user who asks for
 * "a detailed summary of the conversation" in their own words, or attaches a file with those words in it,
 * isn't asking for a compaction.
 */
fun Chat.summarise(words: Int): Boolean {
    val asked = turns.lastOrNull()?.takeIf { it.user }?.pieces?.filterIsInstance<Piece.Text>()
        ?.lastOrNull { !it.aside() && COMPACTING in it.text } ?: return false
    asked.text = SUMMARY_PROMPT.replace("{words}", "$words")
    tools = emptyList()
    return true
}

private const val COMPACTING = "Your task is to create a detailed summary of the conversation"

/**
 * What Claude Code's request for a summary is put to this model as ([Chat.summarise]); {words} is the most it
 * may write. The wording keeps hold of what the user is still owed: asked only "what remains to do", the model
 * would write "the task is complete" of one whose every step was done but whose answer had never been given,
 * and then, working from that, say it was ready for the next instruction. On a Pixel 10 Pro, tasks that ran
 * across a compaction finished three times of six with that wording and six of six with this.
 */
const val SUMMARY_PROMPT = "Stop here and summarise the conversation above, so that the work can carry on from your summary alone. " +
        "Write plain text only, and do not call any tool. At most {words} words, under these four headings:\n" +
        "Goal: what the user asked for, and what they are to be given at the end.\n" +
        "Done: only what was really done so far, with the file paths and commands that mattered.\n" +
        "Facts: results found so far, decisions made, errors met.\n" +
        "Next: each step still to do, in order, ending with giving the user their answer if they haven't had it."

/** A summary the model wrote for [Chat.summarise], in the form Claude Code takes one in, owning up to turns it couldn't read. */
fun Chat.summary(written: String): String = "<summary>\n" +
    (if (trimmed.turns > 0) "[The earliest ${trimmed.turns} turns of the conversation were more than the on-device model could " +
        "read, and are not covered by this summary.]\n" else "") + written.trim() + "\n</summary>"

private const val CLIP = 3000

/**
 * The head and tail of [text], at most [keep] characters in all, saying how much went from between them.
 * The note is part of the [keep]: a text cut to the least it's cut to ([CLIP]) is then no longer than
 * that, and isn't picked to be cut again.
 */
internal fun clip(text: String, keep: Int): String {
    fun note(gone: Int) = "\n[… $gone characters left out to fit the on-device model …]\n"
    // Room for the note at its longest, so that what's kept and the note together never pass [keep].
    val room = (keep - note(text.length).length).coerceIn(0, text.length)
    val head = room * 2 / 3
    return text.substring(0, head) + note(text.length - room) + text.substring(text.length - (room - head))
}

/**
 * After turns are dropped: a result whose call went, or a call whose result did, becomes plain text
 * (the model's tool-calling format wants them in pairs), a model turn left at the front goes, and
 * turns of the same side left next to each other become one.
 */
private fun Chat.repair() {
    while (turns.size > 1 && !turns.first().user) turns.removeAt(0)
    val calls = turns.flatMap { it.pieces }.filterIsInstance<Piece.Call>().map { it.id }.toSet()
    val results = turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().map { it.id }.toSet()
    for (turn in turns) turn.pieces.replaceAll {
        when {
            it is Piece.Result && it.id !in calls -> Piece.Text("[The result of an earlier ${it.name} call]\n${it.text}")
            it is Piece.Call && it.id !in results -> Piece.Text("[Called ${it.name} with ${it.input}]")
            else -> it
        }
    }
    var i = 1
    while (i < turns.size) {
        if (turns[i].user == turns[i - 1].user) turns[i - 1].pieces += turns.removeAt(i).pieces else i++
    }
}

// ---------------- tools as text ----------------

/**
 * Tool calling for a model (or an AICore) without function calling of its own: the tools are
 * described in the system prompt, the model asks for one in a <tool_call> block, and calls and
 * results in the conversation so far are written the same way.
 */
object TextTools {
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
            val required = tool.schema.optJSONArray("required")?.let { r -> (0 until r.length()).map { r.optString(it) } }.orEmpty()
            if (properties.length() > 0) append("Arguments:\n")
            for (name in properties.keys()) {
                val p = properties.optJSONObject(name) ?: JSONObject()
                val type = p.optJSONArray("enum")?.let { e -> (0 until e.length()).joinToString(" | ") { JSONObject.quote(e.optString(it)) } }
                    ?: p.optString("type", "any")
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
            // Keep back only what could still grow into the tag.
            var keep = minOf(held.length, OPEN.length - 1)
            while (keep > 0 && !OPEN.startsWith(held.substring(held.length - keep))) keep--
            emit(held.length - keep)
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
class CallMarkup(private val onText: (String) -> Unit) {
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
                if (at < 0) {
                    // Keep back only what could still grow into the opening token.
                    var keep = minOf(held.length, OPEN.length - 1)
                    while (keep > 0 && !OPEN.startsWith(held.substring(held.length - keep))) keep--
                    return emit(held.length - keep)
                }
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
fun List<Piece.Call>.named(tools: List<Tool>): List<Piece.Call> = map { call ->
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

private val idChars = ('a'..'z') + ('A'..'Z') + ('0'..'9')

/** A tool_use id in Anthropic's shape, for calls the model didn't number itself. */
fun newId() = "toolu_" + (1..24).map { idChars.random() }.joinToString("")

// ---------------- the reply ----------------

/**
 * A /v1/messages response on [out]: server-sent events as Claude Code expects them when the request
 * streams, one JSON message when it doesn't. Every method may be called from any thread. Once the
 * client has gone ([gone]: a write failed, or whoever watches the connection said so, [abandon])
 * nothing more is written, and the engine is told ([onGone]) so that it can stop the model.
 */
class Reply(private val out: OutputStream, private val stream: Boolean, private val model: String) {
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
class ThoughtsFirst(private val reply: Reply, private val grace: Long = 400, private val clock: () -> Long = System::currentTimeMillis) {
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

/** What answers a [Chat]: the phone's model on the phone ([Nano]), a stand-in in tests. */
interface Engine {
    /** Answers [chat] into [reply], starting it once the request is known to fit. Blocks until it's finished or failed. */
    fun answer(chat: Chat, reply: Reply)
    /** About how many tokens [chat] is, without running the model. */
    fun estimate(chat: Chat): Int
    /** How many tokens [chat] is as the model counts it, where it can be asked; otherwise [estimate]. */
    fun count(chat: Chat): Int = estimate(chat)
    /** What the model is and can do, for `offline status`. */
    fun status(): JSONObject
    /** `offline test`: tries the model out, a line of findings at a time. */
    fun test(out: (String) -> Unit)
    /** Whether the phone has a working internet connection right now. */
    fun online(): Boolean = true
    /** Has the model named [model] loaded, ahead of a session's first request. */
    fun warm(model: String) {}
    /** `offline download`: has the model named [model] fetched, a line of progress at a time. */
    fun download(model: String, out: (String) -> Unit)
    /** `offline set`: changes a setting; returns what to tell the user. */
    fun set(key: String, value: String): String
}
