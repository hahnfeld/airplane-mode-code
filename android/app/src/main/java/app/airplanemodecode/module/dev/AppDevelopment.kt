package app.airplanemodecode.module.dev

import android.content.Context
import app.airplanemodecode.Diagram
import app.airplanemodecode.R
import app.airplanemodecode.Sandbox
import app.airplanemodecode.Step
import app.airplanemodecode.module.Module
import java.io.File
import kotlin.concurrent.thread

/**
 * App Development: building Android apps and taking them apart, on the phone. Its checklist puts
 * the whole toolchain down: the device's Android libraries (so Termux's bionic tools run in
 * here, see android-bootstrap), Alpine's JDK, Termux's aapt2, d8 and apksigner, Google's android.jar
 * (android-sdk-install), and apktool and jadx (apk-tools-install). The helpers still install
 * whatever has gone missing when they're run.
 */
object AppDevelopment : Module {
    override val id = "dev"
    override val title = "App Development"
    override val blurb = "build Android apps and take them apart, with a JDK, aapt2, d8, apksigner, apktool and jadx"
    override val about = "Build and decompile apps. Uses about 700 MB."
    override val icon = R.drawable.ic_app_development
    // The phone's libraries into the sandbox, then the tools that build apps, then those that take them apart.
    override val diagram = Diagram(listOf(R.drawable.ic_phone, R.drawable.ic_terminal, R.drawable.ic_app_development, R.drawable.ic_package), listOf(0, 1, 2))
    override val requests = setOf("stage-request")

    // Measured on the Android 15 emulator: the JDK 262 MB, Termux's tools 57, android.jar 26, jadx 75,
    // apktool 15; the device's libraries 259.
    /** Said on the first row, before the one Download tap that starts all three; the others just say it goes on. */
    private const val FIRST = "Copies about 260 MB from this phone, then downloads about 450 MB. Use Wi-Fi and keep the app open."
    private const val DOWNLOADING = "Downloading. Keep the app open."
    private const val TERMUX = "/data/data/com.termux/files/usr"

    // Termux's tools go after Alpine's own dirs, never before. Termux ships bionic coreutils (sort,
    // head, cut, java, …) that need libandroid-selinux.so and the linker treatment; if they shadowed
    // Alpine's musl builds, ordinary commands — even the ones inside these helpers (termux-install
    // uses `sort -u`) — would die with "library not found". So Alpine wins for anything it has, and
    // Termux only supplies what Alpine lacks (aapt2, d8, apksigner).
    override val path = listOf("$TERMUX/bin", "/usr/lib/jvm/default-jvm/bin")

    override val prelude = buildString {
        append("export TERMUX_PREFIX=$TERMUX; ")
        append("export ANDROID_HOME=/root/android-sdk ANDROID_SDK_ROOT=/root/android-sdk; ")
        // A JVM under proot trips over three things by default: it maps a shared class-data
        // archive at a fixed address, writes perf data into /tmp/hsperfdata, and sizes its
        // heap from the device's total RAM rather than what this process may actually get.
        // -Xshare:off      : the CDS archive maps at a fixed address proot won't honour
        // -UsePerfData     : hsperfdata needs working shared memory
        // UseSerialGC      : G1 reserves large regions up front and fails under proot
        // CompressedClassSpaceSize: the default 1 GB reservation is refused
        // -Xmx512m         : the JVM sizes the heap from total RAM, then can't reserve it
        append("export JAVA_TOOL_OPTIONS=\"-XX:-UsePerfData -Xshare:off -XX:+UseSerialGC ")
        append("-XX:CompressedClassSpaceSize=64m -Xms16m -Xmx512m -Djava.io.tmpdir=/tmp\"; ")
        // Alpine's JVM, not Termux's: a musl-native HotSpot that JITs, rather than an Android
        // binary that can't find its loader in here.
        append("export JAVA_HOME=/usr/lib/jvm/default-jvm; ")
    }

    /** Set once [stageFullRuntime] has copied every bionic library (Termux's tools need them all). */
    private fun fullRuntimeMarker(sandbox: Sandbox) = File(sandbox.androidLib64, ".full")

    /** What android-sdk-install puts down, by the file each piece is known by. */
    private fun sdk(sandbox: Sandbox) = listOf(
        File(sandbox.rootfs, "usr/lib/jvm/default-jvm/bin/javac"),
        termuxTool(sandbox, "aapt2"),
        termuxTool(sandbox, "d8"),
        termuxTool(sandbox, "apksigner"),
        File(sandbox.home, "android-sdk/platforms/android-35/android.jar"),
    )

