package app.airplanemodecode

import android.app.AlarmManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.termux.terminal.TerminalSession
import java.io.File
import kotlin.concurrent.thread

/**
 * Keeps Remote Control running while it's on (⋮ → Settings → Remote Control, off by default): `claude remote-control`
 * in a tab of its own, out of sight ([Tab.Remote]), started again whenever it may have stopped, and tried again by
 * alarm after a failure. [RemoteControl] decides what a failure was and when to retry; this acts on it. The app never
 * types into Claude Code: it only reads its screen and its config. Main thread, unless said otherwise.
 */
internal object RemoteSupervisor {
    private const val TAG = "app"
    private const val PREF = "remoteControl"
    /** How long after a hidden start its screen is looked at for a question ([checkAsking]). */
    private const val ASK_CHECK_MS = 15_000L
    private val main = Handler(Looper.getMainLooper())

    fun on(ctx: Context) = prefs(ctx).getBoolean(PREF, false)

    /** Turned [on] or off by the user, or by Claude Code's question answered no. */
    fun setOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(PREF, on).apply()

    /** Whether its process is up (or about to be: a session counts as running till it ends). */
    val running get() = Terminals.sessions[Tab.Remote]?.isRunning == true

    /** Running long enough to have registered ([RemoteControl.UP_MS]): there for the Claude app. */
    val up get() = running && SystemClock.elapsedRealtime() - since >= RemoteControl.UP_MS

    /** A start is under way, between [ensure] and its session being in place. */
    var starting = false
        private set
    /** A retry is set ([retryIn]): an alarm, which Doze lets through, where a Handler's delay would wait for the phone to wake. */
    private var retryDue = false
    /** When that retry is due, by the wall clock, for the notification to say; 0 with none set. */
    var retryAt = 0L
        private set
    private var tries = 0
    /** Runs in a row that failed at once ([RemoteControl.quickFails]): two, and the next registers afresh ([fresh]). */
    private var quickFails = 0
    /** The next start registers afresh ([registerAfresh]). */
    private var fresh = false
    /** When its current session started. */
    var since = 0L
        private set
    /** Why it last stopped, while it's down ([problem]); null while it runs, or before it's ever stopped. */
    var failure: RemoteControl.Failure? = null
        private set
    /** The name the running Remote Control goes by: the phone's, as it was when it started. */
    var host = ""
        private set

    /** Waiting to be tried again, or starting: the service stays for it. */
    fun due(app: Context) = on(app) && !Terminals.quit && (retryDue || starting)

    /**
     * Waiting on a question (whether to enable it, or trust the folder), read from its screen each time it's asked:
     * answered, it's no longer. While it waits it holds no wake lock, and the notification says so.
     */
    val asking get() = Terminals.sessions[Tab.Remote]?.takeIf { it.isRunning }?.let { RemoteControl.asking(it.emulator?.screen?.transcriptText.orEmpty()) } == true

    /**
     * What's wrong, for Settings to say in place of its description (in the accent); null if nothing is: it's off,
     * running, or about to be. In the user's words ([RemoteControl.Failure]); what Claude Code said is in its tab.
     */
    fun problem(ctx: Context): String? {
        if (!on(ctx)) return null
        val s = Terminals.sessions[Tab.Remote] ?: return null
        if (!s.isRunning) return failure?.summary
        // Running, but asking something (whether to enable it, or to trust the folder) where no one can see.
        return if (asking) "Waiting for your answer. Tap to answer." else null
    }

    /** Whether Claude Code has been told yes, once, to "Enable Remote Control?": it doesn't ask again. Its own global config says. Off main. */
    fun consented(app: Context) =
        RemoteControl.consented(readSandboxFile(Sandbox(app).hostFile("/root/.claude.json"), limit = 16 shl 20))

    /** The user turned it [on] or off: kept, and its count of failures starts over. Off, no retry waits, and the notification says so. */
    fun turned(app: Context, on: Boolean) {
        setOn(app, on)
        failure = null
        tries = 0
        quickFails = 0
        if (on) return
        cancelRetry(app)
        SessionService.rewake()   // its notification no longer speaks of Remote Control
    }

    /** Turned off: running, its end stops the service if nothing else runs ([Terminals.sessionEnded]); down, nothing would. */
    fun end(app: Context) {
        if (running) Terminals.sessions[Tab.Remote]?.finishIfRunning()
        else Terminals.stopServiceIfIdle(app)
    }

    /** ⋮ → Quit: no retry waits, and a quick failure before Quit and one after the next open aren't "in a row". */
    fun quit(app: Context) {
        quickFails = 0
        failure = null
        cancelRetry(app)
    }

    private fun cancelRetry(app: Context) {
        retryAt = 0
        if (!retryDue) return
        retryDue = false
        app.getSystemService(AlarmManager::class.java).cancel(SessionService.ensureLater(app))
    }

