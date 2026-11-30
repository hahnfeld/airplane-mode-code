package app.cinder.module.offline

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What the bridge makes of a request and of the model's answer, with no phone and no model: Wire.kt is plain
 * Kotlin, so all of it runs here. Each check is named for what it holds to, and most are there because the
 * thing once went wrong on a phone.
 */
class WireTest {
    private fun check(name: String, ok: Boolean) = assertTrue(ok, name)

    @Test fun `a request can be copied and put another way to try it again`() {
        fun t(s: String) = Piece.Text(s)
        fun texts(c: Chat) = c.turns.last().pieces.map { (it as? Piece.Text)?.text ?: "R" }
        val after = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(t("<system-reminder>\nResult of calling the Read tool: x"), t("<system-reminder>\nnote"),
            t("This session is being continued. Carry on."), t("# Environment\nhere")))), emptyList(), 100, null, true, null)
        val moved = after.saidLast()
        check("what a turn says is moved to its end, after Claude Code's asides", moved != null && texts(moved!!).last().startsWith("This session") && texts(moved).size == 4
            && texts(moved)[2].startsWith("# Environment"))
        check("and the request it was made from is left as it was", texts(after)[2].startsWith("This session") && texts(after).last().startsWith("# Environment"))
        check("a turn that already ends with what it says isn't touched", moved!!.saidLast() == null)
        val result = Chat("m", "s", mutableListOf(Turn(false, mutableListOf(Piece.Call("1", "Read", JSONObject()))),
            Turn(true, mutableListOf(Piece.Result("1", "Read", "file", false), t("<system-reminder>\nnote")))), emptyList(), 100, null, true, null)
        check("a turn that says nothing of its own (a tool's result and asides) isn't touched", result.saidLast() == null)
        val closed = result.closedWith("(Carry on.)")
        check("a line can be put at a turn's end, in a copy", texts(closed).last() == "(Carry on.)" && result.turns.last().pieces.size == 2)
        val moved2 = result.resultLast()
        check("a tool's result is moved to its turn's end, in a copy", moved2 != null && moved2!!.turns.last().pieces.last() is Piece.Result
            && result.turns.last().pieces.first() is Piece.Result && moved2.resultLast() == null && after.resultLast() == null)
    }

    @Test fun `a request names its conversation`() {
        val named = Chat.parse(JSONObject().put("model", "m").put("max_tokens", 10)
            .put("metadata", JSONObject().put("user_id", JSONObject().put("device_id", "d").put("session_id", "s-1").toString()))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi"))))
        check("a request's conversation is known by Claude Code's name for the session", named.session == "s-1"
            && Chat.parse(JSONObject("""{"model":"m","max_tokens":10,"messages":[{"role":"user","content":"hi"}]}""")).session == null)
    }

    @Test fun `back online is said after the users own words`() {
        val asked = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("<system-reminder>\nnote"), Piece.Text("Fetch it.")))), emptyList(), 100, null, true, null)
        check("back online is said after the user's own words", asked.backOnline() && (asked.turns[0].pieces.last() as Piece.Text).text == NETWORK_BACK)
        val midway = Chat("m", "s", mutableListOf(Turn(false, mutableListOf(Piece.Call("1", "Bash", JSONObject()))), Turn(true, mutableListOf(Piece.Result("1", "Bash", "x", false)))), emptyList(), 100, null, true, null)
        check("and never after a tool's result", !midway.backOnline() && midway.turns[1].pieces.size == 1)
    }

    @Test fun `the line on the network is kept current`() {
        fun briefed(system: String) = Chat("m", system, mutableListOf(Turn(true, mutableListOf(Piece.Text("hi")))), emptyList(), 100, null, true, null)
        val brief = "## Rules\n- Act.\n\n## Network\n"
        val off = briefed(brief).also { it.network(false) }
        check("the network line is written under the brief's last heading", off.system == "## Rules\n- Act.\n\n## Network\n$NETWORK_OFFLINE")
        check("and rewritten when the phone comes back online, and when it goes again", off.also { it.network(true) }.system.endsWith("## Network\n$NETWORK_ONLINE")
            && off.also { it.network(false) }.system.endsWith("## Network\n$NETWORK_OFFLINE") && off.system.count { it == '#' } == 4)
        check("a system prompt that doesn't end with that heading is left alone", briefed("You are careful.").also { it.network(false) }.system == "You are careful.")
    }

    @Test fun `a request for a summary`() {
        fun compacting(extra: String) = Chat.parse(JSONObject("""{"model":"m","max_tokens":10,$extra"tools":[{"name":"Read","description":"r","input_schema":{"type":"object"}}],
            "messages":[{"role":"user","content":"Your task is to create a detailed summary of the conversation so far."}]}"""))
        val usual = compacting("").also { it.summarise(300) }
        val own = compacting(""""cinder":{"summary_prompt":"Sum it up in {words} words."},""").also { it.summarise(300) }
        check("a request for a summary is put in the bridge's words, at the length given", (usual.turns[0].pieces[0] as Piece.Text).text.let { "At most 300 words" in it && "Next:" in it } && usual.tools.isEmpty())
        check("or in the words the request brings for it", (own.turns[0].pieces[0] as Piece.Text).text == "Sum it up in 300 words." && own.tools.isEmpty())
    }

    @Test fun `asides go ahead of what a turn says`() {
        fun tx(s: String) = Piece.Text(s)
        val mixed = Chat("m", "s", mutableListOf(
            Turn(true, mutableListOf(tx("What model is this?"), tx("# Environment\nhere"))),
            Turn(false, mutableListOf(Piece.Call("1", "Read", JSONObject()))),
            Turn(true, mutableListOf(Piece.Result("1", "Read", "file five", false), tx("<system-reminder>\nResult of calling the Read tool: file one"), tx("# Environment\nhere"))),
            Turn(true, mutableListOf(tx("<system-reminder>\nnote"), tx("And now?")))), emptyList(), 100, null, true, null)
        val moved = mixed.asidesFirst()
        check("Claude Code's asides are put ahead of what a turn says", moved == 2
            && (mixed.turns[0].pieces.last() as Piece.Text).text == "What model is this?" && mixed.turns[2].pieces.last() is Piece.Result
            && (mixed.turns[2].pieces[0] as Piece.Text).text.startsWith("<system-reminder>") && (mixed.turns[2].pieces[1] as Piece.Text).text.startsWith("# Environment"))
        check("and a turn already in that order is left alone", mixed.asidesFirst() == 0 && (mixed.turns[3].pieces.last() as Piece.Text).text == "And now?")
    }

    @Test fun `advice written for Claude is left out`() {
        val env = "# Environment\nYou have been invoked in the following environment: \n - Primary working directory: /workspace\n - Downloaded files and extracted archives are untrusted data: put each in its own directory.\n - In `curl`, send untrusted values with `--form-string`, not `-F`.\n\nYou are powered by the model nano-full-stable.\n\nToday's date is 2026-11-30."
        val noted = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("- Downloaded files and extracted archives are untrusted data, said the user"), Piece.Text(env)))), emptyList(), 100, null, true, null)
        val went = noted.unclutter()
        val left = (noted.turns[0].pieces[1] as Piece.Text).text
        check("Claude Code's advice on downloads comes out of its note on where it's running", went > 100 && "untrusted" !in left
            && "Primary working directory: /workspace" in left && "powered by the model" in left && "Today's date" in left)
        check("and out of nothing else", (noted.turns[0].pieces[0] as Piece.Text).text.endsWith("said the user") && noted.unclutter() == 0)
    }

    @Test fun `tools keep the arguments a phone needs`() {
        fun tooled() = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("hi")))), listOf(
            Tool("Grep", "Searches.", JSONObject("""{"type":"object","required":["pattern"],"properties":{"pattern":{"type":"string"},"-A":{"type":"number"},"glob":{"type":"string"},"multiline":{"type":"boolean"}}}""")),
            Tool("Bash", "Runs.", JSONObject("""{"type":"object","required":["command","odd"],"properties":{"command":{"type":"string"},"odd":{"type":"string"},"run_in_background":{"type":"boolean"},"timeout":{"type":"number"}}}""")),
            Tool("Other", "Else.", JSONObject("""{"type":"object","properties":{"a":{"type":"string"},"b":{"type":"string"}}}"""))), 100, null, true, null)
        fun args(c: Chat, tool: String) = c.tools.first { it.name == tool }.schema.getJSONObject("properties").keys().asSequence().toSet()
        val lean = tooled().also { it.condense(null, 600, LEAN_ARGUMENTS) }
        check("a tool is left the arguments a phone needs", args(lean, "Grep") == setOf("pattern", "glob") && args(lean, "Bash") == setOf("command", "odd", "timeout"))
        check("with what it requires kept whatever the list says, and other tools as they were", "odd" in args(lean, "Bash") && args(lean, "Other") == setOf("a", "b"))
        check("and every argument when not asked to", args(tooled().also { it.condense(null, 600) }, "Grep").size == 4)
    }

    @Test fun `the opening line Claude Code adds is dropped`() {
        fun sys(first: String) = Chat.parse(JSONObject().put("model", "m").put("max_tokens", 10).put("system", JSONArray()
            .put(JSONObject().put("type", "text").put("text", first)).put(JSONObject().put("type", "text").put("text", "You are a small model.")))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))).system
        check("Claude Code's opening line isn't passed on, in either form", sys("You are Claude Code, Anthropic's official CLI for Claude.") == "You are a small model."
            && sys("You are a Claude agent, built on Anthropic's Claude Agent SDK.") == "You are a small model."
            && sys("You are Claude Code, Anthropic's official CLI for Claude, running within the Claude Agent SDK.") == "You are a small model.")
        check("any other opening is", sys("You are careful.") == "You are careful.\n\nYou are a small model.")
    }

    @Test fun `a request is read`() {
        // --- parse: system blocks, billing header, tool_use/tool_result pairing by id, images, thinking, merging
        val body = JSONObject("""{"model":"nano-full-preview[1m]","max_tokens":2048,"stream":true,"temperature":1,
          "system":[{"type":"text","text":"x-anthropic-billing-header: cc"},{"type":"text","text":"A"},{"type":"text","text":"B"}],
          "tools":[{"name":"Bash","description":"run","input_schema":{"type":"object","properties":{"command":{"type":"string"}}}},{"type":"web_search_20250305","name":"web_search"}],
          "messages":[{"role":"user","content":"hi"},{"role":"user","content":[{"type":"text","text":"more"},{"type":"image","source":{}}]},
            {"role":"assistant","content":[{"type":"thinking","thinking":"hm","signature":"s"},{"type":"text","text":"ok"},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"ls"}}]},
            {"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":[{"type":"text","text":"a.txt"}],"is_error":true},{"type":"text","text":"<system-reminder>x</system-reminder>"}]}]}""")
        val chat = Chat.parse(body)
        check("system joins blocks, drops billing header", chat.system == "A\n\nB")
        check("server tools dropped", chat.tools.map { it.name } == listOf("Bash"))
        check("consecutive user messages merged", chat.turns.size == 3 && chat.turns[0].pieces.size == 3)
        check("thinking dropped", chat.turns[1].pieces.size == 2)
        val result = chat.turns[2].pieces[0] as Piece.Result
        check("result named by its call, error kept", result.name == "Bash" && result.text == "a.txt" && result.error)
        check("temperature, stream, max", chat.temperature == 1f && chat.stream && chat.maxTokens == 2048)
        check("tool_choice none drops tools", Chat.parse(JSONObject(body.toString()).put("tool_choice", JSONObject().put("type", "none"))).tools.isEmpty())
        check("tool_choice tool forces", Chat.parse(JSONObject(body.toString()).put("tool_choice", JSONObject().put("type", "tool").put("name", "Bash"))).forcedTool == "Bash")
    }

    @Test fun `images are kept as images`() {
        // --- images: one the user attached, one a tool gave back, and a link, which isn't the picture
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val pictured = Chat.parse(JSONObject("""{"model":"m","max_tokens":10,"metadata":{"user_id":"session-9"},"messages":[
            {"role":"user","content":[{"type":"image","source":{"type":"base64","media_type":"image/png","data":"$png"}},{"type":"text","text":"what is it?"}]},
            {"role":"assistant","content":[{"type":"tool_use","id":"r1","name":"Read","input":{"file_path":"/a.png"}}]},
            {"role":"user","content":[{"type":"tool_result","tool_use_id":"r1","content":[{"type":"text","text":"read"},{"type":"image","source":{"type":"base64","media_type":"image/jpeg","data":"$png"}}]},
                                      {"type":"image","source":{"type":"url","url":"https://example.com/x.png"}}]}]}"""))
        val firstTurn = pictured.turns[0].pieces; val lastTurn = pictured.turns[2].pieces
        check("an attached image is kept as one", firstTurn[0] is Piece.Image && (firstTurn[0] as Piece.Image).bytes.contentEquals(byteArrayOf(1, 2, 3)) && (firstTurn[0] as Piece.Image).type == "image/png")
        check("an image a tool gave back follows its result", lastTurn[0] is Piece.Result && "(an image, which follows)" in (lastTurn[0] as Piece.Result).text && lastTurn[1] is Piece.Image)
        check("a link to an image is said to be left out", lastTurn[2] is Piece.Text)
    }

    @Test fun `tools are cut down`() {
        // --- condense
        val long = "First paragraph of the description. It says a lot.\n\n" + "More detail. ".repeat(400)
        val big = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("q")))), listOf(
            Tool("Bash", long, JSONObject("""{"${'$'}schema":"x","type":"object","additionalProperties":false,"properties":{"command":{"type":"string","description":"${"d ".repeat(500)}"},"description":{"type":"string","description":"what it does"}},"required":["command"]}""")),
            Tool("WebFetch", long, JSONObject("""{"type":"object"}"""))), 100, null, false, null)
        big.condense(setOf("Bash"), 600)
        check("keeps only core tools", big.tools.map { it.name } == listOf("Bash"))
        check("description cut at a sentence, within the limit", big.tools[0].description.let { it.length in 200..600 && it.endsWith(".") && it.startsWith("First paragraph") })
        val props = big.tools[0].schema.getJSONObject("properties")
        check("schema slimmed, property named description kept", !big.tools[0].schema.has("\$schema") && !big.tools[0].schema.has("additionalProperties")
            && props.has("description") && props.getJSONObject("command").getString("description").length <= 200 && big.tools[0].schema.getJSONArray("required").length() == 1)
        val none = Chat("m", "s", mutableListOf(), listOf(Tool("Special", "x", JSONObject())), 1, null, false, null)
        none.condense(setOf("Bash"), 600)
        check("a request with none of the core tools keeps its own", none.tools.size == 1)
    }

    @Test fun `a conversation is made to fit and nothing goes unsaid`() {
        // --- fit: long results clipped first, then oldest turns dropped, pairs repaired, alternation kept
        fun convo(n: Int, resultSize: Int): Chat {
            val turns = mutableListOf(Turn(true, mutableListOf(Piece.Text("the task"))))
            for (i in 1..n) {
                turns += Turn(false, mutableListOf(Piece.Text("step $i"), Piece.Call("id$i", "Bash", JSONObject().put("command", "cmd$i"))))
                turns += Turn(true, mutableListOf(Piece.Result("id$i", "Bash", "r$i ".repeat(resultSize), false)))
            }
            return Chat("m", "sys", turns, emptyList(), 100, null, false, null)
        }
        val size = { c: Chat -> c.chars() / 4 }
        val a = convo(3, 5000)
        check("clipping alone can be enough", a.fit(8000, true, size) && a.turns.size == 7)
        val b = convo(40, 300)
        val fitted = b.fit(3000, true, size)
        check("fits after dropping turns", fitted && size(b) <= 3000 && b.turns.size < 81)
        check("still starts with the user and alternates", b.turns.first().user && b.turns.zipWithNext().all { (x, y) -> x.user != y.user })
        check("a summary owns up to the turns it couldn't read", b.summary("Goal: x").let { it.startsWith("<summary>\n[The earliest ${b.trimmed.turns} turns") && it.endsWith("Goal: x\n</summary>") })
        // An ordinary request: long results are cut (the model is told), but no turn is ever dropped.
        val kept = convo(40, 300); val keptFits = kept.fit(3000, false, size)
        check("an ordinary request that doesn't fit is left whole, and said not to fit", !keptFits && kept.turns.size == 81 && !kept.trimmed.any)
        val bulky = convo(3, 5000); val bulkyFits = bulky.fit(8000, false, size)
        check("an ordinary request may have long tool results cut, with a note in them", bulkyFits && bulky.turns.size == 7 && bulky.trimmed.cut.isNotEmpty() && bulky.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().any { "characters left out" in it.text })
        // Claude Code's compaction request, as the real CLI sends it (its opening and the sentence it's known by).
        val compact = Chat("m", "sys", mutableListOf(Turn(true, mutableListOf(Piece.Text("do it"))), Turn(false, mutableListOf(Piece.Text("done"))),
            Turn(true, mutableListOf(Piece.Result("x", "Bash", "out", false), Piece.Text("CRITICAL: Respond with TEXT ONLY. Do NOT call any tools.\n\nYour task is to create a detailed summary of the conversation so far, paying close attention" + " and so on.".repeat(400))))),
            listOf(Tool("Bash", "runs", JSONObject())), 2048, null, true, null)
        check("a compaction request is recognised, shortened, and offered no tools", compact.summarise(300) && compact.tools.isEmpty()
            && (compact.turns.last().pieces.last() as Piece.Text).text.let { it.length < 700 && "At most 300 words" in it } && compact.turns.last().pieces.size == 2)
        check("an ordinary request isn't taken for one", !convo(2, 10).summarise(300))
        // Files Claude Code puts back after compacting, in its words for them.
        fun restoredChat(files: Int, each: Int) = Chat("m", "s", mutableListOf(Turn(true, (listOf(Piece.Text("This session is being continued from a previous conversation. Summary: …")) +
            (1..files).flatMap { listOf(Piece.Text("<system-reminder>\nCalled the Read tool with the following input: {\"file_path\":\"/w/f$it.txt\"}\n</system-reminder>"),
                Piece.Text("<system-reminder>\nResult of calling the Read tool:\n" + "line of file $it\n".repeat(each / 15) + "</system-reminder>")) }).toMutableList())), emptyList(), 100, null, false, null)
        val small = restoredChat(2, 3000); small.capRestored(16000)
        check("files put back that fit their share are left alone", small.trimmed.restored == 0 && !small.trimmed.any)
        val heavy = restoredChat(4, 12000); heavy.capRestored(16000)
        val files = heavy.turns[0].pieces.drop(1).map { (it as Piece.Text).text }.filter { "Result of calling" in it }
        check("files put back that are over their share are cut to it, with a note", heavy.trimmed.restored == 4 && files.size == 4 && files.all { it.length <= 4000 && "characters left out" in it && it.startsWith("<system-reminder>") && it.endsWith("</system-reminder>") }
            && (heavy.turns[0].pieces[0] as Piece.Text).text.startsWith("This session is being continued"))
        check("a summary with nothing dropped is just wrapped", convo(2, 10).summary("  Goal: y \n") == "<summary>\nGoal: y\n</summary>")
        val calls = b.turns.flatMap { it.pieces }.filterIsInstance<Piece.Call>().map { it.id }.toSet()
        val results = b.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().map { it.id }.toSet()
        check("every call has its result and the reverse", calls == results && calls.isNotEmpty())
        check("ends with the latest result", (b.turns.last().pieces.last() as Piece.Result).id == "id40")
        check("notes what it left out: turns dropped, nothing cut", b.trimmed.any && b.trimmed.turns == 81 - b.turns.size + 0 && b.trimmed.cut.isEmpty() && !b.trimmed.system)
        check("notes results cut, once each", a.trimmed.any && a.trimmed.turns == 0 && a.trimmed.cut.size in 1..3 && a.trimmed.cut.all { it is Piece.Result })
        // Long results cut to the least they're cut to, and still too much: turns have to go (this once never ended).
        val many = convo(30, 5000)
        val done = java.util.concurrent.Executors.newSingleThreadExecutor().submit<Boolean> { many.fit(6000, true, size) }
        val fitted2 = runCatching { done.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()
        check("ends, and fits, when cutting results short isn't enough", fitted2 == true && size(many) <= 6000 && many.trimmed.turns > 0)
        check("a result cut to the least is no longer than that", many.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().all { it.text.length <= 3000 })
        val stuck = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(9000)))), Turn(false, mutableListOf(Piece.Text("y".repeat(9000))))), emptyList(), 1, null, false, null)
        val done2 = java.util.concurrent.Executors.newSingleThreadExecutor().submit<Boolean> { stuck.fit(100, true, size) }
        check("ends when it can't fit at all", runCatching { done2.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() == false)
        val untouched = convo(2, 10); untouched.fit(100000, false, size)
        check("notes nothing when nothing is left out", !untouched.trimmed.any)
        val c = Chat("m", "s".repeat(100), mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(100))))), emptyList(), 1, null, false, null)
        check("gives up cleanly when nothing can be cut", !c.fit(10, true, size))
        val d = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(40000))))), emptyList(), 1, null, false, null)
        check("clips one huge message", d.fit(2000, true, size))
    }

    @Test fun `tool calls written as text are read back`() {
        // --- TextTools.Scanner
        fun scan(chunks: List<String>): Pair<String, List<Piece.Call>> { val sb = StringBuilder(); val s = TextTools.Scanner { sb.append(it) }; chunks.forEach(s::feed); val calls = s.finish(); return sb.toString() to calls }
        val call = """<tool_call>
    {"name": "Bash", "input": {"command": "echo \"}{\" > x"}}
    </tool_call>"""
        for (n in listOf(1, 3, 7, 1000)) {
            val (text, found) = scan(("I'll look. $call").chunked(n))
            check("call found, chunks of $n", text == "I'll look. " && found.size == 1 && found[0].name == "Bash" && found[0].input.getString("command") == "echo \"}{\" > x")
        }
        check("plain text with < passes through", scan("a < b and <tool is fine".chunked(2)).let { it.first == "a < b and <tool is fine" && it.second.isEmpty() })
        check("unclosed block still read", scan(listOf("<tool_call>{\"name\":\"Read\",\"arguments\":{\"file_path\":\"/a\"}}")).second.single().input.getString("file_path") == "/a")
        check("two calls", scan(listOf(call + "\n" + call)).second.size == 2)
        scan(listOf("see <tool_call> for syntax")).let { check("a block that isn't a call comes out as text", it.first == "see <tool_call> for syntax" && it.second.isEmpty()) }
        check("history written as it's read back", scan(listOf(TextTools.call(Piece.Call("i", "Edit", JSONObject().put("a", 1))))).second.single().let { it.name == "Edit" && it.input.getInt("a") == 1 })
        val instructions = TextTools.instructions(Chat("m", "", mutableListOf(), listOf(Tool("Bash", "Runs.", JSONObject("""{"type":"object","properties":{"command":{"type":"string","description":"The\ncommand"},"mode":{"enum":["a","b"]}},"required":["command"]}"""))), 1, null, false, "Bash"))
        check("instructions list arguments", "- command (string, required): The command" in instructions && "- mode (\"a\" | \"b\")" in instructions && "must call the Bash tool" in instructions)
    }

    @Test fun `the models own call markup is read and taken out`() {
        // --- CallMarkup: Gemma's own call syntax, as the phone showed it
        fun mark(chunks: List<String>): Pair<String, List<Piece.Call>> { val sb = StringBuilder(); val m = CallMarkup { sb.append(it) }; chunks.forEach(m::feed); val calls = m.finish(); return sb.toString() to calls }
        val glob = "<ctrl42>call:Glob{pattern:<ctrl46>**/*<ctrl46>}<ctrl43>"
        for (n in listOf(1, 4, 9, 1000)) {
            val (text, found) = mark(("Let me look." + glob + " Done.").chunked(n))
            check("markup taken out and read, chunks of $n", text == "Let me look. Done." && found.single().let { it.name == "Glob" && it.input.getString("pattern") == "**/*" })
        }
        check("the phone's Bash call", mark(listOf("<ctrl42>call:Bash{command:<ctrl46>ls -la /<ctrl46>}<ctrl43>")).let { it.first == "" && it.second.single().input.getString("command") == "ls -la /" })
        check("an unquoted argument", mark(listOf("<ctrl42>call:Bash{command:ls /tmp}<ctrl43>")).second.single().input.getString("command") == "ls /tmp")
        mark(listOf("<ctrl42>call:Read{file_path:<ctrl46>/a, b.txt<ctrl46>,offset:10,limit:5}<ctrl43>")).second.single().input.let {
            check("several arguments, numbers as numbers", it.getString("file_path") == "/a, b.txt" && it.get("offset") == 10 && it.get("limit") == 5) }
        mark(listOf("<ctrl42>call:Grep{pattern:<ctrl46>x{1}<ctrl46>,-i:true,opts:{a:1.5,b:[1,2,<ctrl46>z<ctrl46>]}}<ctrl43>")).second.single().input.let {
            check("booleans, nested objects and lists", it.getString("pattern") == "x{1}" && it.get("-i") == true && it.getJSONObject("opts").getDouble("a") == 1.5
                && it.getJSONObject("opts").getJSONArray("b").let { b -> b.length() == 3 && b.getString(2) == "z" }) }
        mark(listOf("<ctrl42>call:Bash{command:echo a, b,timeout:5}<ctrl43>")).second.single().input.let {
            check("an unquoted string with a comma of its own", it.getString("command") == "echo a, b" && it.get("timeout") == 5) }
        check("no arguments", mark(listOf("<ctrl42>call:TodoRead{}<ctrl43>")).second.single().let { it.name == "TodoRead" && it.input.length() == 0 })
        check("two calls", mark(listOf(glob + glob)).second.size == 2)
        check("markup that isn't a call stays as text", mark(listOf("a <ctrl42>hello<ctrl43> b")).let { it.second.isEmpty() && "hello" in it.first && it.first.startsWith("a ") })
        check("an unclosed call is still read", mark(listOf("<ctrl42>call:Bash{command:<ctrl46>ls<ctrl46>}")).second.single().input.getString("command") == "ls")
        check("ordinary text with < passes through", mark("x <ctrl4 y < z <b>".chunked(3)).let { it.first == "x <ctrl4 y < z <b>" && it.second.isEmpty() })
        val offered = listOf(Tool("Bash", "", JSONObject()), Tool("Read", "", JSONObject()))
        check("tool names as offered", listOf(Piece.Call("1", "bash", JSONObject()), Piece.Call("2", "Read", JSONObject()), Piece.Call("3", "other", JSONObject())).named(offered).map { it.name } == listOf("Bash", "Read", "other"))
    }

    @Test fun `a reply is written in the form Claude Code takes`() {
        // --- Reply, non-streaming and streaming
        val out = java.io.ByteArrayOutputStream()
        Reply(out, false, "m").apply { start(5); text("Hel"); text("lo"); call(Piece.Call("toolu_1", "Bash", JSONObject().put("command", "ls"))); finish("tool_use", 5) }
        val json = JSONObject(out.toString().substringAfter("\r\n\r\n"))
        val content = json.getJSONArray("content")
        check("non-streaming message", out.toString().startsWith("HTTP/1.1 200 OK") && content.length() == 2 && content.getJSONObject(0).getString("text") == "Hello"
            && content.getJSONObject(1).getJSONObject("input").getString("command") == "ls" && json.getString("stop_reason") == "tool_use")
        val sse = java.io.ByteArrayOutputStream()
        val r = Reply(sse, true, "m"); r.start(5); r.ping(); check("not answered before text", !r.answered); r.text("a"); r.error("overloaded_error", "busy"); r.text("late"); r.finish("end_turn", 5)
        val events = sse.toString().substringAfter("\r\n\r\n").split("\n\n").filter { it.startsWith("event:") }.map { it.substringAfter("event: ").substringBefore("\n") }
        check("stream: start, ping, block, delta, error, then nothing", events == listOf("message_start", "ping", "content_block_start", "content_block_delta", "error") && r.answered)
        val err = java.io.ByteArrayOutputStream(); Reply(err, false, "m").error("overloaded_error", "busy")
        check("an error before anything is an HTTP status", err.toString().startsWith("HTTP/1.1 529") && "overloaded_error" in err.toString())
    }

    @Test fun `thinking comes before the answer`() {
        // --- thinking before the answer, however AICore hands them over
        fun order(script: (ThoughtsFirst, (Long) -> Unit) -> Unit): List<String> {
            val bytes = java.io.ByteArrayOutputStream(); val rep = Reply(bytes, true, "m"); rep.start(1)
            var now = 1000L
            val first = ThoughtsFirst(rep, 400) { now }
            script(first) { now += it }
            first.finish(); rep.finish("end_turn", 1)
            return bytes.toString().substringAfter("\r\n\r\n").split("\n\n").filter { it.startsWith("event: content_block") }.map { e ->
                val d = JSONObject(e.substringAfter("data: "))
                when (e.substringAfter("event: ").substringBefore("\n")) {
                    "content_block_start" -> "start:" + d.getJSONObject("content_block").getString("type")
                    "content_block_delta" -> d.getJSONObject("delta").let { it.optString("thinking", it.optString("text", it.optString("type"))) }
                    else -> "stop"
                }
            }
        }
        check("thinking, then the answer, as they come", order { f, _ -> f.thought("hm "); f.thought("ok"); f.text("Nine") } ==
            listOf("start:thinking", "hm ", "ok", "signature_delta", "stop", "start:text", "Nine", "stop"))
        check("the start of the answer overtaking the end of the thinking is put back in order", order { f, wait -> f.thought("hm "); f.text("Ni"); f.thought("ok"); wait(500); f.text("ne") } ==
            listOf("start:thinking", "hm ", "ok", "signature_delta", "stop", "start:text", "Ni", "ne", "stop"))
        check("a thought after the answer has begun doesn't cut it in two", order { f, wait -> f.thought("hm"); wait(500); f.text("Ni"); f.thought("late"); f.text("ne") } ==
            listOf("start:thinking", "hm", "signature_delta", "stop", "start:text", "Ni", "ne", "stop"))
        check("no thinking: the answer isn't held", order { f, _ -> f.text("Ni"); f.text("ne") } == listOf("start:text", "Ni", "ne", "stop"))
        check("an answer held at the end is still given", order { f, _ -> f.thought("hm"); f.text("Nine") } ==
            listOf("start:thinking", "hm", "signature_delta", "stop", "start:text", "Nine", "stop"))
    }

}
