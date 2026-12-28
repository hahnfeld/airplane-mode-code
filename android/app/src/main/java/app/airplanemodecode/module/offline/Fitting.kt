package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject

/*
 * Making a [Chat] fit a small on-device model: Claude Code's tools cut down, its asides put in order, a word on
 * the network and on other add-ons, long tool results cut with a note, and its request to compact the
 * conversation made a short job. Each step is plain Kotlin, called in turn by [Nano].
 */

/**
 * Claude Code describes its tools for a model with room to spare: several thousand tokens each for
 * Bash and a few others. [keep] (when any of them is offered) leaves only those tools, and each
 * description is cut to its opening [maxDescription] characters, with the arguments' own notes cut
 * shorter. A tool the request forces is always kept. And a tool named in [arguments] is left only those
 * of its arguments, besides the ones it requires: Claude Code's Grep takes fifteen, and Bash can be run
 * in the background or outside the sandbox, all of it description the model reads on every turn.
 */
internal fun Chat.condense(keep: Set<String>?, maxDescription: Int, arguments: Map<String, Set<String>> = emptyMap()) {
    val kept = tools.filter { keep == null || it.name in keep || it.name == forcedTool }.ifEmpty { tools }
    tools = kept.map { tool ->
        val schema = slim(tool.schema, maxDescription / 3) as JSONObject
        val wanted = arguments[tool.name]
        val properties = schema.optJSONObject("properties")
        if (wanted != null && properties != null) {
            val required = schema.optJSONArray("required").strings()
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
internal fun Chat.unclutter(): Int {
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
 * has a connection as this request is made. It's written into every request, not once as a session starts: a
 * session begun offline and told so only then goes on saying it has no connection after the phone is back online,
 * and with the line kept current it tries the network again (tools/offline-lab.py has the tally). A system prompt
 * that doesn't end so is left alone.
 */
internal fun Chat.network(online: Boolean) {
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
 * conversation, a hundred words on the phone cost everyday jobs that have nothing to do with it (a rename that never
 * ended, a question asked back that had been answered: tools/offline-lab.py has the tally), and a conversation that
 * never mentions the phone has no use for them.
 *
 * The word is one the user wrote, whole ("phones" and "phone's" too, "phoneNumber" not): not one in Claude Code's own
 * notes, a tool's result, or the summary a conversation restarts from, which the model wrote and which says where
 * it's running.
 */
internal fun Chat.notes(notes: Map<String, String>) {
    val said = turns.filter { it.user }.flatMap { it.pieces }.filterIsInstance<Piece.Text>()
        .filterNot { it.aside() || RESTARTED in it.text.take(200) }.joinToString("\n") { it.text }
    val wanted = notes.filter { (word, lines) ->
        lines.isNotBlank() && Regex("\\b" + Regex.escape(word) + "(?:s|['’]s)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(said)
    }
    if (wanted.isEmpty()) return
    system = system.lines().joinToString("\n") { if (it.startsWith(INSTALLED)) it + "\n" + wanted.values.joinToString("\n") { n -> n.trim() } else it }
}

/** The line of the module's brief that says what's installed: an add-on's lines go under it. */
private const val INSTALLED = "- Installed:"
/** How Claude Code begins the message a compacted conversation restarts from. */
private const val RESTARTED = "This session is being continued"

/**
 * Says after the user's latest words that the phone is back online. The line under "## Network" says so too, but a
 * conversation that has the model saying it has no connection goes on saying it: with the line alone, a request to
 * fetch a page isn't tried again once the phone is back online, and with this after the request it mostly is
 * (tools/offline-lab.py has the tally). Only after the user's own words, never a tool's result (a line there makes
 * the model stop tasks early). Says whether it was said.
 */
internal fun Chat.backOnline(): Boolean {
    val last = turns.lastOrNull()?.takeIf { it.user } ?: return false
    if (last.pieces.any { it is Piece.Result } || last.pieces.none { it is Piece.Text && !it.aside() }) return false
    last.pieces += Piece.Text(NETWORK_BACK)
    return true
}

internal const val NETWORK_BACK = "(The phone has an internet connection now.)"
private const val NETWORK_HEADING = "## Network"
// (That curl is there, and what it's for: asked "what is the title of the page at example.com?", a model told only to
// ask before downloading may say it has no way to browse the internet; with this, and curl named among what's
// installed, it goes to the network (tools/offline-lab.py has the tally). But "pages or files the user asks for" has
// it curl a search page for a question about a place, and report on the nothing that came back: so curl is for an
// address the user gives, and can't search.)
internal const val NETWORK_ONLINE = "Online: use curl to fetch a page or file when the user gives its address. curl cannot search the web. Ask the user before installing packages."
internal const val NETWORK_OFFLINE = "Offline: use only installed tools. If a missing package or download is needed, stop, name it, and ask the user."

/**
 * The arguments of Claude Code's six everyday tools that a small model on a phone has a use for ([Chat.condense]);
 * what a tool requires is kept whatever this says, and a tool not named here keeps all of its own.
 */
internal val LEAN_ARGUMENTS: Map<String, Set<String>> = mapOf(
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
internal fun Chat.fit(budget: Int, dropTurns: Boolean, size: (Chat) -> Int): Boolean {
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
internal fun Chat.capRestored(room: Int) {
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
internal fun Chat.asidesFirst(): Int {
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
internal fun Chat.summarise(words: Int): Boolean {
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
 * writes "the task is complete" of one whose every step was done but whose answer has never been given, and
 * then, working from that, says it's ready for the next instruction. With this wording, tasks that run across a
 * compaction finish (tools/offline-lab.py has the tally).
 */
private const val SUMMARY_PROMPT = "Stop here and summarise the conversation above, so that the work can carry on from your summary alone. " +
        "Write plain text only, and do not call any tool. At most {words} words, under these four headings:\n" +
        "Goal: what the user asked for, and what they are to be given at the end.\n" +
        "Done: only what was really done so far, with the file paths and commands that mattered.\n" +
        "Facts: results found so far, decisions made, errors met.\n" +
        "Next: each step still to do, in order, ending with giving the user their answer if they haven't had it."

/** A summary the model wrote for [Chat.summarise], in the form Claude Code takes one in, owning up to turns it couldn't read. */
internal fun Chat.summary(written: String): String = "<summary>\n" +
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
