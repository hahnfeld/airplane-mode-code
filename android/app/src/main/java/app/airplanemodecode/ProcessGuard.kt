package app.airplanemodecode

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import app.airplanemodecode.module.phone.ShizukuBridge
import java.io.File

/**
 * Android's limit on "phantom" processes (Android 12 and later): every process an app starts itself, proot and all
 * of the sandbox, counts, 32 at most across all apps together. Past that, Android kills the oldest. Those are the
 * ones that matter: Remote Control's server, Claude's sessions, their proots. Then whatever ran under a killed proot
 * lives on without it, every system call failing, and one in a retry loop spins a CPU core till the battery's gone.
 *
 * So, while sessions run ([SessionService]), every [TICK_MS]:
 *  - Orphans are killed: what's left of a sandbox whose proot was killed. Everything in the sandbox runs under
 *    ptrace by a live proot (TracerPid); an orphan has no tracer, and its parents lead to init (pid 1), not the app.
 *  - Past [BUSY] of the app's own, the newest short-lived commands are ended, down to [CALM], before Android ends
 *    the oldest (PhantomProcessList sorts by the app's importance, then age, and kills from the old end). Orphans
 *    count toward Android's limit too: it counts what's in the app's cgroup, whoever their parent is now. Never
 *    proot, Claude, a session, or anything that's run [KEEP_MS]: a command Claude ran fails, and it can run it
 *    again, where Android's choice ends the session. Other apps' count is hidden from this app, so this can't
 *    promise the total stays under 32; Settings → Keep Android from stopping Claude removes the limit ([Limit]).
 *
 * Nothing is ended while the limit is off. Plain logic apart from Android's, tested on the build machine (ProcessGuardTest).
 */
internal object ProcessGuard {
    /**
     * One of the app's processes: its parent, its tracer, when it started (clock ticks since boot), its argv[0]'s name,
     * and whether it's a zombie, ended and waiting for its parent to collect it: Android doesn't count those.
     */
    data class Proc(val pid: Int, val ppid: Int, val tracer: Int, val start: Long, val name: String, val zombie: Boolean = false)

    /**
     * The real uid and [Proc] from /proc/[pid]'s status, stat and cmdline; null if they lack it (it ended as they were
     * read). The name in stat is the binary's, which under proot is its loader's, hence argv[0].
     */
    fun parse(pid: Int, status: String, stat: String, cmdline: String): Pair<Int, Proc>? {
        fun field(name: String) = status.lineSequence().firstOrNull { it.startsWith("$name:") }
            ?.substringAfter(':')?.trim()?.split(SPACES)?.firstOrNull()?.toIntOrNull()
        val uid = field("Uid") ?: return null
        val start = startOf(stat) ?: return null
        val name = cmdline.substringBefore('\u0000').substringAfterLast('/')
        return uid to Proc(pid, field("PPid") ?: return null, field("TracerPid") ?: return null, start, name, zombie = fields(stat)[0] == "Z")
    }

    /** stat's fields after "pid (comm)", comm free to hold spaces and parentheses: the state first. */
    private fun fields(stat: String) = stat.substringAfterLast(')').trim().split(' ')

    /** When the process started, from its stat: starttime, the 22nd field. */
    private fun startOf(stat: String) = fields(stat).getOrNull(19)?.toLongOrNull()

    /** Of [procs] (all the app's), those left behind: untraced, their parents among [procs] leading to init, not to the app ([app]). */
    fun orphans(procs: List<Proc>, app: Int): List<Int> {
        val byPid = procs.associateBy { it.pid }
        /** Where its line of parents leaves the app's processes: the app, init, or another's (zygote, for one Android started). */
        fun root(p: Proc): Int {
            var at = p
            repeat(procs.size) { at = byPid[at.ppid]?.takeIf { at.ppid != app } ?: return at.ppid }
            return -1   // a loop, which /proc can't really show: leave it be
        }
        return procs.filter { it.pid != app && !it.zombie && it.tracer == 0 && root(it) == INIT }.map { it.pid }
    }

