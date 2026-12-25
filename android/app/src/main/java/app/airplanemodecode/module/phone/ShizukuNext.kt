package app.airplanemodecode.module.phone

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Shizuku-Next (github.com/rushiranpise/Shizuku-Next), the Shizuku that Phone Use gets for the user: where it comes
 * from, how a download is known to be it, and what Android's answers about installing it mean. Any Shizuku works the
 * same (ShizukuBridge): the forks keep Shizuku's package name, permission and API, which is also why only one of them
 * can be on a phone. Plain logic, apart from Android, so it's tested on the build machine (ShizukuNextTest).
 */
internal object ShizukuNext {
    const val NAME = "Shizuku-Next"
    /** Shizuku's own package, which its forks keep. */
    const val PACKAGE = "moe.shizuku.privileged.api"
    /** Its newest release's APK: every release names it the same. */
    const val APK = "https://github.com/rushiranpise/Shizuku-Next/releases/latest/download/shizuku-next.apk"
    /** Its newest release, for the user to get it themselves if the app can't. */
    const val RELEASES = "https://github.com/rushiranpise/Shizuku-Next/releases/latest"
    /** The SHA-256 of its signing certificate (CN=Shizuku Next, as of 14.0.47-next). */
    const val CERT_SHA256 = "06360bb800d1a117c3a22c91a58e638bcd37281cb4d644fcfac5d7238c654293"
    /** Enabled while its Start on boot is on (ShizukuSettings.updateBootReceiver): the only outward sign of that setting. */
    const val BOOT_RECEIVER = "moe.shizuku.manager.receiver.BootCompleteReceiver"
    /** More than this isn't Shizuku-Next (about 8 MB): a download that runs on is stopped. */
    const val MAX_BYTES = 64L shl 20

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Whether an app is Shizuku-Next, from its signing certificates as Android reports them: [current] (each one's
     * encoded bytes) and, if its key was ever rotated (APK Signature Scheme v3), the [history] of keys it came from.
     * Its own key now, or a key that one it had rotated to: then the history names its key, as Android trusts it.
     */
    fun isNext(current: List<ByteArray>, history: List<ByteArray> = emptyList()) =
        current.isNotEmpty() && (current.all { sha256(it) == CERT_SHA256 } || current.size == 1 && history.any { sha256(it) == CERT_SHA256 })

    /** Why a downloaded APK, package [pkg] signed with [current] (and [history]), won't be kept; null if it's Shizuku-Next. */
    fun refuse(pkg: String?, current: List<ByteArray>, history: List<ByteArray> = emptyList()): String? = when {
        pkg == null -> "not an app: cut short?"
        pkg != PACKAGE -> "it's $pkg"
        !isNext(current, history) -> "signed by someone else"
        else -> null
    }

