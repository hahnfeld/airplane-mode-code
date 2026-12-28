package app.airplanemodecode.module.phone

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.system.Os
import android.util.Log
import android.widget.Toast
import app.airplanemodecode.MainActivity
import app.airplanemodecode.module.Modules
import org.json.JSONObject
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import rikka.sui.Sui
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * adb-shell access for the sandbox through a Shizuku app (Shizuku-Next, Shizuku or another fork), while Phone Use is on.
 *
 * The sandbox's `rish` can't use Shizuku itself: Shizuku's own client runs Android's Java runtime,
 * which can't start inside proot. So `rish` connects here, over a Unix socket in the sandbox's
 * /usr/local/libexec, and this relays the command to [ShellService], which Shizuku runs with
 * adb-shell privileges. The socket lives in app-private storage, so no other app can reach it or put
 * one of its own in its place.
 *
 * Protocol: the client sends one JSON line {"cmd", "interactive"} with its stdout and stderr fds
 * attached (SCM_RIGHTS), then frames — 'D' + length + stdin bytes, 'E' (stdin ended), 'K' (killed).
 * The reply is one line: "exit N" or "error <message>". A {"phone": [op, args…]} line instead asks
 * for a phone screen operation (`phone` in the sandbox), which the app does itself ([PhoneCommands]).
 *
 * The service gets pipes, never the client's own fds: SELinux won't let the shell domain touch the
 * app's terminal (a /dev/pts device), so this process copies the output across.
 */
internal object ShizukuBridge {
    private const val TAG = "rish"
    /** Shizuku's permission request code: any number, to know its answer by. */
    private const val PERMISSION_REQUEST = 7
    /** How long Android gets to turn phone screen access on, once it's asked. */
    private const val TURN_ON_WAIT_MS = 3_000L
    /** How long the user gets to answer Shizuku's permission dialog, and Shizuku to start [ShellService]. */
    private const val PERMISSION_WAIT_S = 60L
    private const val BIND_WAIT_S = 20L
    /** The most one stdin frame from rish may carry. */
    private const val MAX_FRAME = 1 shl 20
    /** A toast says the same thing once a minute at most ([say]). */
    private const val SAY_EVERY_MS = 60_000L

    @Volatile private var server: LocalServerSocket? = null
    private var listening: LocalSocket? = null   // the bound socket [server] listens on
    @Volatile private var service: IShellService? = null
    private val binding = Any()   // one connect() at a time (not this object's lock: start/stop run on main)
    private val main = Handler(Looper.getMainLooper())

    /**
     * The Shizuku app on the phone: Shizuku-Next (the one Phone Use gets, [ShizukuInstall]), Shizuku itself, or another
     * fork. All keep Shizuku's API and its permission, so whichever defines that permission is the one, under any
     * package name. Shizuku-Next's stealth mode renames itself: the renamed copy keeps the permission, but it's re-signed
     * on the phone, so it counts as another Shizuku (isNext false); its stub at the old name defines none. Null if none.
     */
    fun manager(ctx: Context): String? =
        runCatching { ctx.packageManager.getPermissionInfo(ShizukuProvider.PERMISSION, 0).packageName }.getOrNull()

    /**
     * A Shizuku app, or Sui (root), which provides the same API without one. Not just a server that
     * answers: Shizuku's keeps running after its app is uninstalled, and without the app there's no
     * one to grant its permission.
     */
    fun isInstalled(ctx: Context) = manager(ctx) != null || isSui()

    /**
     * Sui (root, through Magisk), which has no app: the API's own check, which ShizukuProvider sets up. Not just a root
     * server: a Shizuku started as root keeps running after its app is uninstalled, and then can't ask for permission.
     */
    private fun isSui() = runCatching { Sui.isSui() }.getOrDefault(false)

    /** What to call the Shizuku app: its own name; "Sui" with none but Sui; Shizuku-Next's when there's none yet (it's the one Phone Use gets). */
    fun name(ctx: Context): String {
        val pkg = manager(ctx) ?: return if (isSui()) "Sui" else ShizukuNext.NAME
        return runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: ShizukuNext.NAME
    }