    /**
     * Which of [procs] to end, newest first, so no more than [CALM] of the app's are left once more than [BUSY] run;
     * none below that. [now] is the clock's ticks since boot, [hz] its ticks a second.
     *
     * Only what Claude's Bash tool ran: under a shell that Claude (or a session it started for Remote Control) runs
     * each command in, never that shell itself, and with no processes of its own (a pipeline's stages, not what waits
     * on them). So never Claude, proot, the Shell tab's programs, Claude's tool servers (MCP: Claude starts those
     * itself, not through a shell), nor a daemon handed to init. Nor apk, which a kill mid-install would break, nor
     * anything that has run [KEEP_MS].
     */
    fun excess(procs: List<Proc>, app: Int, now: Long, hz: Long): List<Int> {
        val count = procs.count { it.pid != app && !it.zombie }
        if (count <= BUSY) return emptyList()
        val byPid = procs.associateBy { it.pid }
        val parents = procs.map { it.ppid }.toSet()
        val keepFrom = now - KEEP_MS * hz / 1000
        /** Whether [p] is a command Claude ran: its line of parents reaches Claude through a shell Claude started, below it. */
        fun claudes(p: Proc): Boolean {
            var at = p
            repeat(procs.size) {
                val parent = byPid[at.ppid] ?: return false
                if (claude(parent.name)) return at !== p && at.name in SHELLS
                at = parent
            }
            return false
        }
        return procs.asSequence()
            .filter { it.pid != app && !it.zombie && it.tracer != 0 && it.ppid != INIT && it.pid !in parents && it.name !in KEPT && it.start > keepFrom }
            .filter(::claudes)
            .sortedByDescending { it.start }
            .take(count - CALM)
            .map { it.pid }.toList()
    }

    /** Claude: by its binary's name, or a session it started for Remote Control (named for its version, 2.1.358). */
    private fun claude(name: String) = name == "claude" || SESSION.matches(name)

    /** One look: orphans killed, and commands past the limit ended while it's on. Off the main thread: it reads /proc. */
    fun tick(ctx: Context) {
        val me = Process.myUid()
        val procs = File("/proc").listFiles().orEmpty().mapNotNull { dir ->
            val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
            runCatching {
                parse(pid, File(dir, "status").readText(), File(dir, "stat").readText(), File(dir, "cmdline").readText())
            }.getOrNull()?.takeIf { it.first == me }?.second
        }
        val app = Process.myPid()
        val starts = procs.associate { it.pid to it.start }
        val orphans = orphans(procs, app)
        for (pid in orphans) end(pid, starts.getValue(pid), "left running after its sandbox was killed")
        Limit.look(ctx)
        if (!Limit.counting(ctx)) return
        val hz = 100L   // USER_HZ: 100 on every Android kernel
        val now = ticks(android.os.SystemClock.elapsedRealtime(), hz)
        val excess = excess(procs.filter { it.pid !in orphans }, app, now, hz)
        for (pid in excess) end(pid, starts.getValue(pid), "a command over Android's process limit")
        if (excess.isNotEmpty()) ended = true
    }

    /** It has ended a command since the app started: Settings says so, by the switch that would have spared it. */
    @Volatile var ended = false
        private set

    /**
     * The clock's ticks since boot, as /proc/<pid>/stat counts a process's start, from Android's [elapsedMs] since boot:
     * both count time asleep too. Not from /proc/uptime, which Android keeps from apps (EACCES).
     */
    fun ticks(elapsedMs: Long, hz: Long) = elapsedMs * hz / 1000

    /** Kills [pid], if it's still the process that started at [start]: not another that has since been given its number. */
    private fun end(pid: Int, start: Long, why: String) {
        if (runCatching { startOf(File("/proc/$pid/stat").readText()) }.getOrNull() != start) return
        Log.w(TAG, "ending $pid: $why")
        Process.sendSignal(pid, Process.SIGNAL_KILL)
    }

    /**
     * Android's phantom-process limit itself: on unless turned off, as Android's FeatureFlagUtils reads it. First the
     * global setting, which `settings put` writes through Shizuku (Android 12L and later) and which stays whatever
     * else changes; else the system property "Disable child process restrictions" in Developer options writes
     * (Android 14 and later), which turning Developer options off clears. On Android 11 there's no limit; on 12 it's
     * only changed through device_config, which an app can't read, so it's taken as on.
     */
    object Limit {
        private const val FLAG = "settings_enable_monitor_phantom_procs"