    /**
     * Copies a download from [input] to [out], [total] bytes long if that's known (negative if not), saying how far it
     * is through [log] each megabyte. Fails on more than [MAX_BYTES], or on fewer bytes than [total].
     */
    fun copy(input: InputStream, out: OutputStream, total: Long, log: (String) -> Unit) {
        val tooBig = "The download is too large to be $NAME. Get it with the link below."
        if (total > MAX_BYTES) error(tooBig)
        val buffer = ByteArray(1 shl 16)
        var done = 0L
        var shown = -1L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            done += n
            if (done > MAX_BYTES) error(tooBig)
            out.write(buffer, 0, n)
            if (done / 1_000_000 != shown) { shown = done / 1_000_000; log("Downloading $NAME: ${progress(done, total)}") }
        }
        if (total > 0 && done != total) error("The download stopped part way. Tap Retry.")
    }

    /** "3 of 8 MB" for [done] bytes of [total] (or "3 MB" if the size isn't known); megabytes as Android counts them, by 1000s. */
    fun progress(done: Long, total: Long): String {
        fun mb(n: Long) = (n + 500_000) / 1_000_000
        return if (total > 0) "${mb(done)} of ${mb(total)} MB" else "${mb(done)} MB"
    }

    /** What an answer from Android's installer (PackageInstaller's status code, and its message) means. */
    sealed interface Outcome {
        /** It wants the user's yes: show its screen. */
        object Ask : Outcome
        object Installed : Outcome
        /** The user said no, or closed it. */
        object Cancelled : Outcome
        class Failed(val why: String, val status: Int) : Outcome
    }

    /** PackageInstaller's STATUS_FAILURE_INVALID (a broken APK) and STATUS_FAILURE_CONFLICT (another app is in the way). */
    const val INVALID = 4
    const val CONFLICT = 5

    /**
     * Whether Shizuku's package, already on the phone though no Shizuku answers here ([present]: in a work profile, or
     * Shizuku-Next's stub left by its stealth mode), stands in the way: unless it's Shizuku-Next ([isNext]), whose copy
     * Android would just install for this user too.
     */
    fun blocks(present: Boolean, isNext: Boolean) = present && !isNext

    /** A kept download older than this (30 days) is fetched again, rather than installing a release long since replaced. */
    const val STALE_MS = 30L * 24 * 60 * 60 * 1000

    /** What to tell the user when Android didn't install it: a conflict is something only they can clear. */
    fun failure(outcome: Outcome.Failed): String = if (outcome.status == CONFLICT)
        "Another Shizuku is still on the phone (in a work profile, a leftover, or \"Shizuku-Next Stub\"). Uninstall it, then tap Install again."
    else "Android didn't install $NAME (${outcome.why}). Tap Install again, or use the link."

    /**
     * Whether the checked download stays after [outcome]: until it's installed, unless Android found it broken (then
     * it's downloaded afresh). A conflict (another Shizuku in the way: in a work profile, left over, a stealth stub), no
     * room, or the user closing Android's screen wouldn't change with a new download, so it's kept for Install again.
     */
    fun keepsDownload(outcome: Outcome) = outcome !is Outcome.Installed && !(outcome is Outcome.Failed && outcome.status == INVALID)

    // PackageInstaller's codes, which Android keeps: STATUS_PENDING_USER_ACTION -1, STATUS_SUCCESS 0, STATUS_FAILURE_ABORTED 3.
    fun outcome(status: Int, message: String?): Outcome = when (status) {
        -1 -> Outcome.Ask
        0 -> Outcome.Installed
        3 -> Outcome.Cancelled
        else -> Outcome.Failed(message?.takeIf { it.isNotBlank() } ?: "status $status", status)
    }

    /**
     * The secure setting enabled_accessibility_services ([existing]: colon-separated components, or "null" or empty when
     * there are none) with [component] added, every service the user has on staying on. Null if it's there already.
     */
    fun withService(existing: String?, component: String): String? {
        val on = existing.orEmpty().trim().takeIf { it != "null" }.orEmpty().split(':').filter { it.isNotBlank() }
        if (on.any { full(it).equals(full(component), ignoreCase = true) }) return null
        val list = (on + component).joinToString(":")
        // It goes into a shell command in single quotes: component names and colons only, nothing a shell reads otherwise.
        check(list.all { it.isLetterOrDigit() || it in "._/:\$" }) { "the accessibility list has something unexpected in it" }
        return list
    }

    /** A shell command's end: fine if it exited 0, otherwise a failure saying what it printed. */
    fun ran(code: Int, output: String) = check(code == 0) { "the command failed (exit $code): ${output.trim().take(200)}" }

    /** A component name in full: Android also writes pkg/.Class for pkg/pkg.Class. */
    private fun full(component: String): String {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "")
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else component
    }
}

/** What Phone Use's checklist ([PhoneUse.rows]) needs to know of the Shizuku app: [ShizukuBridge.state] on the phone, made up in tests. */
internal class ShizukuState(
    /** A Shizuku app (or Sui) is on the phone; asked afresh at each look. */
    val installed: () -> Boolean,
    /** A checked download of Shizuku-Next is waiting to be installed. */
    val downloaded: () -> Boolean,
    /** It's Shizuku-Next, or there's none yet (so it will be): as the list is made. */
    val next: Boolean,
    /** Its own name ("Sui" with no app; Shizuku-Next's if there's none yet), as the list is made. */
    val name: String,
    /** Its server answers. */
    val running: () -> Boolean,
    /** It has let this app in. */
    val permitted: () -> Boolean,
    /** It starts by itself after a restart (Shizuku-Next's Start on boot). */
    val startsOnBoot: () -> Boolean,
)
