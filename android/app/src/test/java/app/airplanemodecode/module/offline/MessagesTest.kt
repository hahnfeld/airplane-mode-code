package app.airplanemodecode.module.offline

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What the bridge makes of a request and of the model's answer, with no phone and no model: Messages.kt, Fitting.kt,
 * TextTools.kt and Reply.kt are plain Kotlin, so all of it runs here. Each test is named for what it holds to, and
 * most are there because the thing once went wrong on a phone.
 */
class MessagesTest {
    @Test fun `a request names its conversation`() {
        val named = Chat.parse(JSONObject().put("model", "m").put("max_tokens", 10)
            .put("metadata", JSONObject().put("user_id", JSONObject().put("device_id", "d").put("session_id", "s-1").toString()))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi"))))
        assertEquals("s-1", named.session, "a request's conversation is known by Claude Code's name for the session")
        assertNull(Chat.parse(JSONObject("""{"model":"m","max_tokens":10,"messages":[{"role":"user","content":"hi"}]}""")).session)
    }

    @Test fun `back online is said after the users own words`() {
        val asked = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("<system-reminder>\nnote"), Piece.Text("Fetch it.")))), emptyList(), 100, null, true, null)
        assertTrue(asked.backOnline(), "back online is said after the user's own words")
        assertEquals(NETWORK_BACK, (asked.turns[0].pieces.last() as Piece.Text).text)
        val midway = Chat("m", "s", mutableListOf(Turn(false, mutableListOf(Piece.Call("1", "Bash", JSONObject()))), Turn(true, mutableListOf(Piece.Result("1", "Bash", "x", false)))), emptyList(), 100, null, true, null)
        assertFalse(midway.backOnline(), "and never after a tool's result")
        assertEquals(1, midway.turns[1].pieces.size)
    }

    @Test fun `an add-ons lines are given once the user says its word`() {
        val brief = "## Environment\n- Installed: bash.\n\n## Network\n"
        val notes = mapOf("phone" to "- Phone Use is on.\n- Android's commands work here.\n", "other" to "- Other.\n")
        fun asked(vararg pieces: Piece) = Chat("m", brief, mutableListOf(Turn(true, pieces.toMutableList())), emptyList(), 100, null, true, null).also { it.notes(notes) }
        val given = "## Environment\n- Installed: bash.\n- Phone Use is on.\n- Android's commands work here.\n\n## Network\n"
        assertEquals(brief, asked(Piece.Text("Fix the tests.")).system, "not in a conversation that doesn't mention it")
        assertEquals(given, asked(Piece.Text("What is the Phone's battery level?")).system, "under what's installed, once the user says the word, and only that add-on's")
        assertEquals(given, asked(Piece.Text("both my phones")).system, "\"phones\" is the word too")
        assertEquals(given, asked(Piece.Text("the phone’s clock")).system, "and \"phone’s\"")
        for (said in listOf("Is this a smartphone?", "rename phoneNumber", "PhoneUtils.kt", "phonetics", "an iPhone"))
            assertEquals(brief, asked(Piece.Text(said)).system, "a word that only begins or ends with it isn't: $said")
        assertEquals(brief, asked(Piece.Text("<system-reminder>\nphone"), Piece.Text("# Environment\nphone"), Piece.Text("hi")).system, "nor is one in Claude Code's own notes")
        assertEquals(brief, asked(Piece.Result("1", "Bash", "phone", false)).system, "nor one in a tool's result")
        assertEquals(brief, asked(Piece.Text("This session is being continued from a previous conversation. The user is on an Android phone.")).system,
            "nor one in the summary a conversation restarts from")
        val two = Chat("m", brief, mutableListOf(Turn(true, mutableListOf(Piece.Text("the other phone")))), emptyList(), 100, null, true, null).also { it.notes(notes) }
        assertEquals("## Environment\n- Installed: bash.\n- Phone Use is on.\n- Android's commands work here.\n- Other.\n\n## Network\n", two.system,
            "two add-ons' words both said: both, in the order given")
        assertEquals(given + NETWORK_ONLINE, asked(Piece.Text("my phone")).also { it.network(true) }.system, "the heading the network line goes under is still last")
    }

    @Test fun `the line on the network is kept current`() {
        fun briefed(system: String) = Chat("m", system, mutableListOf(Turn(true, mutableListOf(Piece.Text("hi")))), emptyList(), 100, null, true, null)
        val brief = "## Rules\n- Act.\n\n## Network\n"
        val off = briefed(brief).also { it.network(false) }
        assertEquals("## Rules\n- Act.\n\n## Network\n$NETWORK_OFFLINE", off.system, "the network line is written under the brief's last heading")
        off.network(true)
        assertTrue(off.system.endsWith("## Network\n$NETWORK_ONLINE"), "and rewritten when the phone comes back online: ${off.system}")
        off.network(false)
        assertTrue(off.system.endsWith("## Network\n$NETWORK_OFFLINE"), "and when it goes again: ${off.system}")
        assertEquals(4, off.system.count { it == '#' }, "with no second heading: ${off.system}")
        assertEquals("You are careful.", briefed("You are careful.").also { it.network(false) }.system, "a system prompt that doesn't end with that heading is left alone")
    }

    @Test fun `a request for a summary`() {
        val compacting = Chat.parse(JSONObject("""{"model":"m","max_tokens":10,"tools":[{"name":"Read","description":"r","input_schema":{"type":"object"}}],
            "messages":[{"role":"user","content":"Your task is to create a detailed summary of the conversation so far."}]}"""))
        assertTrue(compacting.summarise(300))
        val asked = (compacting.turns[0].pieces[0] as Piece.Text).text
        assertTrue("At most 300 words" in asked && "Next:" in asked, "it's put in the bridge's words, at the length given")
        assertTrue(compacting.tools.isEmpty(), "and offered no tools")
    }

    private fun said(vararg pieces: Piece) = Chat("m", "s", mutableListOf(Turn(true, pieces.toMutableList())), listOf(Tool("Bash", "runs", JSONObject())), 100, null, true, null)
    private val compaction = "CRITICAL: Respond with TEXT ONLY.\n\nYour task is to create a detailed summary of the conversation so far, paying close attention to the user's explicit requests."

    @Test fun `a user who asks for a summary in their own words isn't compacting`() {
        val own = "Please create a detailed summary of the conversation and save it to NOTES.md"
        val chat = said(Piece.Text(own))
        assertFalse(chat.summarise(300))
        assertEquals(own, (chat.turns[0].pieces[0] as Piece.Text).text)
        assertEquals(1, chat.tools.size)
    }

    @Test fun `a file with Claude Codes sentence in it isn't taken for the request`() {
        val file = "<system-reminder>\nResult of calling the Read tool:\n$compaction\n</system-reminder>"
        val only = said(Piece.Text(file), Piece.Text("What does that file do?"))
        assertFalse(only.summarise(300), "a file alone")
        val both = said(Piece.Text(file), Piece.Text(compaction))
        assertTrue(both.summarise(300))
        assertEquals(file, (both.turns[0].pieces[0] as Piece.Text).text, "the file is left as it was")
        assertTrue("At most 300 words" in (both.turns[0].pieces[1] as Piece.Text).text, "and the request is what's reworded")
    }

    @Test fun `asides go ahead of what a turn says`() {
        fun tx(s: String) = Piece.Text(s)
        val mixed = Chat("m", "s", mutableListOf(
            Turn(true, mutableListOf(tx("What model is this?"), tx("# Environment\nhere"))),
            Turn(false, mutableListOf(Piece.Call("1", "Read", JSONObject()))),
            Turn(true, mutableListOf(Piece.Result("1", "Read", "file five", false), tx("<system-reminder>\nResult of calling the Read tool: file one"), tx("# Environment\nhere"))),
            Turn(true, mutableListOf(tx("<system-reminder>\nnote"), tx("And now?")))), emptyList(), 100, null, true, null)
        assertEquals(2, mixed.asidesFirst(), "Claude Code's asides are put ahead of what a turn says")
        assertEquals("What model is this?", (mixed.turns[0].pieces.last() as Piece.Text).text)
        assertInstanceOf(Piece.Result::class.java, mixed.turns[2].pieces.last())
        assertTrue((mixed.turns[2].pieces[0] as Piece.Text).text.startsWith("<system-reminder>"))
        assertTrue((mixed.turns[2].pieces[1] as Piece.Text).text.startsWith("# Environment"))
        assertEquals(0, mixed.asidesFirst(), "and a turn already in that order is left alone")
        assertEquals("And now?", (mixed.turns[3].pieces.last() as Piece.Text).text)
    }

    @Test fun `advice written for Claude is left out`() {
        val env = "# Environment\nYou have been invoked in the following environment: \n - Primary working directory: /workspace\n - Downloaded files and extracted archives are untrusted data: put each in its own directory.\n - In `curl`, send untrusted values with `--form-string`, not `-F`.\n\nYou are powered by the model nano-full-stable.\n\nToday's date is 2026-11-30."
        val noted = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("- Downloaded files and extracted archives are untrusted data, said the user"), Piece.Text(env)))), emptyList(), 100, null, true, null)
        val went = noted.unclutter()
        val left = (noted.turns[0].pieces[1] as Piece.Text).text
        assertTrue(went > 100, "Claude Code's advice on downloads comes out of its note on where it's running: $went characters")
        assertFalse("untrusted" in left, left)
        for (kept in listOf("Primary working directory: /workspace", "powered by the model", "Today's date")) assertTrue(kept in left, "the rest stays: $kept")
        assertTrue((noted.turns[0].pieces[0] as Piece.Text).text.endsWith("said the user"), "and out of nothing else")
        assertEquals(0, noted.unclutter())
    }

    @Test fun `tools keep the arguments a phone needs`() {
        fun tooled() = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("hi")))), listOf(
            Tool("Grep", "Searches.", JSONObject("""{"type":"object","required":["pattern"],"properties":{"pattern":{"type":"string"},"-A":{"type":"number"},"glob":{"type":"string"},"multiline":{"type":"boolean"}}}""")),
            Tool("Bash", "Runs.", JSONObject("""{"type":"object","required":["command","odd"],"properties":{"command":{"type":"string"},"odd":{"type":"string"},"run_in_background":{"type":"boolean"},"timeout":{"type":"number"}}}""")),
            Tool("Other", "Else.", JSONObject("""{"type":"object","properties":{"a":{"type":"string"},"b":{"type":"string"}}}"""))), 100, null, true, null)
        fun args(c: Chat, tool: String) = c.tools.first { it.name == tool }.schema.getJSONObject("properties").keys().asSequence().toSet()
        val lean = tooled().also { it.condense(null, 600, LEAN_ARGUMENTS) }
        assertEquals(setOf("pattern", "glob"), args(lean, "Grep"), "a tool is left the arguments a phone needs")
        assertEquals(setOf("command", "odd", "timeout"), args(lean, "Bash"), "with what it requires kept whatever the list says")
        assertEquals(setOf("a", "b"), args(lean, "Other"), "and other tools as they were")
        assertEquals(4, args(tooled().also { it.condense(null, 600) }, "Grep").size, "and every argument when not asked to")
    }

    @Test fun `the opening line Claude Code adds is dropped`() {
        fun sys(first: String) = Chat.parse(JSONObject().put("model", "m").put("max_tokens", 10).put("system", JSONArray()
            .put(JSONObject().put("type", "text").put("text", first)).put(JSONObject().put("type", "text").put("text", "You are a small model.")))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))).system
        for (opening in listOf("You are Claude Code, Anthropic's official CLI for Claude.", "You are a Claude agent, built on Anthropic's Claude Agent SDK.",
                "You are Claude Code, Anthropic's official CLI for Claude, running within the Claude Agent SDK."))
            assertEquals("You are a small model.", sys(opening), "Claude Code's opening line isn't passed on, in any form: $opening")
        assertEquals("You are careful.\n\nYou are a small model.", sys("You are careful."), "any other opening is")
    }

    @Test fun `a request is read`() {
        // System blocks, the billing header, tool_use and tool_result paired by id, images, thinking, turns merged.
        val body = JSONObject("""{"model":"nano-full-preview[1m]","max_tokens":2048,"stream":true,"temperature":1,
          "system":[{"type":"text","text":"x-anthropic-billing-header: cc"},{"type":"text","text":"A"},{"type":"text","text":"B"}],
          "tools":[{"name":"Bash","description":"run","input_schema":{"type":"object","properties":{"command":{"type":"string"}}}},{"type":"web_search_20250305","name":"web_search"}],
          "messages":[{"role":"user","content":"hi"},{"role":"user","content":[{"type":"text","text":"more"},{"type":"image","source":{}}]},
            {"role":"assistant","content":[{"type":"thinking","thinking":"hm","signature":"s"},{"type":"text","text":"ok"},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"ls"}}]},
            {"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":[{"type":"text","text":"a.txt"}],"is_error":true},{"type":"text","text":"<system-reminder>x</system-reminder>"}]}]}""")
        val chat = Chat.parse(body)
        assertEquals("A\n\nB", chat.system, "system joins blocks, drops billing header")
        assertEquals(listOf("Bash"), chat.tools.map { it.name }, "server tools dropped")
        assertEquals(3, chat.turns.size, "consecutive user messages merged")
        assertEquals(3, chat.turns[0].pieces.size)
        assertEquals(2, chat.turns[1].pieces.size, "thinking dropped")
        val result = chat.turns[2].pieces[0] as Piece.Result
        assertEquals("Bash", result.name, "result named by its call")
        assertEquals("a.txt", result.text)
        assertTrue(result.error, "error kept")
        assertEquals(1f, chat.temperature)
        assertTrue(chat.stream)
        assertEquals(2048, chat.maxTokens)
        assertTrue(Chat.parse(JSONObject(body.toString()).put("tool_choice", JSONObject().put("type", "none"))).tools.isEmpty(), "tool_choice none drops tools")
        assertEquals("Bash", Chat.parse(JSONObject(body.toString()).put("tool_choice", JSONObject().put("type", "tool").put("name", "Bash"))).forcedTool, "tool_choice tool forces")
    }

    @Test fun `images are kept as images`() {
        // One the user attached, one a tool gave back, and a link, which isn't the picture.
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val pictured = Chat.parse(JSONObject("""{"model":"m","max_tokens":10,"metadata":{"user_id":"session-9"},"messages":[
            {"role":"user","content":[{"type":"image","source":{"type":"base64","media_type":"image/png","data":"$png"}},{"type":"text","text":"what is it?"}]},
            {"role":"assistant","content":[{"type":"tool_use","id":"r1","name":"Read","input":{"file_path":"/a.png"}}]},
            {"role":"user","content":[{"type":"tool_result","tool_use_id":"r1","content":[{"type":"text","text":"read"},{"type":"image","source":{"type":"base64","media_type":"image/jpeg","data":"$png"}}]},
                                      {"type":"image","source":{"type":"url","url":"https://example.com/x.png"}}]}]}"""))
        val firstTurn = pictured.turns[0].pieces; val lastTurn = pictured.turns[2].pieces
        val attached = assertInstanceOf(Piece.Image::class.java, firstTurn[0], "an attached image is kept as one")
        assertArrayEquals(byteArrayOf(1, 2, 3), attached.bytes)
        assertEquals("image/png", attached.type)
        val result = assertInstanceOf(Piece.Result::class.java, lastTurn[0], "an image a tool gave back follows its result")
        assertTrue("(an image, which follows)" in result.text, result.text)
        assertInstanceOf(Piece.Image::class.java, lastTurn[1])
        assertInstanceOf(Piece.Text::class.java, lastTurn[2], "a link to an image is said to be left out")
    }

    @Test fun `tools are cut down`() {
        val long = "First paragraph of the description. It says a lot.\n\n" + "More detail. ".repeat(400)
        val big = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("q")))), listOf(
            Tool("Bash", long, JSONObject("""{"${'$'}schema":"x","type":"object","additionalProperties":false,"properties":{"command":{"type":"string","description":"${"d ".repeat(500)}"},"description":{"type":"string","description":"what it does"}},"required":["command"]}""")),
            Tool("WebFetch", long, JSONObject("""{"type":"object"}"""))), 100, null, false, null)
        big.condense(setOf("Bash"), 600)
        assertEquals(listOf("Bash"), big.tools.map { it.name }, "keeps only core tools")
        val description = big.tools[0].description
        assertTrue(description.length in 200..600, "description cut within the limit: ${description.length}")
        assertTrue(description.endsWith(".") && description.startsWith("First paragraph"), "at a sentence: $description")
        val schema = big.tools[0].schema
        val props = schema.getJSONObject("properties")
        assertFalse(schema.has("\$schema") || schema.has("additionalProperties"), "schema slimmed: $schema")
        assertTrue(props.has("description"), "a property named description kept")
        assertTrue(props.getJSONObject("command").getString("description").length <= 200, "arguments' own notes cut shorter")
        assertEquals(1, schema.getJSONArray("required").length())
        val none = Chat("m", "s", mutableListOf(), listOf(Tool("Special", "x", JSONObject())), 1, null, false, null)
        none.condense(setOf("Bash"), 600)
        assertEquals(1, none.tools.size, "a request with none of the core tools keeps its own")
    }

    // ---------------- making it fit ----------------

    private fun convo(n: Int, resultSize: Int) = convo(n) { "r$it ".repeat(resultSize) }

    @Test fun `long results are clipped first, once each, and that can be enough`() {
        val a = convo(3, 5000)
        assertTrue(a.fit(8000, true, quarter), "clipping alone can be enough")
        assertEquals(7, a.turns.size)
        assertTrue(a.trimmed.any)
        assertEquals(0, a.trimmed.turns)
        assertTrue(a.trimmed.cut.size in 1..3 && a.trimmed.cut.all { it is Piece.Result }, "notes results cut, once each: ${a.trimmed.cut.size}")
    }

    @Test fun `a summary is written from the latest turns, in pairs, and says what it left out`() {
        val b = convo(40, 300)
        assertTrue(b.fit(3000, true, quarter), "fits after dropping turns")
        assertTrue(quarter(b) <= 3000, "${quarter(b)}")
        assertTrue(b.turns.size < 81, "${b.turns.size}")
        assertTrue(b.turns.first().user && b.turns.zipWithNext().all { (x, y) -> x.user != y.user }, "still starts with the user and alternates")
        val summary = b.summary("Goal: x")
        assertTrue(summary.startsWith("<summary>\n[The earliest ${b.trimmed.turns} turns") && summary.endsWith("Goal: x\n</summary>"), "a summary owns up to the turns it couldn't read: $summary")
        val calls = b.turns.flatMap { it.pieces }.filterIsInstance<Piece.Call>().map { it.id }.toSet()
        val results = b.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().map { it.id }.toSet()
        assertEquals(results, calls, "every call has its result and the reverse")
        assertTrue(calls.isNotEmpty())
        assertEquals("id40", (b.turns.last().pieces.last() as Piece.Result).id, "ends with the latest result")
        assertTrue(b.trimmed.any, "notes what it left out")
        assertEquals(81 - b.turns.size, b.trimmed.turns, "the turns dropped")
        assertTrue(b.trimmed.cut.isEmpty(), "and nothing cut")
        assertFalse(b.trimmed.system)
    }

    @Test fun `an ordinary request has results cut and never a turn dropped`() {
        val kept = convo(40, 300)
        assertFalse(kept.fit(3000, false, quarter), "an ordinary request that doesn't fit is said not to fit")
        assertEquals(81, kept.turns.size, "and left whole")
        assertFalse(kept.trimmed.any)
        val bulky = convo(3, 5000)
        assertTrue(bulky.fit(8000, false, quarter), "an ordinary request may have long tool results cut")
        assertEquals(7, bulky.turns.size)
        assertTrue(bulky.trimmed.cut.isNotEmpty())
        assertTrue(bulky.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().any { "characters left out" in it.text }, "with a note in them")
        val untouched = convo(2, 10)
        untouched.fit(100000, false, quarter)
        assertFalse(untouched.trimmed.any, "notes nothing when nothing is left out")
    }

    @Test fun `Claude Codes compaction request is recognised and shortened`() {
        // As the real CLI sends it: its opening, and the sentence it's known by.
        val compact = Chat("m", "sys", mutableListOf(Turn(true, mutableListOf(Piece.Text("do it"))), Turn(false, mutableListOf(Piece.Text("done"))),
            Turn(true, mutableListOf(Piece.Result("x", "Bash", "out", false), Piece.Text("CRITICAL: Respond with TEXT ONLY. Do NOT call any tools.\n\nYour task is to create a detailed summary of the conversation so far, paying close attention" + " and so on.".repeat(400))))),
            listOf(Tool("Bash", "runs", JSONObject())), 2048, null, true, null)
        assertTrue(compact.summarise(300), "a compaction request is recognised")
        assertTrue(compact.tools.isEmpty(), "and offered no tools")
        val asked = (compact.turns.last().pieces.last() as Piece.Text).text
        assertTrue(asked.length < 700 && "At most 300 words" in asked, "and shortened: $asked")
        assertEquals(2, compact.turns.last().pieces.size)
        assertFalse(convo(2, 10).summarise(300), "an ordinary request isn't taken for one")
        assertEquals("<summary>\nGoal: y\n</summary>", convo(2, 10).summary("  Goal: y \n"), "a summary with nothing dropped is just wrapped")
    }

    @Test fun `files put back after compacting are cut to their share`() {
        // In Claude Code's words for them.
        fun restoredChat(files: Int, each: Int) = Chat("m", "s", mutableListOf(Turn(true, (listOf(Piece.Text("This session is being continued from a previous conversation. Summary: …")) +
            (1..files).flatMap { listOf(Piece.Text("<system-reminder>\nCalled the Read tool with the following input: {\"file_path\":\"/w/f$it.txt\"}\n</system-reminder>"),
                Piece.Text("<system-reminder>\nResult of calling the Read tool:\n" + "line of file $it\n".repeat(each / 15) + "</system-reminder>")) }).toMutableList())), emptyList(), 100, null, false, null)
        val small = restoredChat(2, 3000); small.capRestored(16000)
        assertEquals(0, small.trimmed.restored, "files put back that fit their share are left alone")
        assertFalse(small.trimmed.any)
        val heavy = restoredChat(4, 12000); heavy.capRestored(16000)
        val files = heavy.turns[0].pieces.drop(1).map { (it as Piece.Text).text }.filter { "Result of calling" in it }
        assertEquals(4, heavy.trimmed.restored, "files put back that are over their share are cut to it")
        assertEquals(4, files.size)
        for (file in files) {
            assertTrue(file.length <= 4000, "${file.length}")
            assertTrue("characters left out" in file, "with a note")
            assertTrue(file.startsWith("<system-reminder>") && file.endsWith("</system-reminder>"), "and its start and end")
        }
        assertTrue((heavy.turns[0].pieces[0] as Piece.Text).text.startsWith("This session is being continued"))
    }

    @Test fun `making it fit always ends`() {
        // Long results cut to the least they're cut to, and still too much: turns have to go (this once never ended).
        val many = convo(30, 5000)
        val done = java.util.concurrent.Executors.newSingleThreadExecutor().submit<Boolean> { many.fit(6000, true, quarter) }
        assertEquals(true, runCatching { done.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull(), "ends, and fits, when cutting results short isn't enough")
        assertTrue(quarter(many) <= 6000, "${quarter(many)}")
        assertTrue(many.trimmed.turns > 0)
        assertTrue(many.turns.flatMap { it.pieces }.filterIsInstance<Piece.Result>().all { it.text.length <= 3000 }, "a result cut to the least is no longer than that")
        val stuck = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(9000)))), Turn(false, mutableListOf(Piece.Text("y".repeat(9000))))), emptyList(), 1, null, false, null)
        val done2 = java.util.concurrent.Executors.newSingleThreadExecutor().submit<Boolean> { stuck.fit(100, true, quarter) }
        assertEquals(false, runCatching { done2.get(10, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull(), "ends when it can't fit at all")
        val c = Chat("m", "s".repeat(100), mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(100))))), emptyList(), 1, null, false, null)
        assertFalse(c.fit(10, true, quarter), "gives up cleanly when nothing can be cut")
        val d = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("x".repeat(40000))))), emptyList(), 1, null, false, null)
        assertTrue(d.fit(2000, true, quarter), "clips one huge message")
    }

    // ---------------- tools as text ----------------

    @Test fun `tool calls written as text are read back`() {
        fun scan(chunks: List<String>): Pair<String, List<Piece.Call>> { val sb = StringBuilder(); val s = TextTools.Scanner { sb.append(it) }; chunks.forEach(s::feed); val calls = s.finish(); return sb.toString() to calls }
        val call = """<tool_call>
    {"name": "Bash", "input": {"command": "echo \"}{\" > x"}}
    </tool_call>"""
        for (n in listOf(1, 3, 7, 1000)) {
            val (text, found) = scan(("I'll look. $call").chunked(n))
            assertEquals("I'll look. ", text, "chunks of $n")
            val bash = found.single()
            assertEquals("Bash", bash.name)
            assertEquals("echo \"}{\" > x", bash.input.getString("command"))
        }
        assertEquals("a < b and <tool is fine" to emptyList<Piece.Call>(), scan("a < b and <tool is fine".chunked(2)), "plain text with < passes through")
        assertEquals("/a", scan(listOf("<tool_call>{\"name\":\"Read\",\"arguments\":{\"file_path\":\"/a\"}}")).second.single().input.getString("file_path"), "unclosed block still read")
        assertEquals(2, scan(listOf(call + "\n" + call)).second.size, "two calls")
        assertEquals("see <tool_call> for syntax" to emptyList<Piece.Call>(), scan(listOf("see <tool_call> for syntax")), "a block that isn't a call comes out as text")
        val history = scan(listOf(TextTools.call(Piece.Call("i", "Edit", JSONObject().put("a", 1))))).second.single()
        assertEquals("Edit", history.name, "history written as it's read back")
        assertEquals(1, history.input.getInt("a"))
        val instructions = TextTools.instructions(Chat("m", "", mutableListOf(), listOf(Tool("Bash", "Runs.", JSONObject("""{"type":"object","properties":{"command":{"type":"string","description":"The\ncommand"},"mode":{"enum":["a","b"]}},"required":["command"]}"""))), 1, null, false, "Bash"))
        for (line in listOf("- command (string, required): The command", "- mode (\"a\" | \"b\")", "must call the Bash tool"))
            assertTrue(line in instructions, "instructions list arguments: $line\n$instructions")
    }

    @Test fun `the models own call markup is read and taken out`() {
        // Gemma's own call syntax, as the phone showed it.
        fun mark(chunks: List<String>): Pair<String, List<Piece.Call>> { val sb = StringBuilder(); val m = CallMarkup { sb.append(it) }; chunks.forEach(m::feed); val calls = m.finish(); return sb.toString() to calls }
        val glob = "<ctrl42>call:Glob{pattern:<ctrl46>**/*<ctrl46>}<ctrl43>"
        for (n in listOf(1, 4, 9, 1000)) {
            val (text, found) = mark(("Let me look." + glob + " Done.").chunked(n))
            assertEquals("Let me look. Done.", text, "markup taken out, chunks of $n")
            val call = found.single()
            assertEquals("Glob", call.name)
            assertEquals("**/*", call.input.getString("pattern"))
        }
        val bash = mark(listOf("<ctrl42>call:Bash{command:<ctrl46>ls -la /<ctrl46>}<ctrl43>"))
        assertEquals("", bash.first, "the phone's Bash call")
        assertEquals("ls -la /", bash.second.single().input.getString("command"))
        assertEquals("ls /tmp", mark(listOf("<ctrl42>call:Bash{command:ls /tmp}<ctrl43>")).second.single().input.getString("command"), "an unquoted argument")
        mark(listOf("<ctrl42>call:Read{file_path:<ctrl46>/a, b.txt<ctrl46>,offset:10,limit:5}<ctrl43>")).second.single().input.let {
            assertEquals("/a, b.txt", it.getString("file_path"), "several arguments")
            assertEquals(10, it.get("offset"), "numbers as numbers")
            assertEquals(5, it.get("limit"))
        }
        mark(listOf("<ctrl42>call:Grep{pattern:<ctrl46>x{1}<ctrl46>,-i:true,opts:{a:1.5,b:[1,2,<ctrl46>z<ctrl46>]}}<ctrl43>")).second.single().input.let {
            assertEquals("x{1}", it.getString("pattern"))
            assertEquals(true, it.get("-i"), "booleans")
            assertEquals(1.5, it.getJSONObject("opts").getDouble("a"), "nested objects")
            val list = it.getJSONObject("opts").getJSONArray("b")
            assertEquals(3, list.length(), "and lists")
            assertEquals("z", list.getString(2))
        }
        mark(listOf("<ctrl42>call:Bash{command:echo a, b,timeout:5}<ctrl43>")).second.single().input.let {
            assertEquals("echo a, b", it.getString("command"), "an unquoted string with a comma of its own")
            assertEquals(5, it.get("timeout"))
        }
        val none = mark(listOf("<ctrl42>call:TodoRead{}<ctrl43>")).second.single()
        assertEquals("TodoRead", none.name, "no arguments")
        assertEquals(0, none.input.length())
        assertEquals(2, mark(listOf(glob + glob)).second.size, "two calls")
        mark(listOf("a <ctrl42>hello<ctrl43> b")).let {
            assertTrue(it.second.isEmpty(), "markup that isn't a call stays as text")
            assertTrue("hello" in it.first && it.first.startsWith("a "), it.first)
        }
        assertEquals("ls", mark(listOf("<ctrl42>call:Bash{command:<ctrl46>ls<ctrl46>}")).second.single().input.getString("command"), "an unclosed call is still read")
        assertEquals("x <ctrl4 y < z <b>" to emptyList<Piece.Call>(), mark("x <ctrl4 y < z <b>".chunked(3)), "ordinary text with < passes through")
        val offered = listOf(Tool("Bash", "", JSONObject()), Tool("Read", "", JSONObject()))
        assertEquals(listOf("Bash", "Read", "other"), listOf(Piece.Call("1", "bash", JSONObject()), Piece.Call("2", "Read", JSONObject()), Piece.Call("3", "other", JSONObject())).named(offered).map { it.name },
            "tool names as offered")
    }

    // ---------------- the reply ----------------

    @Test fun `a reply is written in the form Claude Code takes`() {
        val out = java.io.ByteArrayOutputStream()
        Reply(out, false, "m").apply { start(5); text("Hel"); text("lo"); call(Piece.Call("toolu_1", "Bash", JSONObject().put("command", "ls"))); finish("tool_use", 5) }
        assertTrue(out.toString().startsWith("HTTP/1.1 200 OK"), "non-streaming message")
        val json = JSONObject(out.toString().substringAfter("\r\n\r\n"))
        val content = json.getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("Hello", content.getJSONObject(0).getString("text"))
        assertEquals("ls", content.getJSONObject(1).getJSONObject("input").getString("command"))
        assertEquals("tool_use", json.getString("stop_reason"))
        val sse = java.io.ByteArrayOutputStream()
        val r = Reply(sse, true, "m"); r.start(5); r.ping()
        assertFalse(r.answered, "not answered before text")
        r.text("a"); r.error("overloaded_error", "busy"); r.text("late"); r.finish("end_turn", 5)
        val events = sse.toString().substringAfter("\r\n\r\n").split("\n\n").filter { it.startsWith("event:") }.map { it.substringAfter("event: ").substringBefore("\n") }
        assertEquals(listOf("message_start", "ping", "content_block_start", "content_block_delta", "error"), events, "stream: start, ping, block, delta, error, then nothing")
        assertTrue(r.answered)
        val err = java.io.ByteArrayOutputStream(); Reply(err, false, "m").error("overloaded_error", "busy")
        assertTrue(err.toString().startsWith("HTTP/1.1 529") && "overloaded_error" in err.toString(), "an error before anything is an HTTP status: $err")
    }

    @Test fun `thinking comes before the answer`() {
        // However AICore hands them over.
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
        assertEquals(listOf("start:thinking", "hm ", "ok", "signature_delta", "stop", "start:text", "Nine", "stop"),
            order { f, _ -> f.thought("hm "); f.thought("ok"); f.text("Nine") }, "thinking, then the answer, as they come")
        assertEquals(listOf("start:thinking", "hm ", "ok", "signature_delta", "stop", "start:text", "Ni", "ne", "stop"),
            order { f, wait -> f.thought("hm "); f.text("Ni"); f.thought("ok"); wait(500); f.text("ne") }, "the start of the answer overtaking the end of the thinking is put back in order")
        assertEquals(listOf("start:thinking", "hm", "signature_delta", "stop", "start:text", "Ni", "ne", "stop"),
            order { f, wait -> f.thought("hm"); wait(500); f.text("Ni"); f.thought("late"); f.text("ne") }, "a thought after the answer has begun doesn't cut it in two")
        assertEquals(listOf("start:text", "Ni", "ne", "stop"), order { f, _ -> f.text("Ni"); f.text("ne") }, "no thinking: the answer isn't held")
        assertEquals(listOf("start:thinking", "hm", "signature_delta", "stop", "start:text", "Nine", "stop"),
            order { f, _ -> f.thought("hm"); f.text("Nine") }, "an answer held at the end is still given")
    }

    @Test fun `a schemas lists are read as strings`() {
        assertEquals(listOf("a", "1", "true"), JSONArray("""["a",1,true]""").strings())
        assertEquals(emptyList<String>(), (null as JSONArray?).strings())
        assertEquals(listOf("x"), JSONArray("""[{"k":"x"},"not an object",2]""").objects().map { it.getString("k") })
        assertEquals(emptyList<JSONObject>(), (null as JSONArray?).objects())
    }

    // ---------------- cases from review ----------------

    private fun convo(n: Int, result: (Int) -> String): Chat {
        val turns = mutableListOf(Turn(true, mutableListOf<Piece>(Piece.Text("the task"))))
        for (i in 1..n) {
            turns += Turn(false, mutableListOf(Piece.Text("step $i"), Piece.Call("id$i", "Bash", JSONObject().put("command", "cmd$i"))))
            turns += Turn(true, mutableListOf(Piece.Result("id$i", "Bash", result(i), false)))
        }
        return Chat("m", "sys", turns, emptyList(), 100, null, false, null)
    }
    private val quarter = { c: Chat -> c.chars() / 4 }

    @Test fun `turns go on being dropped past one that says nothing`() {
        // Results that are empty measure nothing: taking one out once looked like no progress, and ended the dropping.
        val chat = convo(40) { if (it <= 3) "" else "r$it ".repeat(300) }
        assertTrue(chat.fit(3000, true, quarter))
        assertTrue(quarter(chat) <= 3000)
        assertTrue(chat.trimmed.turns > 6)
    }

    @Test fun `a result cut more than once says once how much went, and counts all of it`() {
        val whole = (1..2000).joinToString("") { "%09d\n".format(it) }   // 20,000 characters
        val chat = convo(1) { whole }
        assertTrue(chat.fit(900, false, quarter))
        val cut = (chat.turns[2].pieces[0] as Piece.Result).text
        assertTrue(cut.length <= 3000, "cut to the least a result is cut to: ${cut.length}")
        val notes = Regex("""\[… (\d+) characters left out to fit the on-device model …]""").findAll(cut).toList()
        assertEquals(1, notes.size, "one note")
        val note = notes[0]
        assertEquals(whole.length - (cut.length - note.value.length - 2), note.groupValues[1].toInt(), "which counts what went")
        assertTrue(whole.startsWith(cut.substring(0, note.range.first - 1)) && whole.endsWith(cut.substring(note.range.last + 2)), "around the start and the end as they were")
        assertEquals(1, chat.trimmed.cut.size)
    }

    @Test fun `a cut keeps the start and the end and never passes its length`() {
        val text = (1..1000).joinToString("") { "%09d\n".format(it) }
        for (keep in listOf(5000, 3000, 1200, 200, 50)) {
            val cut = clip(text, keep)
            assertTrue(cut.length <= maxOf(keep, 70), "keep $keep gave ${cut.length}")
            val note = Regex("""\n\[… (\d+) characters left out to fit the on-device model …]\n""").find(cut)
            assertNotNull(note, "keep $keep")
            assertEquals(text.length - (cut.length - note!!.value.length), note.groupValues[1].toInt(), "keep $keep")
            assertTrue(text.startsWith(cut.substring(0, note.range.first)) && text.endsWith(cut.substring(note.range.last + 1)))
        }
    }

    @Test fun `a result left without its call by dropped turns becomes text`() {
        // Calls in one turn, their results in the next: with the calls' turn gone, the results can't stand as results.
        val chat = Chat("m", "s", mutableListOf(
            Turn(true, mutableListOf(Piece.Text("task"))),
            Turn(false, mutableListOf(Piece.Call("a", "Bash", JSONObject().put("command", "c".repeat(400))))),
            Turn(true, mutableListOf(Piece.Result("a", "Bash", "out of a", false), Piece.Text("x".repeat(400)))),
            Turn(false, mutableListOf(Piece.Text("y".repeat(400)))),
            Turn(true, mutableListOf(Piece.Text("z".repeat(400))))), emptyList(), 100, null, false, null)
        assertTrue(chat.fit(350, true, quarter))
        assertEquals(1, chat.trimmed.turns, "only the turn with the call went")
        val texts = chat.turns.flatMap { it.pieces }.filterIsInstance<Piece.Text>().map { it.text }
        assertTrue(chat.turns.flatMap { it.pieces }.none { it is Piece.Result }, "no result is left unpaired")
        assertTrue(texts.any { it.startsWith("[The result of an earlier Bash call]\nout of a") }, texts.toString())
        assertTrue(chat.turns.first().user && chat.turns.zipWithNext().all { (x, y) -> x.user != y.user })
    }

    @Test fun `files put back are capped without a file or with no room`() {
        val none = said(Piece.Text("hi"))
        none.capRestored(-1); none.capRestored(0)
        assertFalse(none.trimmed.any)
        val one = said(Piece.Text("<system-reminder>\nResult of calling the Read tool:\n" + "line\n".repeat(2000) + "</system-reminder>"))
        one.capRestored(10)
        assertTrue((one.turns[0].pieces[0] as Piece.Text).text.length in 1100..1200, "cut to the least a file is cut to")
        assertEquals(1, one.trimmed.restored)
    }

    @Test fun `an argument may be named like a schemas own keys`() {
        val chat = Chat("m", "s", mutableListOf(), listOf(Tool("create_issue", "Opens an issue.", JSONObject("""{"type":"object","title":"CreateIssue","default":{},
            "additionalProperties":false,"properties":{"title":{"type":"string","title":"Title","default":"x"},"default":{"type":"boolean"},"examples":{"type":"array","items":{"type":"string"}},
            "description":{"type":"string","description":"what it's about"}},"required":["title"]}"""))), 1, null, false, null)
        chat.condense(null, 600)
        val schema = chat.tools[0].schema
        assertEquals(setOf("title", "default", "examples", "description"), schema.getJSONObject("properties").keys().asSequence().toSet())
        assertFalse(schema.has("title") || schema.has("default") || schema.has("additionalProperties"), "the schema's own are still dropped")
        assertFalse(schema.getJSONObject("properties").getJSONObject("title").has("default"), "and an argument's own")
        assertEquals("what it's about", schema.getJSONObject("properties").getJSONObject("description").getString("description"))
    }

    @Test fun `the system prompt is read as a string too`() {
        fun parse(extra: String) = Chat.parse(JSONObject("""{"model":"m","max_tokens":10,$extra"messages":[{"role":"user","content":"hi"}]}"""))
        assertEquals("Be brief.", parse(""""system":"You are Claude Code, Anthropic's official CLI for Claude.\n\nBe brief.",""").system)
        assertEquals("Be brief.", parse(""""system":"Be brief.",""").system)
        assertEquals("", parse("").system)
    }

    @Test fun `what a request leaves out or leaves blank`() {
        val chat = Chat.parse(JSONObject("""{"model":"m","messages":[
            {"role":"user","content":"one"},
            {"role":"assistant","content":[{"type":"thinking","thinking":"hm","signature":"s"},{"type":"redacted_thinking","data":"x"},{"type":"text","text":"  "}]},
            {"role":"user","content":[{"type":"text","text":""},{"type":"text","text":"two"},{"type":"document","source":{}}]},
            "not a message"]}"""))
        assertEquals(1, chat.turns.size, "a model turn of nothing but thinking is no turn, and the user's two become one")
        assertEquals(listOf("one", "two"), chat.turns[0].pieces.take(2).map { (it as Piece.Text).text })
        assertTrue((chat.turns[0].pieces[2] as Piece.Text).text.startsWith("[A document"))
        assertEquals(4096, chat.maxTokens)
        assertEquals(null, chat.temperature)
        assertFalse(chat.stream)
        assertEquals(null, chat.effort)
        assertTrue(chat.lab.isEmpty())
        assertTrue(Chat.parse(JSONObject("""{"model":"m"}""")).turns.isEmpty(), "no messages at all")
    }

    @Test fun `effort a tests asks and a result with no call are read`() {
        val chat = Chat.parse(JSONObject("""{"model":"m","max_tokens":9,"output_config":{"effort":"high"},"bridge":{"online":"false","caching":"off"},
            "metadata":{"user_id":"plain-id"},"messages":[{"role":"user","content":[{"type":"tool_result","tool_use_id":"gone","content":"left over"}]}]}"""))
        assertEquals("high", chat.effort)
        assertEquals(mapOf("online" to "false", "caching" to "off"), chat.lab)
        assertEquals("plain-id", chat.session, "a session id that isn't JSON is taken as it is")
        val result = chat.turns[0].pieces[0] as Piece.Result
        assertEquals("tool", result.name)
        assertEquals("left over", result.text)
        assertFalse(result.error)
    }

    @Test fun `back online and asides at the edges`() {
        val empty = Chat("m", "s", mutableListOf(), emptyList(), 1, null, false, null)
        assertFalse(empty.backOnline())
        assertEquals(0, empty.asidesFirst())
        val asides = said(Piece.Text("<system-reminder>\nnote"), Piece.Text("# Environment\nhere"))
        assertFalse(asides.backOnline(), "a turn of nothing but Claude Code's notes isn't the user speaking")
        assertEquals(0, asides.asidesFirst())
        val model = Chat("m", "s", mutableListOf(Turn(true, mutableListOf(Piece.Text("q"))), Turn(false, mutableListOf(Piece.Text("a")))), emptyList(), 1, null, false, null)
        assertFalse(model.backOnline(), "nor is it said after the model's own turn")
        val picture = Piece.Image(byteArrayOf(1), "image/png")
        val mixed = said(Piece.Text("look"), picture, Piece.Text("<system-reminder>\nnote"), Piece.Text("at this"))
        assertEquals(1, mixed.asidesFirst())
        assertEquals(listOf("<system-reminder>\nnote", "look", null, "at this"), mixed.turns[0].pieces.map { (it as? Piece.Text)?.text }, "what the turn says keeps its own order")
    }

    private fun scan(vararg chunks: String): Pair<String, List<Piece.Call>> {
        val text = StringBuilder()
        val scanner = TextTools.Scanner { text.append(it) }
        chunks.forEach(scanner::feed)
        return scanner.finish().let { text.toString() to it }
    }

    @Test fun `a call written as text under other names for its parts`() {
        assertEquals("ls", scan("""<tool_call>{"tool":"Bash","parameters":{"command":"ls"}}</tool_call>""").second.single().input.getString("command"))
        assertEquals("ls", scan("""<tool_call>{"name":"Bash","input":"{\"command\":\"ls\"}"}</tool_call>""").second.single().input.getString("command"), "arguments written out as a string")
        assertEquals(0, scan("""<tool_call>{"name":"Bash"}</tool_call>""").second.single().input.length())
        assertEquals("ls", scan("<tool_call>\n```json\n{\"name\":\"Bash\",\"input\":{\"command\":\"ls\"}}\n```\n</tool_call>").second.single().input.getString("command"), "in a code fence")
        scan("""<tool_call>{"name":"","input":{}}</tool_call>""").let { (text, calls) -> assertTrue(calls.isEmpty() && "<tool_call>" in text, "a call with no name is text") }
        scan("""<tool_call>{"name":"Bash","input":{"command":"ls" """).let { (text, calls) -> assertTrue(calls.isEmpty() && text.startsWith("<tool_call>"), "one never finished is text") }
        assertEquals("ends with <tool", scan("ends with <tool").first, "a tail that might have been a tag is let go at the end")
    }

    @Test fun `a call written as text may have a line break inside a string`() {
        // As Android's org.json reads it, which is what the phone has (the tests run on a port of it).
        val call = scan("<tool_call>{\"name\":\"Write\",\"input\":{\"content\":\"one\ntwo\"}}</tool_call>").second.single()
        assertEquals("one\ntwo", call.input.getString("content"))
    }

    private fun mark(vararg chunks: String): Pair<String, List<Piece.Call>> {
        val text = StringBuilder()
        val markup = CallMarkup { text.append(it) }
        chunks.forEach(markup::feed)
        return markup.finish().let { text.toString() to it }
    }

    @Test fun `markup that isn't a call stays where it was written`() {
        assertEquals("a <ctrl42>hello<ctrl43> b" to emptyList<Piece.Call>(), mark("a <ctrl42>hello<ctrl43> b"))
        assertEquals("a <ctrl42>hello<ctrl43> b", mark(*"a <ctrl42>hello<ctrl43> b".chunked(3).toTypedArray()).first)
        assertEquals("x <ctrl42>oops", mark("x <ctrl42>oops").first, "one never closed gains no closing mark")
    }

    @Test fun `a calls arguments in JSONs own quotes`() {
        val input = mark("""<ctrl42>call:Bash{command:"grep foo, bar: baz",timeout:5}<ctrl43>""").second.single().input
        assertEquals("grep foo, bar: baz", input.getString("command"))
        assertEquals(5, input.get("timeout"))
        assertEquals("say \"hi\"\n", mark("""<ctrl42>call:Bash{command:"say \"hi\"\n"}<ctrl43>""").second.single().input.getString("command"))
        assertEquals("echo \"a\" b", mark("""<ctrl42>call:Bash{command:echo "a" b}<ctrl43>""").second.single().input.getString("command"), "quotes inside bare text are its own")
        assertEquals("\"a\" and \"b", mark("""<ctrl42>call:Bash{command:"a" and "b"}<ctrl43>""").second.single().input.getString("command").let { "\"$it" }, "a quoted start that isn't the whole value is read as bare text")
    }

    @Test fun `numbers that aren't and text that should be`() {
        val bare = mark("<ctrl42>call:Bash{command:NaN,a:Infinity,b:1d,c:5f,d:1.5,e:-2,f:1e3}<ctrl43>").second.single().input
        assertEquals(listOf("NaN", "Infinity", "1d", "5f"), listOf("command", "a", "b", "c").map { bare.get(it) })
        assertEquals(1.5, bare.get("d")); assertEquals(-2, bare.get("e")); assertEquals(1000.0, bare.get("f"))
        val edit = Tool("Edit", "", JSONObject("""{"type":"object","properties":{"file_path":{"type":"string"},"old_string":{"type":"string"},"new_string":{"type":"string"},"replace_all":{"type":"boolean"},"limit":{"type":"number"}}}"""))
        val called = mark("<ctrl42>call:edit{file_path:<ctrl46>/a<ctrl46>,old_string:0,new_string:true,replace_all:true,limit:3}<ctrl43>").second.named(listOf(edit)).single()
        assertEquals("Edit", called.name)
        assertEquals("0", called.input.get("old_string")); assertEquals("true", called.input.get("new_string"))
        assertEquals(true, called.input.get("replace_all")); assertEquals(3, called.input.get("limit"))
        val untouched = Piece.Call("1", "Edit", JSONObject().put("file_path", "/a"))
        assertTrue(listOf(untouched).named(listOf(edit)).single() === untouched, "a call that's right already is passed on as it is")
    }

    @Test fun `ids are in Anthropics shape`() {
        assertTrue(Regex("toolu_[A-Za-z0-9]{24}").matches(newId()))
        assertTrue(newId() != newId())
    }

    // ---------------- the reply ----------------

    private class Events(raw: String) {
        val head = raw.substringBefore("\r\n\r\n")
        val list = raw.substringAfter("\r\n\r\n").split("\n\n").filter { it.startsWith("event:") }
            .map { it.substringAfter("event: ").substringBefore("\n") to JSONObject(it.substringAfter("data: ")) }
        val names get() = list.map { it.first }
    }

    @Test fun `a streamed reply event by event`() {
        val out = java.io.ByteArrayOutputStream()
        Reply(out, true, "nano-full-stable").apply { start(42); text("Hel"); text("lo"); call(Piece.Call("toolu_1", "Bash", JSONObject().put("command", "ls"))); finish("tool_use", 42) }
        val events = Events(out.toString())
        assertTrue(events.head.startsWith("HTTP/1.1 200 OK") && "text/event-stream" in events.head)
        assertEquals(listOf("message_start", "content_block_start", "content_block_delta", "content_block_delta", "content_block_stop",
            "content_block_start", "content_block_delta", "content_block_stop", "message_delta", "message_stop"), events.names)
        events.list.forEach { (name, data) -> assertEquals(name, data.getString("type"), "each event says what it is") }
        val start = events.list[0].second.getJSONObject("message")
        assertTrue(start.getString("id").startsWith("msg_") && start.getString("role") == "assistant" && start.getString("model") == "nano-full-stable")
        assertTrue(start.getJSONArray("content").length() == 0 && start.isNull("stop_reason"))
        assertEquals(42, start.getJSONObject("usage").getInt("input_tokens"))
        assertEquals(listOf(0, 0, 0, 0, 1, 1, 1), events.list.subList(1, 8).map { it.second.getInt("index") })
        val tool = events.list[5].second.getJSONObject("content_block")
        assertTrue(tool.getString("type") == "tool_use" && tool.getString("id") == "toolu_1" && tool.getString("name") == "Bash" && tool.getJSONObject("input").length() == 0)
        val delta = events.list[6].second.getJSONObject("delta")
        assertEquals("input_json_delta", delta.getString("type"))
        assertEquals("ls", JSONObject(delta.getString("partial_json")).getString("command"))
        val last = events.list[8].second
        assertEquals("tool_use", last.getJSONObject("delta").getString("stop_reason"))
        assertTrue(last.getJSONObject("usage").getInt("output_tokens") > 0)
    }

    @Test fun `a reply that isn't streamed is one whole message`() {
        val out = java.io.ByteArrayOutputStream()
        Reply(out, false, "m").apply { start(5); ping(); thought("hm"); text("Voilà, 完了"); finish("end_turn", 5); finish("tool_use", 9); text("late") }
        val raw = out.toByteArray()
        val split = String(raw, Charsets.ISO_8859_1).indexOf("\r\n\r\n") + 4
        val head = String(raw, 0, split)
        assertEquals(raw.size - split, Regex("Content-Length: (\\d+)").find(head)!!.groupValues[1].toInt(), "its length is in bytes")
        val json = JSONObject(String(raw, split, raw.size - split))
        val content = json.getJSONArray("content")
        assertEquals(listOf("thinking", "text"), (0 until content.length()).map { content.getJSONObject(it).getString("type") })
        assertTrue(content.getJSONObject(0).getString("signature").isNotEmpty(), "thinking carries something for a signature")
        assertEquals("Voilà, 完了", content.getJSONObject(1).getString("text"))
        assertEquals("end_turn", json.getString("stop_reason"))
    }

    @Test fun `Claude Codes probe is answered with a well-formed nothing`() {
        for (stream in listOf(true, false)) {
            val out = java.io.ByteArrayOutputStream()
            Reply(out, stream, "m").finish("max_tokens", 1)
            if (stream) assertEquals(listOf("message_start", "message_delta", "message_stop"), Events(out.toString()).names)
            else JSONObject(out.toString().substringAfter("\r\n\r\n")).let { assertTrue(it.getJSONArray("content").length() == 0 && it.getString("stop_reason") == "max_tokens") }
        }
    }

    @Test fun `an error is a status before the reply begins and an event after`() {
        for ((type, status) in mapOf("invalid_request_error" to 400, "authentication_error" to 401, "not_found_error" to 404, "rate_limit_error" to 429, "overloaded_error" to 529, "api_error" to 500)) {
            val out = java.io.ByteArrayOutputStream()
            Reply(out, true, "m").error(type, "why")
            assertTrue(out.toString().startsWith("HTTP/1.1 $status "), type)
            val error = JSONObject(out.toString().substringAfter("\r\n\r\n")).getJSONObject("error")
            assertEquals(type to "why", error.getString("type") to error.getString("message"))
        }
        val out = java.io.ByteArrayOutputStream()
        Reply(out, true, "m").apply { start(1); error("api_error", "why"); error("api_error", "again"); text("late"); ping() }
        val events = Events(out.toString())
        assertEquals(listOf("message_start", "error"), events.names)
        assertEquals("why", events.list[1].second.getJSONObject("error").getString("message"))
    }

    @Test fun `blank space is no answer`() {
        val reply = Reply(java.io.ByteArrayOutputStream(), true, "m").apply { start(1) }
        reply.text("\n"); reply.text("  ")
        assertFalse(reply.answered)
        assertEquals(3, reply.written)
        reply.text("x")
        assertTrue(reply.answered)
        assertTrue(Reply(java.io.ByteArrayOutputStream(), true, "m").apply { start(1); call(Piece.Call("1", "Bash", JSONObject())) }.answered, "a call is an answer")
    }

    @Test fun `pings only between the start and the end`() {
        val out = java.io.ByteArrayOutputStream()
        val reply = Reply(out, true, "m")
        reply.ping()
        assertEquals(0, out.size(), "none before the reply has begun: there's no stream yet to send one on")
        reply.start(1); reply.ping(); reply.finish("end_turn", 1); reply.ping()
        assertEquals(listOf("message_start", "ping", "message_delta", "message_stop"), Events(out.toString()).names)
    }

    @Test fun `a client that has gone is noticed once and written to no more`() {
        var writes = 0
        val failing = object : java.io.OutputStream() {
            override fun write(b: Int) = throw java.io.IOException("closed")
            override fun write(b: ByteArray, off: Int, len: Int) { if (++writes > 2) throw java.io.IOException("closed") }
        }
        var told = 0
        val reply = Reply(failing, true, "m").apply { onGone = { told++ } }
        reply.start(1)
        assertFalse(reply.gone)
        reply.text("a"); reply.text("b"); reply.finish("end_turn", 1)
        assertTrue(reply.gone)
        assertEquals(1, told)
        assertEquals(3, writes, "nothing is written after the write that failed")
        assertEquals(2, reply.written, "what the model wrote is still counted")
        val hungUp = Reply(java.io.ByteArrayOutputStream(), true, "m").apply { onGone = { told++ } }
        hungUp.abandon(); hungUp.abandon()
        assertTrue(hungUp.gone)
        assertEquals(2, told, "told once however often it's said")
    }

    @Test fun `text from several threads at once comes out as whole events`() {
        val out = java.io.ByteArrayOutputStream()
        val reply = Reply(out, true, "m").apply { start(1) }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        (1..50).map { n -> pool.submit { reply.text("word$n ") } }.forEach { it.get() }
        pool.shutdown()
        reply.finish("end_turn", 1)
        val events = Events(out.toString())
        assertEquals(50, events.names.count { it == "content_block_delta" })
        assertEquals((1..50).map { "word$it " }.toSet(), events.list.filter { it.first == "content_block_delta" }.map { it.second.getJSONObject("delta").getString("text") }.toSet())
    }

    @Test fun `an answer held for thinking is let go at the end`() {
        val out = java.io.ByteArrayOutputStream()
        val reply = Reply(out, true, "m").apply { start(1) }
        var now = 1000L
        val order = ThoughtsFirst(reply, 400) { now }
        order.thought("hm"); now += 100; order.text("Ni"); now -= 5000; order.text("ne")
        assertFalse(reply.answered, "held while thinking was still arriving a moment ago, whatever the clock does")
        order.finish()
        assertTrue(reply.answered)
        order.thought("late")
        reply.finish("end_turn", 1)
        assertEquals(listOf("hm", "Nine"), Events(out.toString()).list.filter { it.first == "content_block_delta" }
            .map { it.second.getJSONObject("delta") }.filter { it.getString("type") != "signature_delta" }.map { it.optString("thinking", it.optString("text")) })
    }
}
