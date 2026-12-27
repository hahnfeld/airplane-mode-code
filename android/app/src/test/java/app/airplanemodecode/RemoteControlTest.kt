package app.airplanemodecode

import app.airplanemodecode.RemoteControl.Failure
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * ⋮ → Settings → Remote Control: what the app makes of `claude remote-control` stopping, from Claude Code's own words
 * (2.1.332, as it prints them), and what sessions started from the Claude app are given (assets).
 */
class RemoteControlTest {
    private val loggedOut = "Error: You must be logged in to use Remote Control.\n\nRemote Control is only available with claude.ai " +
        "subscriptions. Run `claude auth login` to sign in with your claude.ai account."
    private val noPlan = "Remote Control isn't enabled for this account. If you recently changed plans, run `claude auth logout` " +
        "then `claude auth login` to refresh your entitlements, or `claude doctor` for details."
    private val apiKey = "Remote Control requires a claude.ai subscription. Run `claude auth login` to sign in with your claude.ai account."
    private val longLivedToken = "Remote Control requires a full-scope login token. Long-lived tokens (from `claude setup-token` or " +
        "CLAUDE_CODE_OAUTH_TOKEN) are limited to inference-only for security reasons."
    private val policy = "Remote Control is disabled by your organization's policy. Contact your organization admin for access."
    private val asked = "Remote Control lets you continue this session from claude.ai/code or the Claude app.\n" +
        "The session keeps running on this machine. Use your other devices as a remote\ncontrol. Press Ctrl+C to stop.\n\n" +
        "Enable Remote Control? (y/n) n\n"

    @Test fun `not logged in, or not with a plan that has it, is the account`() {
        for (said in listOf(loggedOut, noPlan, apiKey, longLivedToken)) {
            assertEquals(Failure.Account, RemoteControl.classify(said, 1, online = true), said)
            assertEquals(Failure.Account, RemoteControl.classify(said, 1, online = false), "offline or not, it's still the account: $said")
        }
    }

    @Test fun `asked once, and Claude Code's own config says whether it was answered yes`() {
        assertTrue(RemoteControl.consented("""{"numStartups":12,"remoteDialogSeen":true,"projects":{}}"""))
        assertFalse(RemoteControl.consented("""{"numStartups":12,"projects":{}}"""))
        assertFalse(RemoteControl.consented("""{"remoteDialogSeen":false}"""))
        assertFalse(RemoteControl.consented(null), "no config yet")
        assertFalse(RemoteControl.consented("{\"remoteDialogSeen\":tr"), "cut short mid-write")
    }

    @Test fun `only what it said as it stopped counts`() {
        // An eligibility warning early in a run that later lost the network: not the account.
        val long = "Unable to determine your organization for Remote Control eligibility. Retrying.\n" + "Connected.\n".repeat(40) + "Connection lost.\n"
        assertEquals(Failure.Offline, RemoteControl.classify(long, 1, online = false))
        assertEquals(Failure.Account, RemoteControl.classify("Connected.\n".repeat(40) + loggedOut, 1, online = true))
    }

    @Test fun `the organization's policy`() =
        assertEquals(Failure.Policy, RemoteControl.classify("Error: $policy", 1, online = true))

    @Test fun `no to the question turns it off, but only straight after it`() {
        assertEquals(Failure.Declined, RemoteControl.classify(asked, 0, online = true))
        // Asked and answered yes long ago, then ended cleanly for another reason: not a no.
        val later = asked.replace("(y/n) n", "(y/n) y") + "Connected.\n" + "Session ended.\n".repeat(5)
        assertEquals(Failure.Other, RemoteControl.classify(later, 0, online = true))
        // Killed while asking (a signal, not an answer): not a no either.
        assertEquals(Failure.Other, RemoteControl.classify(asked, -9, online = true))
    }

    @Test fun `offline is the phone's state, not what was said`() {
        assertEquals(Failure.Offline, RemoteControl.classify("fetch failed", 1, online = false))
        assertEquals(Failure.Other, RemoteControl.classify("fetch failed", 1, online = true))
        assertEquals(Failure.Other, RemoteControl.classify("", -9, online = true))
    }

    @Test fun `only what can change by itself is tried again on a timer`() {
        for (f in listOf(Failure.Account, Failure.Policy, Failure.Declined)) {
            assertNull(RemoteControl.retryDelay(f, 0), "$f")
            assertFalse(f.retries, "$f")
        }
        assertTrue(Failure.Offline.retries && Failure.Other.retries)
        assertNotNull(RemoteControl.retryDelay(Failure.Offline, 0))
    }

    @Test fun `the waits double from a minute, and stop growing at half an hour`() {
        val waits = (0..10).map { RemoteControl.retryDelay(Failure.Other, it)!! }
        assertEquals(RemoteControl.RETRY_MS, waits[0])
        assertEquals(2 * RemoteControl.RETRY_MS, waits[1])
        assertTrue(waits.zipWithNext().all { (a, b) -> b >= a }, "$waits")
        assertEquals(RemoteControl.MAX_RETRY_MS, waits.last())
        assertTrue(RemoteControl.retryDelay(Failure.Other, Int.MAX_VALUE)!! <= RemoteControl.MAX_RETRY_MS)
    }