    /** [pkg]'s screen to open: its launcher entry, or any main screen it has (a Shizuku with no icon); null if it has none. */
    private fun launcher(ctx: Context, pkg: String): Intent? = ctx.packageManager.getLaunchIntentForPackage(pkg)
        ?: ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).setPackage(pkg), 0)
            .firstOrNull()?.activityInfo?.let { Intent(Intent.ACTION_MAIN).setClassName(pkg, it.name) }

    /** Whether the Shizuku app is Shizuku-Next, by its signing certificate (or one it was rotated from). */
    fun isNext(ctx: Context): Boolean {
        val pkg = manager(ctx) ?: return false
        val signing = runCatching { ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo }.getOrNull()
            ?.takeIf { !it.hasMultipleSigners() } ?: return false
        return ShizukuNext.isNext(signing.apkContentsSigners.orEmpty().map { it.toByteArray() },
            signing.signingCertificateHistory.orEmpty().map { it.toByteArray() })
    }

    /**
     * Whether Shizuku-Next will start by itself after a restart: its Start on boot, seen as its boot receiver, enabled.
     * Its "ADB without Developer options" enables that receiver too, so this may say yes for that alone: no other app
     * can read the setting itself, and the row it ticks can be skipped anyway.
     */
    fun startsOnBoot(ctx: Context): Boolean {
        val pkg = manager(ctx) ?: return false
        return runCatching {
            ctx.packageManager.getComponentEnabledSetting(ComponentName(pkg, ShizukuNext.BOOT_RECEIVER)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }.getOrDefault(false)
    }

    fun isRunning() = Shizuku.pingBinder()

    /**
     * The Shizuku app as Phone Use's checklist sees it. Also tidies away a download once a Shizuku is installed (it's
     * asked whenever the list or Settings looks: Module.isReady too), so none is left behind however it got there.
     */
    fun state(ctx: Context): ShizukuState {
        val installed = isInstalled(ctx)
        if (installed) ShizukuInstall.tidy(ctx)
        return ShizukuState(
            installed = { isInstalled(ctx) }, downloaded = { ShizukuInstall.downloaded(ctx) },
            next = !installed || isNext(ctx), name = name(ctx),
            running = ::isRunning, permitted = ::hasPermission, startsOnBoot = { startsOnBoot(ctx) },
        )
    }

    /**
     * The Shizuku app, if it has a screen to open (Sui has none). Shizuku-Next's release page only with no Shizuku at
     * all: never in place of one that's installed.
     */
    fun open(ctx: Context) {
        val owner = manager(ctx)
        if (owner == null && isSui()) return
        val intent = if (owner == null) Intent(Intent.ACTION_VIEW, Uri.parse(ShizukuNext.RELEASES)) else launcher(ctx, owner)
        if (intent == null) {
            // One with no screen of its own (a companion that stands in for another app): the user knows which app runs it.
            main.post { Toast.makeText(ctx, "Open the app that runs your Shizuku, then come back", Toast.LENGTH_LONG).show() }
            return
        }
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * Phone screen access, turned on by the app through the shell, with Shizuku's adb-shell rights, as `adb shell` would:
     * this app's own restricted settings allowed, as the user's "Allow restricted settings" does (from Android 14,
     * Android won't run a sideloaded app's accessibility service while they're blocked, however it was turned on), then
     * its own accessibility service added to those already on. Spares the user Android's Accessibility settings and its
     * "Restricted setting" block. Off the main thread; throws if it didn't take, and the checklist's row (or `phone setup`) then opens those settings.
     */
    fun enablePhoneScreen(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33) runCatching { shell(ctx, "cmd appops set ${ctx.packageName} ACCESS_RESTRICTED_SETTINGS allow") }
        val component = ComponentName(ctx, PhoneAccessibility::class.java).flattenToString()
        val list = PhoneCommands.withService(shell(ctx, "settings get secure enabled_accessibility_services"), component)
        if (list != null) shell(ctx, "settings put secure enabled_accessibility_services '$list'")
        shell(ctx, "settings put secure accessibility_enabled 1")
        // Android binds it a moment later, or not at all (a phone that keeps it blocked): either way, known here.
        check(until(TURN_ON_WAIT_MS) { PhoneAccessibility.instance != null }) { "Android didn't turn it on" }
    }

    /** Looks at the checklist again as soon as Shizuku's connection arrives (Shizuku sends it to this app's running process when it starts). */
    private val arrived = Shizuku.OnBinderReceivedListener { MainActivity.recheck() }
    /** And as soon as it's gone (Shizuku stopped): its Start row unticks. */
    private val gone = Shizuku.OnBinderDeadListener { MainActivity.recheck() }

    fun hasPermission() = isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Whether Shizuku will still show its permission dialog (not after "Deny and don't ask again"). */
    fun askable() = runCatching { !Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)

    /** Shows Shizuku's own permission dialog; [onResult] gets whether it was granted. Returns its listener. */
    fun requestPermission(onResult: (Boolean) -> Unit): Shizuku.OnRequestPermissionResultListener {
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != PERMISSION_REQUEST) return
                Shizuku.removeRequestPermissionResultListener(this)
                unanswered = false
                onResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        unanswered = true
        Shizuku.requestPermission(PERMISSION_REQUEST)
        return listener
    }

    /**
     * The last [requestPermission] never got an answer, as when Shizuku's server outlived its app: a
     * reinstalled Shizuku can't show that server's prompt (it crashes). Asking clears it.
     */
    fun unanswered() = unanswered.also { unanswered = false }
    @Volatile private var unanswered = false

    @Synchronized
    fun start(ctx: Context) {
        if (server != null || !Modules.isOn(ctx, PhoneUse)) return
        val app = ctx.applicationContext
        val path = socketFile(app).apply { parentFile?.mkdirs(); delete() }
        val bound = LocalSocket(LocalSocket.SOCKET_STREAM)
        val socket = runCatching {
            bound.bind(LocalSocketAddress(path.path, LocalSocketAddress.Namespace.FILESYSTEM))
            LocalServerSocket(bound.fileDescriptor)
        }.getOrElse { Log.e(TAG, "can't listen", it); runCatching { bound.close() }; return }
        listening = bound
        server = socket
        Shizuku.addBinderReceivedListenerSticky(arrived)
        Shizuku.addBinderDeadListener(gone)
        thread(name = "rish-accept") {
            while (server === socket) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                if (server !== socket) { client.close(); break }
                thread(name = "rish-client") { serve(app, client) }
            }
        }
    }

    @Synchronized
    fun stop(ctx: Context) {
        PhoneScreenActivity.current?.close()
        server?.let { socket ->
            server = null
            // accept() doesn't notice close(); a throwaway connection wakes it so its thread can exit.
            val path = socketFile(ctx).path
            runCatching { LocalSocket().use { it.connect(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM)) } }
            runCatching { socket.close() }
            runCatching { listening?.close() }
            listening = null
            socketFile(ctx).delete()
        }
        // Unbound even when the socket was already gone: a phone action that waited out the toggle
        // must not leave a service behind.
        Shizuku.removeBinderReceivedListener(arrived)
        Shizuku.removeBinderDeadListener(gone)
        if (bindAsked) runCatching { Shizuku.unbindUserService(serviceArgs(ctx), connection, true) }
        bindAsked = false
        service = null
    }

    private fun serve(ctx: Context, client: LocalSocket) {
        var fds: Array<FileDescriptor>? = null
        try {
            // Only our own sandbox (same uid) may run commands with adb-shell privileges. The socket's
            // directory already keeps other apps out; this holds even if that ever changes.
            if (client.peerCredentials.uid != Process.myUid()) return
            val input = DataInputStream(client.inputStream)
            val header = JSONObject(readLine(input))
            fds = client.ancillaryFileDescriptors
            relay(ctx, client, input, header, fds)
        } catch (e: Exception) {
            Log.w(TAG, "rish request failed", e)
        } finally {
            // Our copies of the client's stdout/stderr. If they stay open, whatever reads the other
            // end of a pipe (rish … | head) never sees EOF and waits forever.
            fds?.forEach { runCatching { Os.close(it) } }
            runCatching { client.close() }
        }
    }

    private fun relay(ctx: Context, client: LocalSocket, input: DataInputStream, header: JSONObject, fds: Array<FileDescriptor>?) {
        val out = client.outputStream
        fun reply(line: String) { runCatching { out.write("$line\n".toByteArray()); out.flush() } }

        if (fds == null || fds.size < 2) return reply("error rish sent no output streams")
        header.optJSONArray("phone")?.let { op ->
            return reply(try { PhoneCommands.run(ctx, op, FileOutputStream(fds[0])); "exit 0" } catch (e: Exception) { "error ${why(e)}" })
        }

        val shell = try { connect(ctx) } catch (e: Exception) { return reply("error ${why(e)}") }
        val stdin = ParcelFileDescriptor.createPipe()
        val stdout = ParcelFileDescriptor.createPipe()
        val stderr = ParcelFileDescriptor.createPipe()
        val id = try {
            shell.start(header.optString("cmd"), header.optBoolean("interactive"), stdin[0], stdout[1], stderr[1])
        } catch (e: Exception) {
            listOf(stdin[1], stdout[0], stderr[0]).forEach { runCatching { it.close() } }
            reply("error couldn't start the command: ${why(e)}")
            return
        } finally {
            listOf(stdin[0], stdout[1], stderr[1]).forEach { it.close() }   // the service has its own copies
        }
        val output = listOf(copy(stdout[0], fds[0]), copy(stderr[0], fds[1]))

        // Feed stdin from the client's frames. 'K' or the client vanishing (Ctrl-C) kills the command.
        thread(name = "rish-stdin") {
            val sink = FileOutputStream(stdin[1].fileDescriptor)
            var running = true
            try {
                while (running) {
                    // Every frame is a type byte, a 4-byte length (0 for E and K), then that many bytes.
                    val kind = input.readByte().toInt().toChar()
                    val data = ByteArray(input.readInt().also { require(it in 0..MAX_FRAME) }).also { input.readFully(it) }
                    when (kind) {
                        'D' -> sink.write(data)
                        'E' -> { runCatching { stdin[1].close() }; running = false }
                        'K' -> { runCatching { shell.kill(id) }; running = false }
                    }
                }
                input.read()   // after E: only returns once the client goes away
                runCatching { shell.kill(id) }
            } catch (_: Exception) {
                runCatching { shell.kill(id) }
            } finally {
                runCatching { stdin[1].close() }
            }
        }

        val code = runCatching { shell.waitFor(id) }.getOrNull()
        // All output shown before the client sees the exit code, and before serve() closes its fds.
        // If the service died, its pipe ends died with it, so these still finish.
        output.forEach { it.join() }
        reply(if (code == null) "error lost the Shizuku service" else "exit $code")
    }

    /** The socket `rish` connects to: the sandbox's /usr/local/libexec/rish.sock, which nothing there cleans up. */
    private fun socketFile(ctx: Context) = File(ctx.filesDir, "libexec/rish.sock")

    /** A failure for the client to show. Shizuku dying mid-call has no message of its own. */
    fun why(e: Throwable) = if (e is RemoteException) "lost the Shizuku service" else e.message ?: e.toString()

    /** Runs [command] as the shell user; returns its output, stdout and stderr together. [mustSucceed]: throws unless it exits 0. */
    fun sh(ctx: Context, command: String, mustSucceed: Boolean = false): String {
        val shell = connect(ctx)
        val (read, write) = ParcelFileDescriptor.createPipe()
        return ParcelFileDescriptor.AutoCloseInputStream(read).use { output ->
            val id = ParcelFileDescriptor.open(File("/dev/null"), ParcelFileDescriptor.MODE_READ_ONLY).use { none ->
                write.use { shell.start(command, false, none, it, it) }
            }
            val text = String(output.readBytes())
            val code = shell.waitFor(id)
            if (mustSucceed) PhoneCommands.ran(code, text)
            text
        }
    }

    /** [command] in Shizuku's adb shell, for the app's own use; off the main thread. Throws if it fails, saying what it printed. */
    fun shell(ctx: Context, command: String) = sh(ctx, command, mustSucceed = true)

    /** When each toast was last shown ([say]). */
    private val said = ConcurrentHashMap<String, Long>()

    /** A toast for the user (two lines at most); the same one once a minute at most: Claude may ask again and again meanwhile. */
    fun say(ctx: Context, text: String) {
        val now = SystemClock.uptimeMillis()
        val last = said[text]
        if (last != null && now - last < SAY_EVERY_MS) return
        said[text] = now
        main.post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }
    }

    /** The bound [ShellService] if it's already connected, for the phone screen window. */
    fun connected(): IShellService? = service?.takeIf { it.asBinder().isBinderAlive }

    /** The bound [ShellService], binding it (and asking for Shizuku permission) if needed. */
    fun connect(ctx: Context): IShellService {
        synchronized(binding) {
            check(server != null) { "Phone Use is off. Turn it on: ⋮ → Settings → Phone Use" }
            // Shizuku sends its connection to this app's process when it starts (once per process): one that
            // started before this process may need the app reopened to be seen.
            if (!isRunning()) {
                // After a restart of the phone, most likely: the user is told on the phone too, not only Claude.
                say(ctx, "Phone Use needs ${name(ctx)}. Start it again in ${name(ctx)}, on Wi-Fi.")
                error("${name(ctx)} isn't running. Start it again in ${name(ctx)} (it stops when the phone restarts, unless its " +
                    "Start on boot is on). If it's already running, quit Airplane Mode Code (⋮ → Quit) and open it again.")
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                val answered = CountDownLatch(1)
                var granted = false
                val listener = requestPermission { granted = it; answered.countDown() }
                if (!answered.await(PERMISSION_WAIT_S, TimeUnit.SECONDS)) Shizuku.removeRequestPermissionResultListener(listener)
                if (!granted) error("Shizuku permission wasn't granted. Allow Airplane Mode Code in ${name(ctx)}.")
            }
            connected()?.let { return it }

            val latch = CountDownLatch(1).also { bound = it }
            main.post {
                // On main, where stop() runs: support turned off since the check above binds nothing.
                if (server == null) latch.countDown()
                else runCatching { bindAsked = true; Shizuku.bindUserService(serviceArgs(ctx), connection) }.onFailure { latch.countDown() }
            }
            latch.await(BIND_WAIT_S, TimeUnit.SECONDS)
            return service ?: error("couldn't start the Shizuku service")
        }
    }

    /**
     * The one connection to [ShellService], however often it's bound (Shizuku restarted, say): Shizuku keeps each
     * connection it's given, so a new one each time would pile up, and [stop] would unbind only the last.
     */
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) service = IShellService.Stub.asInterface(binder)
            bound?.countDown()
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }
    /** Counted down when the [connect] under way gets its service. */
    @Volatile private var bound: CountDownLatch? = null
    /** Whether [connection] has been bound since the last [stop] (both on main). */
    private var bindAsked = false

    private fun serviceArgs(ctx: Context): Shizuku.UserServiceArgs {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt() }
            .getOrDefault(1)
        return Shizuku.UserServiceArgs(ComponentName(ctx.packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("rish")
            .debuggable(false)
            .version(version)
    }

    /** Copies a pipe from the service to one of the client's fds (its terminal, a pipe, a file). */
    private fun copy(from: ParcelFileDescriptor, to: FileDescriptor) = thread(name = "rish-output") {
        // FileOutputStream is unbuffered, so each chunk reaches the client as soon as it's read.
        runCatching { ParcelFileDescriptor.AutoCloseInputStream(from).use { it.copyTo(FileOutputStream(to)) } }
    }

    private fun readLine(input: DataInputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            bytes.write(b)
        }
        return bytes.toString(Charsets.UTF_8.name())
    }
}
