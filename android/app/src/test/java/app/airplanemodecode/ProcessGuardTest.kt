package app.airplanemodecode

import app.airplanemodecode.ProcessGuard.Proc
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What the app ends of its own processes, as Android's 32-process limit nears, and after it's killed a proot: from
 * the incident that made it (26 December 2026), when four helpers' searches took the count to 50 and Android killed
 * Remote Control's server, two sessions and their proots, and what ran under them spun a CPU core for half an hour.
 */
class ProcessGuardTest {
    private val app = 24351
    private val hz = 100L
    private val now = 100_000L * hz   // ticks since boot
    private fun ago(s: Long) = now - s * hz

    /** proot (child of the app, untraced) and its first process (Claude, a shell), traced by it. */
    private fun session(proot: Int, name: String, started: Long = ago(3600)) =
        listOf(Proc(proot, app, 0, started, "proot"), Proc(proot + 1, proot, proot, started, name))

    private fun command(pid: Int, parent: Int, proot: Int, secondsAgo: Long, name: String) = Proc(pid, parent, proot, ago(secondsAgo), name)

    // ---- reading /proc ----

    private val status = "Name:\tloader\nUmask:\t0077\nState:\tS (sleeping)\nTgid:\t22945\nNgid:\t0\nPid:\t22945\nPPid:\t22939\n" +
        "TracerPid:\t22939\nUid:\t10407\t10407\t10407\t10407\nGid:\t10407\t10407\t10407\t10407\n"
    private val stat = "22945 (2.1.358 (x)) S 22939 22945 22939 0 -1 4194560 1 0 0 0 1500 30 0 0 20 0 12 0 9876543 1000 100 18446744073709551615"

    @Test fun `a process as proc has it, its name from argv, comm with spaces and parentheses notwithstanding`() {
        val (uid, proc) = ProcessGuard.parse(22945, status, stat, "claude\u0000remote-control\u0000--settings\u0000x\u0000")!!
        assertEquals(10407, uid)
        assertEquals(Proc(22945, 22939, 22939, 9876543, "claude"), proc)
        assertEquals("2.1.358", ProcessGuard.parse(1, status, stat, "/root/.local/share/claude/versions/2.1.358\u0000--print\u0000")!!.second.name)
    }

    @Test fun `one that ended as it was read is left out`() {
        assertNull(ProcessGuard.parse(1, "", stat, ""))
        assertNull(ProcessGuard.parse(1, status, "1 (x) S", ""))
    }

    // ---- orphans ----

    @Test fun `what ran under a killed proot is ended, all of it`() {
        // The Claude tab's proot was killed; its commands live on, handed to init, untraced.
        val left = listOf(Proc(16199, 1, 0, ago(1800), "bash"), Proc(16201, 16199, 0, ago(1800), "curl"), Proc(16204, 16199, 0, ago(1800), "sort"))
        val alive = session(22939, "claude") + command(23000, 22940, 22939, 5, "git")
        assertEquals(listOf(16199, 16201, 16204), ProcessGuard.orphans(alive + left, app))
    }

    @Test fun `nothing with a live proot, the app's own, or another Android process is touched`() {
        val procs = session(22939, "claude") + session(17292, "bash") +
            Proc(30000, app, 0, ago(5), "sh") + Proc(30001, 30000, 0, ago(5), "tar") +   // the app's own work, outside the sandbox
            Proc(30100, 905, 0, ago(60), "app.airplanemodecode:other") +                // one zygote (905) started
            Proc(30200, 1, 22939, ago(60), "sshd")                                        // a daemon inside a live sandbox: traced
        assertEquals(emptyList<Int>(), ProcessGuard.orphans(procs, app))
    }

    // ---- the limit ----

    /**
     * Remote Control (and a session it started), the Claude tab, and the Shell with vim, opened a minute ago: the 9
     * always there, none of them ever ended.
     */
    private val base = session(22939, "claude") + command(22941, 22940, 22939, 3000, "2.1.358") + session(17292, "claude") + session(18000, "bash") +
        command(18002, 18001, 18000, 60, "vim")

    /** A command Claude's Bash tool ran, under the shell it runs each command in: [n] stages of a pipeline, under [claude]. */
    private fun bashTool(shell: Int, claude: Int, proot: Int, secondsAgo: Long, vararg stages: String) =
        listOf(command(shell, claude, proot, secondsAgo, "bash")) + stages.mapIndexed { i, n -> command(shell + 1 + i, shell, proot, secondsAgo, n) }

    private fun filler(n: Int) = (1..n).flatMap { bashTool(40000 + it * 10, 17293, 17292, it.toLong(), "curl") }.take(n)

    @Test fun `below the line, nothing is ended`() {
        val busy = base + filler(ProcessGuard.BUSY - base.size)
        assertEquals(ProcessGuard.BUSY, busy.size)
        assertEquals(emptyList<Int>(), ProcessGuard.excess(busy, app, now, hz))
    }