    /** Termux's tool [name], in the sandbox's copy of Termux's prefix. */
    private fun termuxTool(sandbox: Sandbox, name: String) = File(sandbox.rootfs, "${TERMUX.removePrefix("/")}/bin/$name")

    /** What apk-tools-install puts down. */
    private fun apkTools(sandbox: Sandbox) = listOf(
        File(sandbox.rootfs, "usr/local/lib/apktool.jar"),
        File(sandbox.rootfs, "usr/local/jadx/bin/jadx"),
    )

    private fun pieces(sandbox: Sandbox) = listOf(fullRuntimeMarker(sandbox)) + sdk(sandbox) + apkTools(sandbox)

    override val summary = "Claude can now build Android apps and take APKs apart.\n" +
        "To try it, tap Restart Claude, then ask Claude to build a small app."

    // The phone's libraries are copied, not downloaded (Termux's tools need them), but nothing starts before the user
    // says so: the one Download tap, on the first row, covers all three. The scripts' lines show as plain words (Progress).
    override fun steps(ctx: Context, sandbox: Sandbox) = listOf(
        Step.work("Copy the phone's libraries", FIRST, download = true,
            done = { fullRuntimeMarker(sandbox).exists() }) { stageFullRuntime(sandbox) },
        Step.work("Install the build tools", DOWNLOADING, download = true, progress = Progress::of,
            done = { sdk(sandbox).all { it.exists() } }) { sandbox.run("android-sdk-install", log = it) },
        Step.work("Install apktool and jadx", DOWNLOADING, download = true, progress = Progress::of,
            done = { apkTools(sandbox).all { it.exists() } }) { sandbox.run("apk-tools-install", log = it) },
    )

    /**
     * Copies the device's whole bionic library set into the sandbox (the base copies only what nested
     * proot needs). Only the app can read them, so android-bootstrap asks for it ([onRequest]).
     */
    @Synchronized   // android-bootstrap's asks and the install can overlap: copy once
    private fun stageFullRuntime(sandbox: Sandbox) {
        if (fullRuntimeMarker(sandbox).exists()) return
        sandbox.stageAndroidLibs { true }
        fullRuntimeMarker(sandbox).createNewFile()
    }

    /** android-bootstrap's ask for the full set of Android libraries; it waits for stage-done, which says why if they couldn't be copied. */
    override fun onRequest(ctx: Context, name: String, text: String) {
        val sandbox = Sandbox(ctx.applicationContext)
        thread(name = "dev-stage-libraries") {
            val failed = runCatching { stageFullRuntime(sandbox) }.exceptionOrNull()
            File(sandbox.home, ".app-requests/stage-done").writeText(failed?.let { "the app couldn't copy them: ${it.message ?: it}" }.orEmpty())
        }
    }

    override fun downloads(sandbox: Sandbox) =
        if (pieces(sandbox).any { it.exists() }) "its tools (the JDK, the Android build tools, apktool and jadx) and the copied phone libraries, about 700 MB in all" else null

    override fun deleteDownloads(ctx: Context, sandbox: Sandbox, log: (String) -> Unit) {
        val packages = listOf("openjdk17-jdk", "openjdk17-jre-headless", "dpkg", "patchelf")
            .filter { "P:$it" in sandbox.installedPackages }
        if (packages.isNotEmpty()) sandbox.run("/sbin/apk del ${packages.joinToString(" ")}", asRoot = true, log = log)
        log("deleting the Android tools and libraries…")
        sandbox.deleteTree(File(sandbox.rootfs, "data/data/com.termux"))
        sandbox.deleteTree(File(sandbox.home, "android-sdk"))
        sandbox.deleteTree(File(sandbox.rootfs, "usr/local/jadx"))
        File(sandbox.rootfs, "usr/local/lib/apktool.jar").delete()
        // What its installers download on the way (an interrupted run leaves them).
        sandbox.tmp.listFiles { f -> f.name.startsWith("termux-") || f.name.startsWith("platform") || f.name.startsWith("jadx.zip") }
            ?.forEach { sandbox.deleteTree(it) }
        // Then back to what the base needs: the few libraries nested proot (sudo, apk) uses.
        sandbox.deleteTree(sandbox.androidLib64)
        sandbox.stageAndroidRuntime()
    }
}
