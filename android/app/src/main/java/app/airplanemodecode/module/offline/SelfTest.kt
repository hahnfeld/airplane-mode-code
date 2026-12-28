package app.airplanemodecode.module.offline

import android.os.Build
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.FunctionCall
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.StreamingCallback
import com.google.mlkit.genai.prompt.GenerateContentRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * `offline test` ([Nano.test]): what the models on this phone really take, found by trying them. Each ready model
 * is asked a few short things (a word, a system prompt, an earlier turn, a tool call each way), then longer and
 * longer prompts until one is refused or a word is lost. A line of findings at a time, to [out].
 */
internal class SelfTest(private val nano: Nano, private val out: (String) -> Unit) {
    private class Answer(val text: String, val calls: List<Piece.Call>, val firstMs: Long, val totalMs: Long)

    fun run() {
        out("Airplane Mode Code offline model test")
        out("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (!nano.visible()) out("! The app isn't on screen: AICore will refuse. Run this from the Shell tab and stay on it.")
        nano.environment().forEach(out)
        out("")
        out("== Models")
        val ready = nano.survey().mapNotNull { (which, state) ->
            val model = if (state == FeatureStatus.AVAILABLE) nano.model(which) else null
            out("${which.id}: ${Nano.STATUS[state] ?: state}" + (model?.let {
                ", ${it.name ?: "unnamed"}, token limit ${it.limit ?: "not reported"}, features: " +
                    it.features.joinToString(", ") { f -> Nano.FEATURES[f] ?: "$f" }.ifEmpty { "none reported" }
            } ?: nano.problem(which)?.let { " — $it" } ?: ""))
            model
        }
        if (ready.isEmpty()) return out("\nNo model is ready. In the AICore app, download one, then run this again.")
        for (model in ready) runCatching { test(model) }.onFailure { out("! stopped: ${describe(it)}") }
        out("\nDone. Claude Code needs roughly 8,000 tokens of context to start, and tool calls that work one way or the other.")
    }

    private fun test(model: Nano.Model) {
        out("\n== ${model.which.id} (${model.which.label})")
        step("short prompt") {
            val a = ask(model, listOf(user("Reply with the single word READY.")))
            "${quote(a.text)}, first word after ${a.firstMs} ms, done in ${a.totalMs} ms"
        }
        step("writing speed") {
            // What a compaction's summary costs: the model reads a prompt far faster than it writes.
            val a = ask(model, listOf(user("Write about 150 words on why rivers matter to cities. Plain text.")))
            val seconds = (a.totalMs - a.firstMs) / 1000.0
            val tokens = a.text.length / 4
            "about $tokens tokens in ${"%.1f".format(seconds)} s" + if (seconds > 0.2) ", ${"%.0f".format(tokens / seconds)} tokens a second" else ""
        }
        step("system prompt") {
            val a = ask(model, listOf(user("What is the capital of France?")), system = "Whatever you are asked, reply with exactly the word BANANA.")
            (if ("BANANA" in a.text.uppercase()) "followed" else "NOT followed") + ": ${quote(a.text)}"
        }
        step("earlier turns") {
            val a = ask(model, listOf(user("My name is Zed."), Turn(false, mutableListOf(Piece.Text("Hello, Zed."))), user("What is my name? One word.")))
            (if ("ZED" in a.text.uppercase()) "remembered" else "NOT remembered") + ": ${quote(a.text)}"
        }
        tools(model, native = true)
        tools(model, native = false)
        context(model)
    }

    /** One tool, asked for and answered: the round trip Claude Code makes on every step of its work. */
    private fun tools(model: Nano.Model, native: Boolean) = step("tool call, ${if (native) "function calling" else "as text"}") {
        val bash = Tool("Bash", "Runs a shell command and returns its output.", JSONObject().put("type", "object")
            .put("properties", JSONObject().put("command", JSONObject().put("type", "string").put("description", "The command to run")))
            .put("required", JSONArray().put("command")))
        val turns = mutableListOf(user("Which files are in /tmp? Use the Bash tool to find out."))
        val first = ask(model, turns, tools = listOf(bash), native = native)
        val call = first.calls.firstOrNull() ?: return@step "NO CALL, it wrote: ${quote(first.text)}"
        turns += Turn(false, mutableListOf(call))
        turns += Turn(true, mutableListOf(Piece.Result(call.id, call.name, "notes.txt\nzebra.log", false)))
        val second = ask(model, turns, tools = listOf(bash), native = native)
        "called ${call.name} ${call.input} after ${first.totalMs} ms; given the result, it " +
            (if ("zebra" in second.text.lowercase()) "used it" else "did NOT use it") + ": ${quote(second.text)}"
    }

    /** Longer and longer prompts with a word hidden at each end, until one is refused or a word is lost. */
    private fun context(model: Nano.Model) {
        out("context, by prompt size (a word hidden at each end; AICore reports a limit of ${model.limit ?: "nothing"}):")
        var beyond = false
        for (size in LADDER) {
            if (beyond) break
            val (first, last) = "MARIGOLD" to "LANTERN"
            val prompt = filler(size, first, last)
            val request = nano.request(chat(listOf(user(prompt))), model, native = false, maxOutput = 32)
            val tokens = nano.count(model, request)
            // One step past the reported limit shows whether it's enforced; further is pointless.
            if (model.limit != null && (tokens ?: size) > model.limit) beyond = true
            val line = try {
                val a = generate(model, request)
                val found = listOf(first in a.text.uppercase(), last in a.text.uppercase())
                val verdict = when (found) {
                    listOf(true, true) -> "both words"
                    listOf(true, false) -> "LOST THE END"
                    listOf(false, true) -> "LOST THE START"
                    else -> "LOST BOTH: ${quote(a.text)}"
                }
                if (found != listOf(true, true)) beyond = true
                "$verdict, first word after ${a.firstMs / 1000.0} s"
            } catch (e: Exception) {
                beyond = true
                "REFUSED: ${describe(e)}"
            }
            out("  ${tokens ?: "~$size"} tokens: $line")
            if (size == REPEAT && !beyond) step("  the same prompt again (is the prefix cached?)") {
                "first word after ${generate(model, request).firstMs / 1000.0} s"
            }
        }
    }

    private fun step(name: String, body: () -> String) =
        out("$name: " + try { body() } catch (e: Exception) { "FAILED: ${describe(e)}" })

    private fun describe(e: Throwable): String {
        val code = generateSequence(e) { it.cause }.filterIsInstance<GenAiException>().firstOrNull()?.errorCode
        return (code?.let { "AICore error $it, " } ?: "") + (e.message ?: e.toString()).take(300)
    }

    private fun user(text: String) = Turn(true, mutableListOf(Piece.Text(text)))
    private fun quote(text: String) = "\"" + text.trim().replace('\n', ' ').take(160) + "\""

    private fun chat(turns: List<Turn>, system: String = "", tools: List<Tool> = emptyList()) =
        Chat("", system, turns.toMutableList(), tools, 256, null, false, null)

    private fun ask(model: Nano.Model, turns: List<Turn>, system: String = "", tools: List<Tool> = emptyList(), native: Boolean = false): Answer =
        generate(model, nano.request(chat(turns, system, tools), model, native, 256), text = !native && tools.isNotEmpty())

    /** One request, timed. With [text], tool calls are read out of what the model wrote. */
    private fun generate(model: Nano.Model, request: GenerateContentRequest, text: Boolean = false): Answer {
        val started = System.currentTimeMillis()
        var first = 0L
        val written = StringBuilder()
        val calls = mutableListOf<Piece.Call>()
        val response = runBlocking {
            withTimeout(TEST_MS) {
                model.client.generateContent(request, object : StreamingCallback {
                    override fun onNewText(text: String) {
                        if (first == 0L) first = System.currentTimeMillis() - started
                        synchronized(written) { written.append(text) }
                    }

                    override fun onNewFunctionCall(call: FunctionCall) {
                        if (first == 0L) first = System.currentTimeMillis() - started
                        synchronized(calls) { calls += piece(call) }
                    }
                })
            }
        }
        val total = System.currentTimeMillis() - started
        val candidate = response.candidates.firstOrNull()
        if (written.isEmpty()) written.append(candidate?.text.orEmpty())
        if (calls.isEmpty()) candidate?.functionCalls?.forEach { calls += piece(it) }
        // As the bridge reads a reply: the model's own call markup out of the text, then <tool_call> blocks.
        val plain = StringBuilder()
        val scanner = if (text) TextTools.Scanner { plain.append(it) } else null
        val markup = CallMarkup { scanner?.feed(it) ?: plain.append(it) }
        markup.feed(written.toString())
        val marked = markup.finish()
        if (calls.isEmpty()) calls += marked
        scanner?.finish()?.let { calls += it }
        val shown = plain.toString()
        return Answer(shown, calls, if (first == 0L) total else first, total)
    }

    /** About [tokens] tokens of plain sentences, [first] near the start and [last] near the end, and the question. */
    private fun filler(tokens: Int, first: String, last: String): String {
        val random = java.util.Random(42)
        val body = StringBuilder("Read this document. A question follows at the very end.\n\n")
        var line = 0
        var words = 0
        val wanted = (tokens / TOKENS_PER_WORD).toInt()
        while (words < wanted) {
            line++
            val n = 9 + random.nextInt(8)
            body.append("$line. ").append((1..n).joinToString(" ") { WORDS[random.nextInt(WORDS.size)] }).append(".\n")
            words += n + 1
            if (line == 5) body.append("NOTE A: the opening code word is $first.\n")
        }
        body.append("NOTE B: the closing password is $last.\n")
        repeat(5) { body.append("${++line}. ").append((1..12).joinToString(" ") { WORDS[random.nextInt(WORDS.size)] }).append(".\n") }
        return body.append("\nWhat is the opening code word from NOTE A, and the closing password from NOTE B? Answer with just the two words.").toString()
    }

    private companion object {
        const val TEST_MS = 10 * 60_000L
        val LADDER = listOf(2_000, 4_000, 8_000, 12_000, 16_000, 24_000, 32_000, 48_000, 64_000, 96_000, 128_000)
        const val REPEAT = 8_000
        const val TOKENS_PER_WORD = 1.45
        val WORDS = ("the river station keeps a small lamp near window every morning people carry bread across bridge while gray " +
            "birds circle above quiet market old clock tower rings twice before noon and farmers bring apples carrots onions from " +
            "valley road children count boats on water teacher writes long notes about weather wind rain snow summer garden grows " +
            "slowly behind stone wall where cats sleep under wooden bench travelers ask for maps tea soup blankets then walk north").split(' ')
    }
}