    @Test fun `past it, the newest of Claude's commands go, down to the calm line, before Android takes the oldest`() {
        // Four helpers each run curl | python3 | sed | grep | sort under the Bash tool's shell, as on the day.
        val pipelines = (0 until 4).flatMap { h -> bashTool(50000 + h * 10, 17293, 17292, 30L - h, "curl", "python3", "sed", "grep", "sort") }
        val procs = base + pipelines
        val ended = ProcessGuard.excess(procs, app, now, hz)
        assertEquals(procs.size - ProcessGuard.CALM, ended.size)
        assertTrue(ended.none { it in base.map(Proc::pid) }, "never proot, Claude, a session, or the Shell's vim")
        assertTrue(ended.none { it % 10 == 0 }, "never the shell waiting on its pipeline: its stages, which it then sees fail")
        val endedStart = procs.filter { it.pid in ended }.minOf { it.start }
        val keptStart = procs.filter { it.pid !in ended && it.pid % 10 != 0 && it.pid >= 50000 }.maxOfOrNull { it.start } ?: 0
        assertTrue(endedStart >= keptStart, "newest first")
    }

    @Test fun `commands from a session Claude started for Remote Control count as Claude's`() {
        val procs = base + filler(ProcessGuard.BUSY - base.size) + bashTool(60000, 22941, 22939, 0, "rg")
        val ended = ProcessGuard.excess(procs, app, now, hz)
        assertEquals(procs.size - ProcessGuard.CALM, ended.size)
        assertEquals(60001, ended.first(), "the newest, under the session's own shell, first")
    }

    @Test fun `what isn't a command Claude's Bash tool ran is never ended, however new`() {
        val notClaudes = listOf(
            command(61000, 17293, 17292, 1, "node"),                                        // a tool server (MCP) Claude started itself
            command(61010, 17293, 17292, 1, "npx"), command(61011, 61010, 17292, 1, "node"),   // one started through npx
            command(61020, 18001, 18000, 1, "python3"),                                     // the Shell tab's
            command(61030, 1, 18000, 1, "node"),                                            // a dev server handed to init
            command(61040, 22941, 22939, 1, "rg"),                                          // run by a session itself, not its shell
        )
        val procs = base + notClaudes + (1..30).map { command(63000 + it, 18001, 18000, 3600L + it, "make") }
        assertEquals(emptyList<Int>(), ProcessGuard.excess(procs, app, now, hz))
    }

    @Test fun `what's run a long while is kept, as is apk mid-install`() {
        val apk = bashTool(62000, 17293, 17292, 1, "apk", "apk", "apk")
        val old = (1..30).map { bashTool(64000 + it * 10, 17293, 17292, ProcessGuard.KEEP_MS / 1000 + it, "gradle") }.flatten()
        assertEquals(emptyList<Int>(), ProcessGuard.excess(base + apk + old, app, now, hz))
    }

    @Test fun `an ended process waiting to be collected isn't counted, as Android doesn't, nor ended`() {
        val zombies = (1..10).map { Proc(70000 + it, 17293, 17292, ago(1), "curl", zombie = true) }
        val busy = base + filler(ProcessGuard.BUSY - base.size)
        assertEquals(emptyList<Int>(), ProcessGuard.excess(busy + zombies, app, now, hz))
        assertEquals(emptyList<Int>(), ProcessGuard.orphans(zombies.map { it.copy(ppid = 1, tracer = 0) }, app))
        val (_, proc) = ProcessGuard.parse(5, status, stat.replace(") S ", ") Z "), "")!!
        assertTrue(proc.zombie)
    }

    // ---- Android's own switch ----

    @Test fun `the limit is read as Android reads it - the global setting first, then the Developer options property`() {
        assertTrue(ProcessGuard.Limit.enabled(null, null), "neither set: on, Android's default")
        assertTrue(ProcessGuard.Limit.enabled("", ""), "empty is unset")
        assertFalse(ProcessGuard.Limit.enabled("false", null), "off through Shizuku or adb")
        assertFalse(ProcessGuard.Limit.enabled(null, "false"), "off in Developer options")
        assertFalse(ProcessGuard.Limit.enabled("false", "true"), "the global setting wins")
        assertTrue(ProcessGuard.Limit.enabled("true", "false"), "the global setting wins, either way")
        assertFalse(ProcessGuard.Limit.enabled("0", null), "as parseBoolean: only true is on")
        assertTrue(ProcessGuard.Limit.enabled("TRUE", null))
    }

    @Test fun `the commands set and clear the global setting`() {
        assertEquals("settings put global settings_enable_monitor_phantom_procs false", ProcessGuard.Limit.command(off = true))
        assertEquals("settings delete global settings_enable_monitor_phantom_procs", ProcessGuard.Limit.command(off = false))
    }

    // ---- the clock ----

    @Test fun `now is read from Android's clock, as proc counts a start - ticks since boot`() {
        assertEquals(100_000L * hz, ProcessGuard.ticks(100_000_000L, hz), "100,000 s since boot at 100 ticks a second")
        assertEquals(0L, ProcessGuard.ticks(9, hz), "under a tick: none")
    }

    @Test fun `the guard never reads what Android keeps from apps`() {
        // /proc/uptime gives EACCES to an app on Android 17: every look failed there, after the orphans and before the limit.
        val source = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "app/src/main/java/app/airplanemodecode/ProcessGuard.kt") }.first { it.isFile }.readText()
        assertTrue("\"/proc/uptime\"" !in source)
    }
}