    /** Tries again in [ms], asleep or not: the alarm starts the service for it ([SessionService.ensureLater]), as after a reboot. */
    fun retryIn(app: Context, ms: Long) {
        retryDue = true
        retryAt = System.currentTimeMillis() + ms
        // Exact: Android lets an exact alarm start the service when it isn't running (USE_EXACT_ALARM); an inexact one may not.
        val alarms = app.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + ms
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, SessionService.ensureLater(app))
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, SessionService.ensureLater(app))
    }

    /**
     * Starts Remote Control if it's on and isn't running or starting. Called whenever that may have changed: it turned on,
     * Claude started, the app back on screen, Settings opened, the phone back online ([onlineAgain]), a retry due, the
     * service started after a reboot, an update or Android killing the app. So whatever happened in between, it comes
     * back. [restart] replaces a running one, once the user has said to restart Claude: Remote Control's environment is
     * read as it starts.
     */
    fun ensure(ctx: Context, restart: Boolean = false, again: Boolean = true) {
        val app = ctx.applicationContext
        if (Terminals.quit || !on(app)) return cancelRetry(app)
        if (!again && failure?.retries == false) return   // the account or the organization: only the user changes that
        if ((running && !restart) || starting) return
        // Not over setup, a reinstall or a delete: look again once it's likely done.
        if (MainActivity.settingUp || Checklist.anyRunning) return retryIn(app, RemoteControl.RETRY_MS)
        cancelRetry(app)
        starting = true
        failure = null   // trying again: what stopped it last may be past (Settings says so until it stops again)
        val afresh = fresh.also { fresh = false }
        thread {
            try {
                if (afresh) registerAfresh(app)
                val sandbox = Sandbox(app)
                if (sandbox.ready) Terminals.launch(sandbox, Tab.Remote, app, show = false)   // not set up yet: setup's end asks again
            } catch (e: Exception) {
                Log.e(TAG, "Remote Control didn't start", e)
                main.post { failure = RemoteControl.Failure.Other; retryIn(app, RemoteControl.RETRY_MS) }
            } finally {
                // After launch's own post: the session is in place by then. Started or not, the notification follows.
                main.post { starting = false; SessionService.rewake() }
            }
        }
    }

    /** The phone has a network again: worth a try now, unless what stopped it was the account or the organization. */
    fun onlineAgain(ctx: Context) = ensure(ctx, again = false)

    /** The network now reaches the internet: if it was down for want of that, now. (Not for other failures: their waits stand.) */
    fun validatedAgain(ctx: Context) {
        if (failure == RemoteControl.Failure.Offline) ensure(ctx, again = false)
    }

    /** Its session [s] is in place ([Terminals.launch]), started on a phone called [host]. */
    fun started(s: TerminalSession, host: String, app: Context) {
        since = SystemClock.elapsedRealtime()
        this.host = host
        checkAsking(s, app)
        MainActivity.refreshSettings()   // Settings, if open, says it's starting
        // Then, still running, it's on: the notification and Settings say so.
        main.postDelayed({ if (Terminals.sessions[Tab.Remote] === s && s.isRunning) { SessionService.rewake(); MainActivity.refreshSettings() } },
            RemoteControl.UP_MS)
    }

    /** Its process has ended, [s] its session: why, and when to try again, if it's still on and [s] still its session. */
    fun exited(s: TerminalSession, app: Context) {
        if (Terminals.sessions[Tab.Remote] !== s) return
        if (Terminals.quit || !on(app)) { failure = null; SessionService.rewake(); return }
        val failure = RemoteControl.classify(s.emulator?.screen?.transcriptText.orEmpty(), s.exitStatus, online(app))
        this.failure = failure
        // Asked whether to enable it, the user said no: it's off, as they want, and Settings shows it so.
        if (failure == RemoteControl.Failure.Declined) {
            setOn(app, false)
            SessionService.rewake()
            return
        }
        MainActivity.refreshSettings()   // Settings, if open, says why
        val ran = SystemClock.elapsedRealtime() - since
        tries = if (ran > RemoteControl.RAN_MS) 0 else tries + 1
        quickFails = RemoteControl.quickFails(failure, ran, quickFails)
        if (RemoteControl.registerAfresh(quickFails)) {
            quickFails = 0
            fresh = true
            val note = "\r\nStopped twice right away. Next time it starts with a new registration.\r\n".toByteArray()
            s.emulator?.append(note, note.size)
        }
        RemoteControl.retryDelay(failure, tries)?.let { retryIn(app, it) }
        SessionService.rewake()   // no wake lock for it while it's down; the notification says it's down, and till when
        Terminals.stopServiceIfIdle(app)   // with no retry due, nothing's left to keep alive: the app's return, or a reboot, brings it back
    }

    /**
     * After quick failures in a row: the record of Claude Code's last registration moved aside (kept, beside it, as
     * .stale) as its next start begins, so it registers afresh, not asking to reuse one Anthropic's end no longer
     * answers for (it gives up after 15 seconds, every time, and only this ends that). Two quick failures of other
     * kinds (a server error, a crash) move it too: then the cost is only a new registration, where the cost of not
     * moving it is Remote Control down until the user finds this file. Its own file, as the user would move it:
     * nothing is typed into Claude Code. Off the main thread.
     */
    private fun registerAfresh(app: Context) {
        val pointer = Sandbox(app).hostFile(RemoteControl.POINTER)
        if (pointer.isFile && pointer.renameTo(File(pointer.path + ".stale"))) Log.w(TAG, "Remote Control registers afresh")
    }

    /** A hidden start of [s] asks its questions (enable it? trust the folder?) at once: looked at once, a little after. */
    private fun checkAsking(s: TerminalSession, app: Context) = main.postDelayed({
        val seen = s === Terminals.current && MainActivity.terminalActivity?.hasWindowFocus() == true
        if (Terminals.sessions[Tab.Remote] !== s || !s.isRunning || seen) return@postDelayed
        if (!asking) return@postDelayed
        SessionService.rewake()
        SessionService.alert(app, "Remote Control needs your answer. Tap here, then go to ⋮ → Settings → Remote Control.")
        MainActivity.refreshSettings()
    }, ASK_CHECK_MS)

    /** Whether the phone has a network that reaches the internet. */
    private fun online(ctx: Context) = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }.getOrDefault(true)
}