        /** Whether the phone has the limit to turn off: Android 12L and later. */
        val applies get() = Build.VERSION.SDK_INT >= 32

        fun on(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT < 31) return false
            if (Build.VERSION.SDK_INT == 31) return true
            return enabled(setting(ctx), property("persist.sys.fflag.override.$FLAG"))
        }

        /**
         * Whether Android counts the app's processes against a limit the guard should keep under: on, and not raised
         * past reach through device_config (the older way, and Android 12's only one), as far as Shizuku can tell.
         */
        fun counting(ctx: Context) = on(ctx) && !raised

        @Volatile private var raised = false
        @Volatile private var looked = 0L

        /** Reads device_config's limit through Shizuku, if it's allowed, every ten minutes at most. Off the main thread. */
        fun look(ctx: Context) {
            val now = android.os.SystemClock.elapsedRealtime()
            if ((looked != 0L && now - looked < LOOK_MS) || !ShizukuBridge.hasPermission()) return
            looked = now
            val max = runCatching { ShizukuBridge.shell(ctx, "device_config get activity_manager max_phantom_processes").trim().toInt() }.getOrNull()
            raised = max != null && max > RAISED
        }

        /**
         * Whether the global setting decides it: set, through Shizuku or adb, it stays whatever Developer options do,
         * and only the shell changes it again. Unset, Developer options' switch decides, while they stay on.
         */
        fun setByShell(ctx: Context) = !setting(ctx).isNullOrEmpty()

        private fun setting(ctx: Context): String? = Settings.Global.getString(ctx.contentResolver, FLAG)

        /**
         * As FeatureFlagUtils.isEnabled: the global [setting] if set, else the [override] property if set, read as
         * Boolean.parseBoolean reads it (only "true", in any case, is on); neither set, on, Android's default.
         */
        fun enabled(setting: String?, override: String?): Boolean {
            val value = setting?.takeIf { it.isNotEmpty() } ?: override?.takeIf { it.isNotEmpty() } ?: return true
            return value.toBoolean()
        }

        /** A system property, through the hidden SystemProperties; empty if it can't be read (then the setting alone decides). */
        @android.annotation.SuppressLint("PrivateApi")   // Developer options' switch is only a system property: no public way to read it
        private fun property(key: String): String = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
        }.getOrDefault("")

        /** The shell command that turns it [off], or back on (the setting removed: Android's own default). */
        fun command(off: Boolean) = if (off) "settings put global $FLAG false" else "settings delete global $FLAG"

        /** Where the user changes it themselves: Developer options, at the switch (Android 14 and later), if they're on. */
        fun developerOptions(ctx: Context): Intent? {
            if (Build.VERSION.SDK_INT < 34) return null
            if (Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 0) return null
            return Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "disable_phantom_process_monitor")   // Settings scrolls to it, and highlights it
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        private const val LOOK_MS = 10 * 60_000L
        /** device_config's limit raised this far is, in practice, none. */
        private const val RAISED = 1000

        /** About phone, where Build number turns Developer options on. */
        fun aboutPhone() = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** How often [tick] looks: often enough to be first, as Android looks every few seconds. */
    const val TICK_MS = 2_000L
    /**
     * Past this many of the app's processes, commands are ended... Android kills past 32 of all apps' together, and
     * other apps seldom have any: two to spare for theirs, and no command is ended where Android would end nothing.
     */
    const val BUSY = 30
    /** ...down to this many: a little room, for the next command, before it's at the line again. */
    const val CALM = 28
    // proot runs as the APK's libproot.so; nested (sudo, apk) through the staged linker64, childless for a moment as it starts.
    private val KEPT = setOf(Sandbox.PROOT, "linker64", "claude", "apk")
    /** The shells Claude's Bash tool runs commands in. */
    private val SHELLS = setOf("bash", "sh", "zsh", "dash")
    private val SESSION = Regex("""\d+\.\d+\.\d+""")
    private val SPACES = Regex("\\s+")
    /** Anything that has run this long is something the user keeps (a server, a build), never ended. */
    const val KEEP_MS = 10 * 60_000L
    private const val INIT = 1
    /** Its log tag, also for the service's look that runs it ([SessionService]). */
    const val TAG = "ProcessGuard"
}
