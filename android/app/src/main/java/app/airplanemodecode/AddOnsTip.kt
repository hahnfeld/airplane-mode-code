package app.airplanemodecode

/**
 * How a first-time user finds the add-ons, which otherwise live only in ⋮ → Settings → Add-ons: until Settings has
 * been opened once, a tip above the key row says where they are ([shows]), once Claude Code's own first run is over
 * ([onboarded]): before that, the room it takes would push Claude Code's welcome screen off the top. Plain logic, apart from Android, so it's tested on the build machine (AddOnsTipTest).
 */
internal object AddOnsTip {
    /** The tip's card: a title, and where to go. A tap opens Settings at Add-ons. */
    const val TITLE = "Try the add-ons"
    const val BODY = "Claude can use apps, build apps and work offline. Tap ⋮, then Settings."

    /** Set the first time Settings opens, from anywhere: then the tip is never shown again. */
    const val SEEN = "addOnsSeen"

    /**
     * Whether the tip shows: while a terminal shows ([terminal]: setup is done), no checklist covers it, Settings has never
     * been opened ([seen]), and Claude Code's first run is over ([onboarded]).
     */
    fun shows(terminal: Boolean, checklist: Boolean, seen: Boolean, onboarded: Boolean) = terminal && !checklist && !seen && onboarded

    /** Whether Claude Code's global config ([claudeJson], /root/.claude.json) records its first run (theme, sign-in) as done. Read only. */
    fun onboarded(claudeJson: String?): Boolean =
        runCatching { org.json.JSONObject(claudeJson ?: return false).optBoolean("hasCompletedOnboarding", false) }.getOrDefault(false)
}