    @Test fun `waiting on a question, but not one already answered`() {
        assertTrue(RemoteControl.asking(asked.removeSuffix(" n\n") + " "))
        assertTrue(RemoteControl.asking("Trust /workspace? [y/N] \n\n"))
        assertFalse(RemoteControl.asking(asked + "Connecting…\nReady: https://claude.ai/code/x\nPress w to switch\nCtrl+C to stop\n"))
        assertFalse(RemoteControl.asking(""))
    }

    @Test fun `what Settings says fits under a row`() {
        for (f in Failure.entries) {
            val summary = f.summary ?: continue
            assertTrue(summary.length <= 60, "$f: $summary")
        }
        assertNull(Failure.Declined.summary, "a no turns it off: the switch says so")
    }

    private val assets = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main/assets") }.first { it.isDirectory }

    @Test fun `sessions from the Claude app get the brief, and not the phone's notifications`() {
        val hooks = JSONObject(File(assets, "app-remote-settings.json").readText()).getJSONObject("hooks")
        assertEquals(setOf("SessionStart"), hooks.keys().asSequence().toSet())
        val command = hooks.getJSONArray("SessionStart").getJSONObject(0).getJSONArray("hooks").getJSONObject(0)
        assertEquals("cat /usr/local/libexec/app-brief.md", command.getString("command"))
    }

    @Test fun `the brief fits in what a SessionStart hook may say`() {
        // Claude Code keeps 10,000 characters of a hook's output. With every add-on on, the brief is the base text, the
        // line on the add-ons (Sandbox.writeBrief, a few hundred characters) and each add-on's own.
        val parts = listOf(File(assets, "brief.md")) + File(assets, "modules").listFiles()!!.map { File(it, "brief.md") }.filter { it.isFile }
        val size = parts.sumOf { it.readText().length } + 1_000
        assertTrue(size < 10_000, "brief would be about $size characters")
    }

    // ---- killed, and started again ----

    @Test fun `failing at once, twice in a row, online, registers afresh`() {
        var quick = RemoteControl.quickFails(Failure.Other, 15_000, 0)
        assertEquals(1, quick)
        assertFalse(RemoteControl.registerAfresh(quick), "once could be anything")
        quick = RemoteControl.quickFails(Failure.Other, 15_000, quick)
        assertTrue(RemoteControl.registerAfresh(quick), "twice: the old registration isn't answered")
    }

    @Test fun `a run that got going, or a reason the app knows, starts the count over`() {
        assertEquals(0, RemoteControl.quickFails(Failure.Other, RemoteControl.QUICK_MS + 1, 3), "it ran: it was registered")
        assertEquals(0, RemoteControl.quickFails(Failure.Offline, 15_000, 1), "offline: no wonder it failed")
        assertEquals(0, RemoteControl.quickFails(Failure.Account, 2_000, 1), "the account: a new registration won't help")
    }

    @Test fun `the registration Claude Code reuses is the one for the sandbox's folder`() =
        assertEquals("/root/.claude/projects/-workspace/bridge-pointer.json", RemoteControl.POINTER)

    @Test fun `the notification says on only once it has registered, and stopped when it has`() {
        fun notice(up: Boolean = false, starting: Boolean = false, asking: Boolean = false, failure: Failure? = null, retryAt: String? = null) =
            RemoteControl.notice(true, up, starting, asking, failure, "Pixel-10-Pro", retryAt)
        assertEquals("Remote Control is on" to "Shows as Pixel-10-Pro in the Claude app", notice(up = true))
        assertEquals("Remote Control is starting", notice(starting = true, failure = Failure.Other).first, "running, not yet registered")
        assertEquals("Remote Control stopped" to "Trying again at 4:42 PM", notice(failure = Failure.Other, retryAt = "4:42 PM"))
        assertEquals("Remote Control stopped" to "Tap to try again", notice(failure = Failure.Other))
        assertEquals("Remote Control stopped" to Failure.Offline.summary, notice(failure = Failure.Offline))
        assertEquals("Remote Control stopped" to Failure.Account.summary, notice(failure = Failure.Account))
        assertEquals("Remote Control needs your answer", notice(up = true, asking = true).first)
        assertEquals("Claude Code is running" to null, RemoteControl.notice(false, false, false, false, Failure.Other, "", null), "off: just the sessions")
    }

    @Test fun `on means past the longest a failing registration takes`() = assertTrue(RemoteControl.UP_MS > 15_000)

    @Test fun `the brief says why Android's limit exists, and nothing on how to work around it`() {
        val line = Sandbox.LIMIT_BRIEF.lowercase()
        assertTrue("32" in line && "battery" in line && "killed (exit 137)" in line, line)
        for (advice in listOf("retry", "fewer", "parallel", "agents", "settings", "should", "only if")) assertFalse(advice in line, "$advice: $line")
        assertFalse("Android ends processes" in File(assets, "brief.md").readText(), "not in every brief: only while the limit is on")
    }
}
