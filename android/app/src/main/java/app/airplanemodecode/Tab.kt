package app.airplanemodecode

/** The terminals the app keeps, each with its own session: switching keeps them all alive ([Terminals]). */
internal enum class Tab(val title: String, val noun: String, val command: String) {
    Claude("Claude", "Claude Code", CLAUDE),
    Shell("Shell", "The shell", SHELL),
    /** Out of sight: Settings opens it only to answer Claude Code's question, or to see why it stopped ([RemoteSupervisor]). */
    Remote("Remote Control", "Remote Control", REMOTE),
}

// Claude Code can't verify who owns its default messaging-socket directory under proot (its
// uid reads as the kernel overflow uid), so it turns cross-session messaging off and warns.
// An explicit socket path (one per process, like its default) skips that check.
// --settings adds the hooks that turn Claude's notifications into phone notifications
// (assets/app-settings.json), without touching the user's own settings files.
private const val CLAUDE =
    "mkdir -p -m 700 /tmp/cc-socks && exec /root/.local/bin/claude --messaging-socket-path /tmp/cc-socks/\$\$.sock " +
        "--settings /usr/local/libexec/app-settings.json --append-system-prompt \"\$(cat /usr/local/libexec/app-brief.md)\""

// Not a login shell: Alpine's /etc/profile would reset PATH and drop the sandbox's tools.
// $SHELL is bash once installed, busybox sh before that — so a shell works for recovery too.
private const val SHELL = "exec \$SHELL"

// Sessions the Claude app starts get the Claude tab's brief, with what the add-ons that are on tell Claude, as
// SessionStart context (assets/app-remote-settings.json): `claude remote-control` has no flag for a system prompt.
// Their commands come with the sandbox, as in any tab. Not the notification hooks: the Claude app notifies for them.
private const val REMOTE = "exec /root/.local/bin/claude remote-control --settings /usr/local/libexec/app-remote-settings.json"
