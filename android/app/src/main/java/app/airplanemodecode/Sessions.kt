package app.airplanemodecode

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A past Claude Code conversation, as the ⋮ menu offers it: its [file], under config [dir] in the sandbox's /root
 * ([Sessions.CLAUDE] for Claude's own, or a module's [app.airplanemodecode.module.Module.sessions]).
 */
data class Session(val file: File, val title: String, val dir: String) {
    val id = file.name.removeSuffix(".jsonl")
    init { require(Sessions.UUID.matches(id)) { "not a session id: $id" } }   // it goes into a shell command
    /** What to add to Claude Code's command to pick it up again. */
    val resumeArgs get() = "--resume $id"
}

/**
 * Claude Code's past conversations in the Claude tab's folder (/workspace), newest first. Each is a JSONL file at
 * /root/<config dir>/projects/-workspace/<session id>.jsonl. Read as Claude Code's own /resume reads them: a file's
 * start and end, never all of it, as a conversation runs to tens of megabytes. Plain Kotlin, so it's tested on the
 * build machine (SessionsTest).
 */
object Sessions {
    /** Claude's own config dir, under /root. */
    const val CLAUDE = ".claude"
    /** How much of a file's start, and of its end, is read: what Claude Code's /resume reads of each. */
    const val PART = 64 * 1024
    /** The most a title runs to in the menu. */
    const val TITLE = 60
    /** The most files read for one list: some turn out to have nothing in them, and each is two reads. */
    const val READS = 100
    internal val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)
    private val SPACE = Regex("\\s+")
    /** The lines worth parsing: the user's, and those that name the conversation. */
    private val KINDS = listOf("user", "custom-title", "ai-title", "summary", "last-prompt").map { "\"$it\"" }

    /** The newest [limit] conversations in config [dirs] under [home] (the sandbox's /root) that the user said something in. */
    fun recent(home: File, dirs: List<String>, limit: Int = 8): List<Session> = dirs.flatMap { dir ->
        (File(home, "$dir/projects/-workspace").listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".jsonl") && it.isFile }.map { Triple(it, it.lastModified(), dir) }
    }.sortedByDescending { it.second }.asSequence().take(READS).mapNotNull { (file, modified, dir) -> read(file, modified, dir) }.take(limit).toList()

    private fun read(file: File, modified: Long, dir: String): Session? = runCatching {
        val (start, end) = RandomAccessFile(file, "r").use { f ->
            val size = f.length()
            val start = text(f, 0, minOf(size, PART.toLong()).toInt())
            if (size <= PART) start to ""
            // Both cut mid-line: the start's last line and the end's first are left out.
            else start.substringBeforeLast('\n', "") to text(f, maxOf(PART.toLong(), size - PART), PART).substringAfter('\n', "")
        }
        val head = lines(start)
        val tail = lines(end)
        // Claude Code's -p (a self-test, a script's one question) isn't offered by its own /resume either.
        if (head.any { it.optString("entrypoint").startsWith("sdk-") }) return@runCatching null
        // The last one written wins: a conversation renamed twice has the second name.
        fun named(type: String, key: String) = (head + tail).lastOrNull { it.optString("type") == type && it.optString(key).isNotBlank() }?.optString(key)
        val said = head.mapNotNull(::prompt)
        val last = named("last-prompt", "lastPrompt")
        if (said.isEmpty() && last == null) return@runCatching null
        val title = (named("custom-title", "customTitle") ?: named("ai-title", "aiTitle") ?: named("summary", "summary")
            ?: said.firstOrNull { it.isNotEmpty() } ?: last).orEmpty().replace(SPACE, " ").trim()
        Session(file, title.ifEmpty { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(modified)) }.let(::fit), dir)
    }.getOrNull()

    private fun text(f: RandomAccessFile, at: Long, length: Int): String {
        val bytes = ByteArray(length)
        f.seek(at)
        var n = 0
        while (n < length) f.read(bytes, n, length - n).takeIf { it > 0 }?.let { n += it } ?: break
        return String(bytes, 0, n, Charsets.UTF_8)
    }

    private fun lines(text: String) = text.lineSequence()
        .filter { line -> KINDS.any { it in line } }
        .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        .filterNot { it.optBoolean("isSidechain") }.toList()

    /**
     * What the user typed, if this line is the user's: "" for a message with no words (a picture), null for a line
     * that isn't one (a tool's result, a slash command, a reminder or anything else Claude Code puts in <tags>).
     */
    private fun prompt(line: JSONObject): String? {
        if (line.optString("type") != "user" || line.optBoolean("isMeta") || line.optBoolean("isCompactSummary")) return null
        val texts = when (val content = line.optJSONObject("message")?.opt("content")) {
            is String -> listOf(content)
            is JSONArray -> (0 until content.length()).mapNotNull { content.optJSONObject(it) }.let { parts ->
                if (parts.isEmpty() || parts.any { it.optString("type") == "tool_result" }) return null
                parts.filter { it.optString("type") == "text" }.map { it.optString("text") }.ifEmpty { return "" }
            }
            else -> return null
        }
        return texts.map { it.replace(SPACE, " ").trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("<") && !it.startsWith("[Request interrupted") }
    }

    private fun fit(title: String): String {
        if (title.length <= TITLE) return title
        val cut = if (title[TITLE - 2].isHighSurrogate()) TITLE - 2 else TITLE - 1
        return title.take(cut).trimEnd() + "…"
    }
}
