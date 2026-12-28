package app.airplanemodecode.module.dev

/**
 * App Development's install scripts (android-sdk-install, apk-tools-install, and termux-install and android-bootstrap
 * under them) print for a terminal, and Claude runs them too, so they stay as they are. Its checklist rows show these
 * plain words instead ([Step.progress][app.airplanemodecode.Step]): a phrase for a line worth one, null to keep the last.
 * The raw lines stay under Details. Plain logic, so it's tested on the build machine (DevProgressTest).
 */
internal object Progress {
    private val APK = Regex("""^\((\d+)/(\d+)\) Installing """)
    /** busybox wget's progress bar: "platform.zip  45% |*****     | 27.0M  0:00:05 ETA". */
    private val WGET = Regex("""^\S+\s+(\d{1,3})%\s*\|""")
    private val FETCHING = Regex("""^fetching (\S+)$""")
    private val TERMUX_ADDED = Regex("""^\+ (\S+)$""")

    fun of(line: String): String? {
        APK.find(line)?.let { return "Installing packages: ${it.groupValues[1]} of ${it.groupValues[2]}" }
        WGET.find(line)?.let { return "Downloading android.jar from Google: ${it.groupValues[1]}%" }
        FETCHING.find(line)?.let { return "Downloading ${it.groupValues[1]}…" }
        TERMUX_ADDED.find(line)?.let { return "Installed ${it.groupValues[1]}" }
        return when {
            line.startsWith("==> JDK") || line.startsWith("==> installing Alpine's JDK") -> "Installing Java…"
            line.startsWith("==> aapt2") -> "Getting aapt2…"
            line.startsWith("==> d8 and apksigner") -> "Getting d8 and apksigner…"
            line.startsWith("==> android.jar") -> "Getting android.jar from Google…"
            line.startsWith("==> making Android binaries") -> "Setting up the Android tools…"
            line.startsWith("==> apktool") -> "Getting apktool…"
            line.startsWith("==> jadx") -> "Getting jadx…"
            line.startsWith("==> JVM check") -> "Checking that Java works…"
            line.startsWith("fetching package index") -> "Getting the Termux package list…"
            line.startsWith("installing ") && "package(s)" in line -> "Installing Termux packages…"
            line.startsWith("asking the app to copy") -> "Copying the phone's libraries…"
            else -> null
        }
    }
}
