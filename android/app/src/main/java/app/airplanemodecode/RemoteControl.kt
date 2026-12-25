package app.airplanemodecode

/**
 * What the app makes of `claude remote-control` stopping (⋮ → Settings → Remote Control): why, in the user's words, and
 * when to try again. Plain logic, apart from Android, so it's tested on the build machine (RemoteControlTest); the
 * running of it is MainActivity's ([MainActivity.ensureRemote]).
 */
internal object RemoteControl {

    /**
     * Why it stopped. [summary] is what Settings says in place of the row's description; [retries] whether a timer tries
     * it again, or only the user's return to the app (or a tap on the row) and, if offline, the network coming back.
     */
    enum class Failure(val summary: String?, val retries: Boolean) {
        /** Not logged in, or not with a claude.ai plan that has Remote Control. Nothing changes that by itself. */
        Account("Log in with a Claude plan: type /login in the Claude tab", retries = false),
        /** Turned off by the user's organization. */
        Policy("Turned off by your organization", retries = false),
        /** The user answered no to "Enable Remote Control?": the switch goes off, so there's nothing to say. */
        Declined(null, retries = false),
        /** The phone has no working internet: tried again once it has (and now and then, in case that goes unnoticed). */
        Offline("Offline: starts again when the phone is back online", retries = true),
        /** Anything else: what it said is in its tab. */
        Other("Stopped: tap to see why. Trying again soon", retries = true),
    }

    // Claude Code's own words (2.1), lower-cased: enough of each to know it by.
    private val account = listOf(
        "must be logged in to use remote control", "only available with claude.ai subscriptions", "requires a claude.ai subscription",
        "requires claude.ai subscription auth", "requires a full-scope login token", "isn't enabled for this account",
        "needs a claude.ai login", "not available with that sign-in", "remote control eligibility",
    )
    private val policy = listOf("disabled by your organization's policy", "turned off by your organization's policy")
    private const val ASKED = "enable remote control? (y/n)"

    /**
     * Why it stopped, from what was on its screen ([screen]), how it exited ([status]: 0 when it says no more) and
     * whether the phone had a working internet connection then ([online]).
     */
    fun classify(screen: String, status: Int, online: Boolean): Failure {
        // What it said as it stopped: a warning from earlier in a long run isn't why.
        val text = lastLines(screen, 12).lowercase()
        return when {
            account.any { it in text } -> Failure.Account
            policy.any { it in text } -> Failure.Policy
            // It exits 0 straight after the question when the answer isn't yes; asked and answered, it doesn't come up again.
            status == 0 && ASKED in lastLines(screen, 3).lowercase() -> Failure.Declined
            !online -> Failure.Offline
            else -> Failure.Other
        }
    }

    /**
     * Whether Claude Code's global config ([claudeJson], /root/.claude.json) records the one-time yes to "Enable Remote
     * Control?" (`remoteDialogSeen`, which it sets when answered y). Unreadable or missing: not yet.
     */
    fun consented(claudeJson: String?): Boolean =
        runCatching { org.json.JSONObject(claudeJson ?: return false).optBoolean("remoteDialogSeen", false) }.getOrDefault(false)

    /** How long before trying again after [failure], the [tries]th in a row (from 0); null for no timer at all. */
    fun retryDelay(failure: Failure, tries: Int): Long? = when (failure) {
        Failure.Offline -> MAX_RETRY_MS / 3   // the network coming back is the real signal; this is in case it's missed
        Failure.Other -> minOf(RETRY_MS shl tries.coerceIn(0, 6), MAX_RETRY_MS)
        else -> null
    }

    /** Whether it's waiting on a question (whether to enable it, or trust the folder) in its last lines on [screen]. */
    fun asking(screen: String) = Regex("""\(y/n\)|\[y/N]""", RegexOption.IGNORE_CASE).containsMatchIn(lastLines(screen, 3))

    /** The last [n] lines of [screen] with anything on them. */
    fun lastLines(screen: String, n: Int) = screen.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeLast(n).joinToString("\n")

    const val RETRY_MS = 60_000L
    const val MAX_RETRY_MS = 30 * 60_000L
    /** A run this long was a working one: the next failure starts the waits over. */
    const val RAN_MS = 5 * 60_000L
}
