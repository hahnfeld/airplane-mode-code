package app.airplanemodecode

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.airplanemodecode.module.Modules
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient

/**
 * The terminals' sessions, one per [Tab]. They outlive the activity: the foreground service keeps the process, and so
 * them, alive while the activity comes and goes. The activity on screen is their client ([MainActivity.attach]); with
 * none, [headless] is. Main thread only, but for the first half of [launch].
 */
internal object Terminals {
    private const val TAG = "app"
    /** Lines each terminal keeps to scroll back through. */
    private const val SCROLLBACK = 2000
    private val main = Handler(Looper.getMainLooper())

    val sessions = mutableMapOf<Tab, TerminalSession>()
    /** The tab on screen, or that will be once there's a screen. */
    var shown = Tab.Claude
    val current get() = sessions[shown]
    /** Autocorrect for Claude's prompt ([MainActivity.autocorrects]), made at its first key. */
    var autocorrect: Autocorrect? = null

    /** ⋮ → Quit, or the notification's Quit: nothing starts again until the app is opened (or the phone restarted). */
    @Volatile var quit = false

    fun tabOf(s: TerminalSession) = sessions.entries.find { it.value === s }?.key
    fun finishAll() = sessions.values.forEach { it.finishIfRunning() }

    /**
     * Starts [tab] in a fresh session (replacing its old one, if any) and, with [show], shows it. Call off main; throws
     * if it can't ([MainActivity.startFailed]).
     */
    fun launch(sandbox: Sandbox, tab: Tab, ctx: Context, resume: Session? = null, show: Boolean = true) {
        // Touches files and runs getprop, hence off the main thread.
        val command = when {
            tab != Tab.Claude -> tab.command
            resume == null -> null
            // A past conversation goes back to whichever side had it: Claude, or the module that stood in for it, if it still can.
            resume.dir == Sessions.CLAUDE -> "${tab.command} ${resume.resumeArgs}"
            else -> Modules.enabled(ctx).find { it.sessions == resume.dir }?.resume(ctx, resume.resumeArgs)
        }
            // A module may have Claude start another way (Offline Model, on the phone's own model).
            ?: runCatching { Modules.claude(ctx) }.onFailure { Log.e(TAG, "An add-on couldn't say how to start Claude", it) }.getOrNull()
            ?: tab.command
        val argv = sandbox.prootCommand(command)
        val host = sandbox.hostname()   // what it's known by, for as long as it runs
        if (tab == Tab.Claude) sandbox.updateClaude()
        main.post {
            if (quit) return@post   // Quit while it got ready
            // Without an activity there's no client to give a session that would show; the next onCreate
            // finds no session and boots, which goes straight to launching. One out of sight runs regardless.
            val activity = MainActivity.terminalActivity
            val client = activity ?: headless(ctx).takeIf { !show } ?: return@post
            sessions[tab]?.finishIfRunning()
            autocorrect?.forget()
            val env = sandbox.env().map { "${it.key}=${it.value}" }.toTypedArray()
            val s = TerminalSession(argv[0], sandbox.workspace.absolutePath, argv, env, SCROLLBACK, client)
            sessions[tab] = s
            if (tab == Tab.Remote) RemoteSupervisor.started(s, host, ctx)
            // Started out of sight while its tab is showing (a retry): it shows, not the session that ended.
            if (activity != null && (show || shown == tab)) {
                shown = tab
                activity.attach(s)
            } else s.updateSize(80, 40)   // the process starts once it has a size; a view resizes it if it's ever shown
            // Refused from the background (a network change woke this): Remote Control tries again by alarm, which Android allows.
            val started = SessionService.start(ctx, remote = tab == Tab.Remote)
            if (!started && tab == Tab.Remote) RemoteSupervisor.retryIn(ctx.applicationContext, RemoteControl.RETRY_MS)
        }
    }

    /**
     * [s] has ended: Remote Control's end is looked into, the service stops if nothing's left for it, and the screen gets
     * a plain notice in place of Termux's.
     */
    fun sessionEnded(s: TerminalSession, app: Context) {
        val tab = tabOf(s) ?: return   // a session that was already replaced
        // Before the notice below clears the screen: what it said as it exited.
        if (tab == Tab.Remote) RemoteSupervisor.exited(s, app)
        stopServiceIfIdle(app)
        // Termux has just printed "[Process completed … - press Enter]" wherever the cursor was —
        // for Claude's TUI that's mid-screen, on top of its input box. Start the visible screen over
        // (scrollback is kept) with normal terminal state and a plain notice instead.
        val status = s.exitStatus
        val how = when {
            status == 0 -> "exited"
            status < 0 -> "was stopped"   // killed by a signal: Quit, Restart, or Android
            else -> "exited with code $status"
        }
        // Remote Control's screen is kept, below its last words: why it stopped is what's worth reading there.
        val clear = if (tab == Tab.Remote) "\r\n\n" else "\u001b[2J\u001b[H"
        val again = if (tab == Tab.Remote && !RemoteSupervisor.on(app)) "Remote Control is off. Press Enter to turn it on." else "Press Enter to start it again."
        val notice = "\u001b[?1049l\u001b[0m\u001b[?25h$clear${tab.noun} $how. $again\r\n".toByteArray()
        s.emulator?.append(notice, notice.size)
    }

    /**
     * Stops the keep-alive service if it has nothing left to do: no session running, no setup or delete under way, and
     * Remote Control not waiting to be tried again. A notification saying Claude Code runs would be untrue.
     */
    fun stopServiceIfIdle(app: Context) {
        if (!MainActivity.working && sessions.values.none { it.isRunning } && !RemoteSupervisor.due(app)) SessionService.stop(app)
    }

    private var headlessClient: TerminalSessionClient? = null

    /** The client of sessions no activity has: Remote Control's, started while the app's screen is gone, and any the activity left. */
    fun headless(ctx: Context) = headlessClient ?: Headless(ctx.applicationContext).also { headlessClient = it }

    private class Headless(private val app: Context) : TerminalSessionClient {
        override fun onSessionFinished(finishedSession: TerminalSession) = sessionEnded(finishedSession, app)
        override fun onTextChanged(changedSession: TerminalSession) {}
        override fun onTitleChanged(changedSession: TerminalSession) {}
        override fun onCopyTextToClipboard(session: TerminalSession, text: String) {}
        override fun onPasteTextFromClipboard(session: TerminalSession) {}
        override fun onBell(session: TerminalSession) {}
        override fun onColorsChanged(session: TerminalSession) {}
        override fun onTerminalCursorStateChange(state: Boolean) {}
        override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
        override fun logError(tag: String, message: String) { Log.e(tag, message) }
        override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
        override fun logInfo(tag: String, message: String) {}
        override fun logDebug(tag: String, message: String) {}
        override fun logVerbose(tag: String, message: String) {}
        override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
        override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "", e) }
    }
}
