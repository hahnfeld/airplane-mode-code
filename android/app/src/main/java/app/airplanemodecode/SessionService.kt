package app.airplanemodecode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import app.airplanemodecode.module.Modules
import org.json.JSONObject
import java.io.File

/**
 * Keeps Claude Code (and a first-run download) alive while the app is in the background.
 *
 * The CLI is a child process of *this* app's process, so its fate is the app's fate: once the
 * activity stops, Android is free to freeze the process (the cached-app freezer) or reclaim it
 * outright. Nothing here runs the CLI — a started foreground service raises the whole process's
 * importance, which is what keeps the child alive.
 *
 * The wake lock is a separate problem from the same family: importance stops the process being
 * killed, but Doze can still suspend the CPU out from under it on an idle screen-off phone. It's
 * bounded, and renewed each time a session (re)starts.
 *
 * It also handles the requests the sandbox's helper scripts leave in home/.app-requests while sessions
 * run: xdg-open's URLs (OAuth login) and files, Claude Code's own notifications (from the hooks in
 * assets/app-settings.json), which become phone notifications while the app isn't on screen, and
 * the requests of modules that are on (Module.requests). One watcher for them all: Android delivers
 * a directory's events to only one FileObserver per process.
 */
class SessionService : Service() {

    private var lock: PowerManager.WakeLock? = null
    private var watcher: FileObserver? = null
    private val main = Handler(Looper.getMainLooper())
    /** Whether the modules that are on have been started ([onStartCommand]). */
    private var modulesStarted = false
    /** Back online: Remote Control, if it's on and down, tries again now rather than at its next retry. On the main thread. */
    private val online = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { RemoteSupervisor.onlineAgain(this@SessionService) }
        // A network can come up before it's known to reach the internet: Remote Control failing in between counts as offline.
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) RemoteSupervisor.validatedAgain(this@SessionService)
        }
    }
    /** Until when (elapsedRealtime) the wake lock is owed to sessions started: [WAKE_LOCK_MS] after the last that wasn't Remote Control's. */
    private var sessionsUntil = 0L
    @Volatile private var turnStarted = Long.MAX_VALUE   // unknown start: never counts as long
    /** Where [ProcessGuard] looks, every [ProcessGuard.TICK_MS] while the service runs: while sessions do. */
    private val guard = HandlerThread("process-guard").apply { start() }
    private val guarding = Handler(guard.looper)
    private val look = object : Runnable {
        /** What the last look failed with: logged once, not every two seconds while it goes on. */
        private var failed: String? = null
        override fun run() {
            val error = runCatching { ProcessGuard.tick(this@SessionService) }.exceptionOrNull()
            if (error != null && error.toString() != failed) Log.w(ProcessGuard.TAG, error)
            failed = error?.toString()
            guarding.postDelayed(this, ProcessGuard.TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        val dir = File(filesDir, "home/.app-requests").apply { mkdirs() }
        val moduleRequests = Modules.requests
        // Helpers write a temp file and rename it into place (MOVED_TO); the temp names match nothing here.
        watcher = object : FileObserver(dir, MOVED_TO or CLOSE_WRITE) {
            override fun onEvent(event: Int, path: String?) {
                when (path) {
                    "open-request" -> take(File(dir, path)).trim().let { if (it.startsWith("/")) openFile(it) else openUrl(this@SessionService, it) }
                    "notify-request" -> runCatching { JSONObject(take(File(dir, path))) }.getOrNull()?.let(::onHook)
                    in moduleRequests -> {
                        // A module that's off answers nothing: its request is just removed.
                        val name = path ?: return
                        val text = take(File(dir, name))
                        Modules.answering(applicationContext, name)?.onRequest(applicationContext, name, text)
                    }
                }
            }
        }.apply { startWatching() }
        runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(online, main) }
        guarding.post(look)
    }

    /**
     * Reads a request file and removes it. Anything in the sandbox can write these, so only a small
     * regular file is read ([readSandboxFile]): not a link (to /dev/zero, say), a pipe that would block, or a huge file.
     */
    private fun take(file: File) = readSandboxFile(file).orEmpty().also { file.delete() }

    /**
     * A sandbox file, in the app the user picks: never one chosen for them, since anything in the
     * sandbox can call xdg-open. Only what [SharedFiles.shareable] allows: no hidden files or APKs.
     */
    private fun openFile(guest: String) {
        val file = SharedFiles.shareable(this, Sandbox(applicationContext).hostFile(guest)) ?: return
        val type = SharedFiles.type(file)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(SharedFiles.uri(this, file), type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Text no app claims by its own type (Markdown, say) still opens as plain text, in the browser at least.
        if (type.startsWith("text/") && packageManager.queryIntentActivities(view, 0).isEmpty()) view.setDataAndType(view.data, "text/plain")
        // With no app for it, Android's chooser shows nothing at all: say so instead.
        if (packageManager.queryIntentActivities(view, 0).isEmpty()) {
            main.post { Toast.makeText(this, "No app on this phone can open ${file.name}", Toast.LENGTH_LONG).show() }
            return
        }
        runCatching { startActivity(Intent.createChooser(view, "Open ${file.name} with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            MainActivity.stop(applicationContext)
            return START_NOT_STICKY
        }
        // Android may refuse it from the background (from Android 12): a sticky restart, below, comes that way.
        if (runCatching { startForeground(ID, build()) }.isFailure) {
            stopSelf()
            return START_NOT_STICKY
        }
        val remoteOn = RemoteSupervisor.on(this)
        // Restarted by Android after it killed the app (sticky, below), for Remote Control, since turned off: nothing to do.
        if (intent == null && !remoteOn) {
            stopSelf()
            return START_NOT_STICKY
        }
        // The modules that are on: once per service, and not for a Quit (above), which stops them.
        if (!modulesStarted) {
            modulesStarted = true
            Modules.enabled(this).forEach { it.start(this) }
        }
        // Restarted for Remote Control, or started for it after a reboot or an update (BootReceiver): it comes back.
        // Not on every start: Remote Control's own start comes this way too, and one that fails at once would loop.
        if (intent == null || intent.action == ACTION_ENSURE) RemoteSupervisor.ensure(this)
        if (intent != null && intent.action == null && !intent.getBooleanExtra(EXTRA_REMOTE, false)) sessionsUntil = SystemClock.elapsedRealtime() + WAKE_LOCK_MS
        holdLock()
        // Not sticky for sessions alone: if Android kills us the CLI died with the process, and restarting an empty
        // service would only show a notification that lies. Remote Control, though, is meant to be running, so it's restarted.
        return if (remoteOn) START_STICKY else START_NOT_STICKY
    }

    /**
     * Never indefinite for a session: a forgotten one must not drain the battery, so an hour from the last one started.
     * Remote Control, while it runs, is what the user turned on to be there whenever the Claude app calls, so Doze mustn't
     * cut it off. While it's down (failing, waiting to try again), it holds nothing: what's left of the sessions' hour, if
     * any. An acquire replaces the last one's timeout, or lack of one.
     */
    @android.annotation.SuppressLint("WakelockTimeout")   // Remote Control's, on purpose: see above
    private fun holdLock() {
        val wake = lock ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "app:session").also {
            it.setReferenceCounted(false)
            lock = it
        }
        val left = sessionsUntil - SystemClock.elapsedRealtime()
        when {
            RemoteSupervisor.running && !RemoteSupervisor.asking -> wake.acquire()
            // Starting, woken by a retry's alarm: long enough for it to be running, when the line above takes over.
            RemoteSupervisor.starting -> wake.acquire(maxOf(left, START_WAKE_MS))
            left > 0 -> wake.acquire(left)
            wake.isHeld -> wake.release()
        }
        getSystemService(NotificationManager::class.java).notify(ID, build())   // its title follows Remote Control too
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(online) }
        watcher?.stopWatching()
        // Last looks, for what the sessions' end left behind: a killed proot's commands are only handed to init once it
        // has died, which can take a moment after Quit. Then no more.
        guarding.removeCallbacks(look)
        val app = applicationContext
        guarding.post { repeat(4) { runCatching { ProcessGuard.tick(app) }; Thread.sleep(500) } }
        guard.quitSafely()
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        super.onDestroy()
    }

    /**
     * A Claude Code hook event. UserPromptSubmit marks when a turn starts; Stop (the turn is done)
     * notifies only for turns that ran a minute or more; Notification does when Claude needs
     * something (permission, a question) — but not its idle "waiting for your input" reminder, which
     * would ping after every reply. Nothing is posted while the app is on screen.
     */
    private fun onHook(event: JSONObject) {
        val now = System.currentTimeMillis()
        val message = when (event.optString("hook_event_name")) {
            "UserPromptSubmit" -> { turnStarted = now; return }
            "Stop" -> {
                val took = now - turnStarted
                turnStarted = Long.MAX_VALUE
                if (took < LONG_TURN_MS) return
                "Claude has finished"
            }
            else -> {
                if (event.optString("notification_type") == "idle_prompt") return
                event.optString("message").ifBlank { return }
            }
        }
        alert(this, message)
    }

    private fun openApp() = openApp(this)

    private fun build(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Claude Code session", NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SessionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val retryAt = RemoteSupervisor.retryAt.takeIf { it > 0 }?.let { android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it)) }
        val (title, text) = RemoteControl.notice(
            on = RemoteSupervisor.on(this),
            up = RemoteSupervisor.up,
            starting = RemoteSupervisor.starting || RemoteSupervisor.running,
            asking = RemoteSupervisor.asking,
            failure = RemoteSupervisor.failure,
            host = RemoteSupervisor.host,
            retryAt = retryAt,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Quit", stop).build())   // as ⋮ → Quit: everything, Remote Control too
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "SessionService"
        private const val CHANNEL = "session"
        private const val ID = 9002
        private const val ACTION_STOP = "app.airplanemodecode.STOP"
        private const val ACTION_ENSURE = "app.airplanemodecode.ENSURE_REMOTE"
        private const val EXTRA_REMOTE = "remote"
        private const val START_WAKE_MS = 2 * 60_000L
        private const val WAKE_LOCK_MS = 60 * 60 * 1000L
        /** Claude's alerts: it's finished, or needs something. */
        private const val ALERT_CHANNEL = "alerts"
        private const val ALERT_ID = 9003
        private const val LONG_TURN_MS = 60_000L

        /** The notification manager, with [ALERT_CHANNEL] set up; null if the user has turned those off. */
        private fun alerts(ctx: Context): NotificationManager? {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL, "Claude Code alerts", NotificationManager.IMPORTANCE_HIGH)
            )
            val off = !nm.areNotificationsEnabled() || nm.getNotificationChannel(ALERT_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
            return if (off) null else nm
        }

        /** Only web pages, in a browser: anything in the sandbox can call xdg-open, and other schemes
         *  (or an https link another app claims) reach payment, SMS and other apps' deep links. */
        fun openUrl(ctx: Context, url: String) {
            val uri = Uri.parse(url)
            if (uri.scheme != "https") return
            val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // The default browser, by package: a bare https intent goes to whichever app claims the link.
            ctx.packageManager.resolveActivity(Intent(view).setData(Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.takeIf { it != "android" }?.let(view::setPackage)
            runCatching { ctx.startActivity(view) }
        }

        /**
         * Keeps the process alive for a session starting; [remote] if it's Remote Control's, which the wake lock treats apart.
         * False if Android wouldn't start the service: from the background, it may refuse (from Android 12).
         */
        fun start(ctx: Context, remote: Boolean = false) = foreground(ctx, Intent(ctx, SessionService::class.java).putExtra(EXTRA_REMOTE, remote))

        /** Starts Remote Control if it's on, with the service: after a reboot or an update (BootReceiver). */
        fun ensureRemote(ctx: Context) = foreground(ctx, Intent(ctx, SessionService::class.java).setAction(ACTION_ENSURE))

        private fun foreground(ctx: Context, intent: Intent) = runCatching { ctx.startForegroundService(intent) }
            .onFailure { Log.w(TAG, "Android didn't start the service: $it") }.isSuccess

        /** The same, for an alarm to start later: Remote Control's retries ([RemoteSupervisor.ensure]). */
        fun ensureLater(ctx: Context): PendingIntent = PendingIntent.getForegroundService(
            ctx, 2, Intent(ctx, SessionService::class.java).setAction(ACTION_ENSURE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, SessionService::class.java))
        }

        /** The running service, if there is one; main thread only. */
        private var instance: SessionService? = null

        /** Remote Control has stopped or started: the wake lock follows ([holdLock]). Main thread. */
        fun rewake() = instance?.holdLock()

        private fun openApp(ctx: Context) =
            PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

        /**
         * Tells the user something while the app is off screen (on screen, nothing: they can see for themselves).
         * Claude's own alerts come this way, and a module's (Offline Model: the phone's model has stopped until
         * the app is back). A tap opens the app, and coming back clears it ([clearAlert]).
         */
        fun alert(ctx: Context, message: String) {
            if (MainActivity.visible) return
            val nm = alerts(ctx) ?: return
            nm.notify(
                ALERT_ID, Notification.Builder(ctx, ALERT_CHANNEL)
                    .setContentTitle("Claude Code")   // fixed: the sandbox writes Claude's events, and could pose as another app
                    .setContentText(message.take(200))
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentIntent(openApp(ctx))
                    .setAutoCancel(true)
                    .build()
            )
        }

        fun clearAlert(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
        }
    }
}

/**
 * The phone has restarted, or the app was updated: either ends every process, and nothing of the app runs until it's
 * opened. Remote Control, if it's on, should be there regardless, so the service starts it ([SessionService.ensureRemote]).
 */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val ours = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (ours && RemoteSupervisor.on(ctx)) SessionService.ensureRemote(ctx)
    }
}
