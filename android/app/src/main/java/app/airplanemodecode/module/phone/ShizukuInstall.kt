package app.airplanemodecode.module.phone

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.airplanemodecode.MainActivity
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Phone Use's first two rows: Download Shizuku-Next, which the app does (from its GitHub release, checked to be
 * Shizuku-Next before it's kept: [ShizukuNext.refuse]), then Install Shizuku-Next, a button the user taps, which hands
 * it to Android's installer while the app is on screen. Android asks, once, whether this app may install apps, then
 * whether to install it. Nothing here waits on the user: the checklist looks again when they come back, and the
 * download stays until it's installed.
 */
internal object ShizukuInstall {
    /** The download, kept once it's checked; removed once Shizuku is installed. */
    private fun apk(ctx: Context) = File(ctx.filesDir, "shizuku-next.apk")

    /** Whether a checked download is waiting to be installed; one too old to bother with is removed, to fetch afresh. */
    fun downloaded(ctx: Context): Boolean {
        val apk = apk(ctx)
        if (apk.isFile && System.currentTimeMillis() - apk.lastModified() > ShizukuNext.STALE_MS) apk.delete()
        return apk.isFile
    }

    /** Removes the download once a Shizuku is installed (by this, or by the user some other way). */
    fun tidy(ctx: Context) { apk(ctx).delete() }

    /** Downloads and checks it, off the main thread; fails saying why, in the user's words (the row shows it, with Retry). */
    fun download(ctx: Context, log: (String) -> Unit) {
        val app = ctx.applicationContext
        val part = File.createTempFile("shizuku-next", ".part", app.cacheDir)   // its own file: two runs never share one
        try {
            fetch(part, log)
            verify(app, part)
            if (!part.renameTo(apk(app))) part.copyTo(apk(app), overwrite = true)
        } finally {
            part.delete()
        }
    }

    private fun fetch(to: File, log: (String) -> Unit) {
        log("Downloading ${ShizukuNext.NAME}")
        try {
            val http = (URL(ShizukuNext.APK).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true   // github.com to its file host, https both
            }
            try {
                if (http.responseCode != 200) error("GitHub didn't have it (answer ${http.responseCode}). Tap Retry, or use the link below.")
                http.inputStream.use { input -> to.outputStream().use { ShizukuNext.copy(input, it, http.contentLengthLong, log) } }
            } finally {
                http.disconnect()
            }
        } catch (e: IOException) {
            // No internet (likely, for an app made for airplanes), a dropped connection, or a full phone.
            error(if (e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException)
                "Couldn't reach GitHub. Check your internet connection, then tap Retry." else "The download failed (${e.message}). Tap Retry.")
        }
    }

    @Suppress("DEPRECATION")   // GET_SIGNATURES: before Android 13 an archive's signingInfo may be missing; its signatures aren't
    private fun verify(ctx: Context, apk: File) {
        val info = ctx.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
        val signing = info?.signingInfo?.takeIf { !it.hasMultipleSigners() }
        val current = signing?.apkContentsSigners?.map { it.toByteArray() } ?: info?.signatures?.map { it.toByteArray() }.orEmpty()
        val history = signing?.signingCertificateHistory?.map { it.toByteArray() }.orEmpty()
        ShizukuNext.refuse(info?.packageName, current, history)?.let {
            error("This download is not the real ${ShizukuNext.NAME} ($it). Use the link below to get it.")
        }
    }

    /** The session Android is installing now: its answers about any other are old, and ignored. */
    @Volatile private var session = -1
    /** A tap's session is still being written: a second tap meanwhile would cut the first short, for nothing. */
    @Volatile private var preparing = false

    /** Install Shizuku-Next's button: Android's installer, for the checked download. On the main thread, from the checklist. */
    fun install(activity: Activity) {
        val app = activity.applicationContext
        val apk = apk(app).takeIf { it.isFile } ?: error("The download is gone. Download it again above.")
        if (preparing) return
        // Shizuku's package, though no Shizuku answers here (in a work profile, or a stealth stub): Android would refuse
        // this one for it every time, unless it's Shizuku-Next too.
        val there = runCatching {
            app.packageManager.getPackageInfo(ShizukuNext.PACKAGE, PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.GET_SIGNING_CERTIFICATES)
        }.getOrNull()
        val signing = there?.signingInfo?.takeIf { !it.hasMultipleSigners() }
        val itsNext = signing != null && ShizukuNext.isNext(signing.apkContentsSigners.orEmpty().map { it.toByteArray() },
            signing.signingCertificateHistory.orEmpty().map { it.toByteArray() })
        if (ShizukuNext.blocks(there != null, itsNext)) error(ShizukuNext.failure(ShizukuNext.Outcome.Failed("conflict", ShizukuNext.CONFLICT)))
        val installer = app.packageManager.packageInstaller
        // One at a time: a session from an earlier tap that was never answered goes.
        session.takeIf { it >= 0 }?.let { runCatching { installer.abandonSession(it) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ShizukuNext.PACKAGE) }
        val id = installer.createSession(params)
        session = id
        preparing = true
        thread(name = "shizuku-install") {   // 8 MB copied into the session: not on the main thread
            try {
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    // To this app's own receiver, not exported: no other app can answer in Android's place. Mutable,
                    // for Android to add its answer (required from Android 12).
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getBroadcast(app, id, Intent(app, Result::class.java), flags).intentSender)
                }
            } catch (e: Exception) {
                runCatching { installer.abandonSession(id) }
                say(app, "Couldn't open Android's installer. Tap Install again.")
            } finally {
                preparing = false
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private fun say(ctx: Context, text: String) = main.post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }

    /** Android's answers about the install. Not exported (the manifest): only Android, through this app's own PendingIntent, sends here. */
    class Result : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) return
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val outcome = ShizukuNext.outcome(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            if (outcome == ShizukuNext.Outcome.Ask && !ask(context, intent)) {
                say(context, "Android's installer didn't open. Tap Install again.")
            }
            if (outcome != ShizukuNext.Outcome.Ask) session = -1
            // A broken APK goes too: its Download row is then to do again, rather than Install failing the same way each tap.
            if (!ShizukuNext.keepsDownload(outcome)) tidy(context)
            if (outcome is ShizukuNext.Outcome.Failed) say(context, ShizukuNext.failure(outcome))
            MainActivity.recheck()
        }

        /** Shows Android's own installer screen from its answer; false if there's none to show (only Android's, whatever the intent says). */
        private fun ask(context: Context, intent: Intent): Boolean {
            @Suppress("DEPRECATION") val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return false
            val by = ask.resolveActivity(context.packageManager)?.packageName ?: return false
            val system = runCatching { context.packageManager.getApplicationInfo(by, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
            if (system) context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return system
        }
    }
}
