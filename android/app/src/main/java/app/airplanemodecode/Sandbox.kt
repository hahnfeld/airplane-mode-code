package app.airplanemodecode

import android.content.Context
import android.os.Environment
import android.system.Os
import android.system.OsConstants
import android.util.Base64
import app.airplanemodecode.module.Module
import app.airplanemodecode.module.Modules
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * The app's own little Linux sandbox.
 *
 * Everything lives under the app's private files dir, which on Android is a real filesystem the
 * app fully owns. The phone's shared storage is bound in at /sdcard once the user grants All files
 * access ([Access.files]).
 *
 *   files/                    (guest path inside the sandbox in parentheses)
 *     home/            $HOME (/root) — config, caches, the claude login credential, and Claude
 *                      Code itself (its native install: .local/bin/claude -> .local/share/claude)
 *     workspace/       the agent's cwd (/workspace)
 *     bin/             the helper scripts (/usr/local/bin)
 *     lib/             proot's libraries: libtalloc, libandroid-shmem (/usr/local/androidlib)
 *     libexec/         Claude's system-prompt brief and hooks, modules' files (/usr/local/libexec)
 *     lx/              the staged bionic linker64 (/usr/local/androidlibexec) — see [androidLibexec]
 *     tmp/             (/tmp)
 *     shm/             (/dev/shm)
 *     rootfs/          the Alpine tree that becomes /
 *
 * Apps can't execute binaries out of their own writable directories (from targetSdk 29), so proot
 * and its loader ship in the APK as native libraries (jniLibs: libproot.so, libproot-loader.so),
 * which Android unpacks where apps may run them ([nativeLib], /usr/local/applib inside). Everything
 * else runs through proot, which maps a guest's binaries rather than executing them.
 */
class Sandbox(private val ctx: Context) {

    val root: File get() = ctx.filesDir
    val home = File(root, "home")
    val workspace = File(root, "workspace")
    val bin = File(root, "bin")
    val lib = File(root, "lib")
    val libexec = File(root, "libexec")
    val rootfs = File(root, "rootfs")
    val tmp = File(root, "tmp")
    /** Shared memory (shm_open, JVMs): Android has no /dev/shm, and the sandbox's /dev is Android's. */
    private val shm = File(root, "shm")

    // Android/aarch64 (bionic) binaries — aapt2, d8, a nested proot — name /system/bin/linker64
    // as their ELF interpreter. That's a symlink into /apex, which proot can't resolve from the
    // app's SELinux domain, so the loader dead-ends: "cannot execute: required file not found".
    // The app itself, however, IS allowed to read those files (they're labelled system_linker_exec /
    // system_lib_file, readable by every app). So we copy the real linker and bionic .so files into
    // these dirs FROM THE ANDROID SIDE; nested proot runs through that linker explicitly, and
    // android-bootstrap rewrites Termux binaries to use it.
    val androidLib64 = File(rootfs, "usr/local/androidlib64")   // flat bionic .so set
    // The copied linker64 lives at a SHORT host path, bound in at /usr/local/androidlibexec.
    // Android 15 kernels with 16 KB page-size compat check whether a madvise() comes from the
    // linker by d_path()-ing its file into a small buffer, without checking for failure: a linker
    // path that doesn't fit (the old rootfs/usr/local/androidlibexec/linker64 was 74 chars)
    // dereferences ERR_PTR(-ENAMETOOLONG) and panics the whole device. Observed on the Android 15
    // emulator kernel 6.6.30-android15-8: `sudo` / `apk add` rebooted it.
    val androidLibexec = File(root, "lx")
    val shims = File(rootfs, "usr/local/shims")                  // agent-facing wrappers, first on PATH

    /**
     * What's bound into the sandbox, guest path to host dir: proot's -b arguments, their mount points
     * and [hostFile] all come from here, a bind inside another listed before it. Android's own dirs
     * are bound in at the same paths (not /linkerconfig: apps can't read it, so proot only warns).
     */
    private val binds: List<Pair<String, File>>
        get() = listOf(
            "/workspace" to workspace, "/root" to home, "/tmp" to tmp, "/usr/local/bin" to bin,
            // proot's own pieces have to be reachable from inside too, so `sudo` can re-enter
            "/usr/local/libexec" to libexec, "/usr/local/androidlib" to lib, "/usr/local/androidlibexec" to androidLibexec,
            APPLIB to nativeLib, "/dev/shm" to shm,
        ) + listOf("/system", "/apex", "/vendor", "/proc", "/dev", "/sys", "/system_ext", "/product").map { it to File(it) } +
            // The phone's shared storage, once the user has given the app All files access.
            listOfNotNull(("/sdcard" to Environment.getExternalStorageDirectory()).takeIf { Access.files() })

    /** Where Android unpacked the APK's native libraries, proot and its loader among them: the one place this app may exec from. */
    private val nativeLib get() = File(ctx.applicationInfo.nativeLibraryDir)

    /** The real file behind a path in the sandbox, through the same binds as the proot command line. */
    fun hostFile(guest: String): File {
        for ((path, dir) in binds) if (guest == path || guest.startsWith("$path/")) return File(dir, guest.removePrefix(path))
        return File(rootfs, guest)
    }

    private fun ensureLayout() {
        listOf(home, workspace, bin, lib, libexec, rootfs, tmp, shm).forEach { it.mkdirs() }
    }

    /**
     * Copies the bionic dynamic linker and the system .so files nested proot (sudo, apk) needs — a few
     * MB — into the rootfs, using ordinary file I/O from the app's own process: the one context that
     * can read them, since proot can't resolve /apex. Only copies what's missing. (App Development
     * copies the device's whole set, for Termux's tools.)
     */
    fun stageAndroidRuntime() {
        val linkerDst = File(androidLibexec, "linker64")
        if (linkerDst.canExecute() && NESTED_PROOT_LIBS.all { File(androidLib64, it).exists() }) return

        if (!linkerDst.canExecute()) {
            for (cand in listOf("/apex/com.android.runtime/bin/linker64", "/system/bin/linker64")) {
                if (runCatching { stage(File(cand), linkerDst, executable = true) }.isSuccess) break
            }
        }
        stageAndroidLibs { it in NESTED_PROOT_LIBS }
    }

    /** Copies the device's bionic .so files whose names pass [wanted] into [androidLib64], where missing. */
    fun stageAndroidLibs(wanted: (String) -> Boolean) {
        // cp by resolving symlinks so each name is a real file in one flat directory the linker
        // (and each lib's own rpath) can scan. Unreadable APEX partitions are simply skipped.
        val srcDirs = listOf(
            "/apex/com.android.runtime/lib64/bionic",
            "/apex/com.android.runtime/lib64",
            "/apex/com.android.art/lib64",
            "/apex/com.android.i18n/lib64",
            "/system/lib64"
        )
        for (d in srcDirs) {
            val files = runCatching {
                File(d).listFiles { f -> f.isFile && f.name.endsWith(".so") && wanted(f.name) }
            }.getOrNull() ?: continue
            for (so in files) {
                val dst = File(androidLib64, so.name)
                if (!dst.exists()) runCatching { stage(so, dst) }
            }
        }
    }

    /**
     * Copies [from] (symlinks resolved) to [to] through a temp file: a copy that's cut short never
     * leaves a truncated library that later runs would skip, and a running proot that has [to]
     * mapped keeps its old file.
     */
    private fun stage(from: File, to: File, executable: Boolean = false) =
        replace(to, executable) { out -> from.canonicalFile.inputStream().use { it.copyTo(out, 1 shl 16) } }

    /**
     * Writes [to] through a temp file of its own and renames it into place. A process that has the
     * old file open or mapped (a running proot, a script mid-run) keeps it, and two launches at once
     * never write the same temp file.
     */
    private fun replace(to: File, executable: Boolean, write: (java.io.OutputStream) -> Unit) {
        to.parentFile?.mkdirs()
        val part = File.createTempFile("tmp-${to.name}", ".part", to.parentFile)   // a prefix under 3 characters throws
        try {
            part.outputStream().use(write)
            part.setReadable(true, false)
            if (executable) part.setExecutable(true, false)
            check(part.renameTo(to)) { "could not install ${to.name}" }
        } finally {
            part.delete()   // gone already when the rename worked
        }
    }

    /**
     * Termux's proot is dynamically linked and shells out to a separate loader binary, so
     * proot alone dies before it does anything: it needs libtalloc.so.2 on the library path and
     * PROOT_LOADER pointing at the loader.
     */
    private val proot get() = File(nativeLib, PROOT)
    private val prootLoader get() = File(nativeLib, PROOT_LOADER)
    private val hasBash get() = File(rootfs, "bin/bash").exists()
    /** What [installBaseTools] puts down, as apk itself records it. */
    val hasBaseTools get() = installedPackages.containsAll(listOf("P:bash", "P:python3", "P:nodejs", "P:tzdata"))
    /** The packages apk has installed, as its database lists them: "P:bash", "P:python3", … */
    val installedPackages get() = runCatching {
        File(rootfs, "lib/apk/db/installed").useLines { lines -> lines.filter { it.startsWith("P:") }.toSet() }
    }.getOrDefault(emptySet())
    /** The base tools' telltale files, recorded or not. */
    private val hasBaseFiles get() = hasBash && listOf("usr/bin/python3", "usr/bin/node").all { File(rootfs, it).exists() }

    /**
     * Claude Code's native install, as `claude install` lays it out under $HOME: a symlink to the
     * current version (a guest path, so it doesn't resolve on the host side) plus the versions dir.
     * Claude Code updates itself in place there.
     */
    private val claudeLink get() = File(home, ".local/bin/claude")
    private val claudeVersions get() = File(home, ".local/share/claude")
    val hasClaude
        get() = Files.isSymbolicLink(claudeLink.toPath()) &&
            File(claudeVersions, "versions").list()?.isNotEmpty() == true

    fun env(): Map<String, String> {
        val path = listOf(bin.absolutePath, "/system/bin", "/system/xbin").joinToString(":")
        return mapOf(
            "HOME" to home.absolutePath,
            "PATH" to path,
            "TMPDIR" to tmp.absolutePath,
            "PWD" to workspace.absolutePath,
            "LANG" to "C.UTF-8",
            "TERM" to "xterm-256color",
            // proot's own requirements — without these it exits before tracing anything
            "PROOT_LOADER" to prootLoader.absolutePath,
            "PROOT_TMP_DIR" to tmp.absolutePath,
            "LD_LIBRARY_PATH" to lib.absolutePath
        )
    }

    /**
     * proot refuses to sanitize a binding whose target doesn't exist inside the rootfs, so the
     * mount points have to be created there first (/sdcard's too, before All files access).
     */
    private fun ensureMountPoints() {
        (binds.map { it.first } + "/sdcard").forEach { File(rootfs, it).mkdirs() }
    }

    /**
     * Alpine's minirootfs ships no /etc/resolv.conf, so nothing inside the sandbox can resolve a
     * hostname — every request dies as ETIMEDOUT. Write the device's current DNS servers in, and
     * refresh it on each launch since they change with the network.
     */
    private fun configureNetwork(host: String) {
        val servers = runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val net = cm.activeNetwork
            cm.getLinkProperties(net)?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()
        }.getOrDefault(emptyList())

        // Public resolvers as a fallback: a VPN or a restricted network can hide the real ones.
        val all = (servers + listOf("1.1.1.1", "8.8.8.8")).distinct().take(4)
        writeText(File(rootfs, "etc/resolv.conf"), all.joinToString("\n") { "nameserver $it" } + "\noptions timeout:2 attempts:2\n")
        // The sandbox's own name has to resolve too (Java's getLocalHost, for one, fails without it).
        writeText(File(rootfs, "etc/hostname"), "$host\n")
        val hosts = File(rootfs, "etc/hosts")
        writeText(hosts, hosts(readSandboxFile(hosts), host))
    }

    /**
     * The sandbox's hostname: the phone's name (Settings › About phone › Device name), so Remote
     * Control and the prompt say "Pixel-9" instead of Android's "localhost". An app can't set the
     * kernel's; proot reports this one instead (-k in [prootCommand]).
     */
    fun hostname(): String = hostname(
        runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull(),
        android.os.Build.MODEL.orEmpty(),
    )

    /**
     * Snapshots the device's system properties for the sandbox. The agent's `getprop` can't run
     * /system/bin/getprop through proot (this app's SELinux domain may exec it but not open it for
     * reading), but the app PROCESS can Runtime.exec it directly — the standard way apps read ro.*
     * props. Write the full output where the getprop shim reads it. Refreshed each launch so ro.*
     * and current values stay reasonably fresh.
     */
    private fun refreshSystemInfo() {
        runCatching {
            val p = ProcessBuilder("getprop").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText()
            p.waitFor()
            if (text.isNotBlank()) writeText(File(home, ".app-requests/getprop.txt"), text)
        }
    }

    /**
     * Alpine's minirootfs enables only the **main** repo. Add the matching stable **community**
     * repo, plus the rolling edge and testing repos as *tagged* repos: apk picks the highest
     * version across untagged repos, so untagged edge would silently replace the stable base. Tagged,
     * they're used only on request — `apk add wine@testing`, `apk add foo@edge`.
     * Refreshed each launch; the apk shim fetches indexes with --no-cache so no `apk update` needed.
     */
    private fun configureRepositories() {
        val branch = alpineBranch(readSandboxFile(File(rootfs, "etc/alpine-release"))?.takeIf { it.isNotBlank() } ?: "3.24.0")
        val mirror = "https://dl-cdn.alpinelinux.org/alpine"
        writeText(
            File(rootfs, "etc/apk/repositories"),
            buildString {
                append("$mirror/$branch/main\n")
                append("$mirror/$branch/community\n")
                append("@edge $mirror/edge/main\n")
                append("@edge $mirror/edge/community\n")
                append("@testing $mirror/edge/testing\n")
            }
        )
    }

    /**
     * The argv that runs [inner] (a /bin/sh command line) inside the Alpine rootfs under proot: the
     * rootfs becomes /, with the sandbox dirs bound in. Touches files and runs getprop, so call it
     * off the main thread.
     *
     * [asRoot] fakes uid 0 inside the rootfs, which apk needs to install packages. Claude must NOT
     * run that way: it refuses to skip permission checks while it thinks it is root, and exits 1.
     */
    fun prootCommand(inner: String, asRoot: Boolean = false): Array<String> {
        // proot runs from nativeLibraryDir; an installer that left native libraries packed leaves it missing.
        check(proot.canExecute() && prootLoader.canExecute()) { "proot is missing from the app's files: reinstall the app" }
        ensureLayout()
        installRuntime()
        writeHelpers()
        ensureMountPoints()
        val host = hostname()
        configureNetwork(host)
        configureRepositories()
        refreshSystemInfo()   // snapshot getprop for the sandbox's getprop shim
        // Stage the bionic linker + flat libs in from the app side (proot can't reach /apex here).
        // Idempotent and cheap once done; must happen before any Android binary is exec'd.
        stageAndroidRuntime()
        // Inside the rootfs the host's PATH and LD_LIBRARY_PATH are meaningless — they point at
        // Android's bionic world, and leaving them set makes musl binaries fail to find anything.
        // Claude Code wants a POSIX shell it can drive; busybox ash is a fallback, real bash is
        // what it asks for. SHELL has to name one that exists or the Bash tool refuses to run.
        val shell = if (hasBash) "/bin/bash" else "/bin/sh"
        val modules = Modules.enabled(ctx)
        val prelude = buildString {
            // /usr/local/shims is first so agent-facing wrappers (proot, getprop) win over any real
            // binary of the same name. Alpine's own dirs come before any a module adds (App
            // Development's Termux tools), and Android's /system/bin last.
            append("export PATH=/usr/local/shims:/usr/local/bin:/root/.npm-global/bin:/root/.local/bin:")
            append("/usr/bin:/bin:/usr/sbin:/sbin:")
            modules.flatMap { it.path }.forEach { append("$it:") }
            append("/system/bin:/system/xbin; ")
            modules.forEach { append(it.prelude) }
            append("unset LD_LIBRARY_PATH; export HOME=/root TMPDIR=/tmp SHELL=$shell; ")
            // npm -g and pip both want to write to system dirs, which the unprivileged agent
            // can't touch. Point them at the home directory instead so installs just work.
            append("export NPM_CONFIG_PREFIX=/root/.npm-global; ")
            append("export PIP_USER=1 PIP_BREAK_SYSTEM_PACKAGES=1 PIP_DISABLE_PIP_VERSION_CHECK=1; ")
            append("export PYTHONUSERBASE=/root/.local; ")
            // Nothing in here can open a browser; xdg-open hands the URL to the app (OAuth login).
            append("export BROWSER=xdg-open; ")
            // No telemetry, error reports or update check; the app runs `claude update` once a day
            // instead ([updateClaude]). Not CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC, though it
            // starts ~2 s faster: it turns off feature flags, and with them /remote-control.
            // Same as the iOS app.
            append("export DISABLE_TELEMETRY=1 DISABLE_ERROR_REPORTING=1 DISABLE_AUTOUPDATER=1; ")
            // The phone's time zone (tzdata has the rules), so clocks in here read local time.
            timeZone()?.let { append("export TZ=$it; ") }
        }
        return listOfNotNull(
            proot.absolutePath,
            // SELinux denies hard links in app storage; proot emulates them with symlinks (as
            // Termux's proot-distro does). apk commits its database through one, git and npm use them.
            "--link2symlink",
            if (asRoot) "-0" else null,
            Os.uname().let { "--kernel-release=" + kernelRelease(it.sysname, host, it.release, it.version, it.machine) },
            "-r", rootfs.absolutePath,
            *binds.flatMap { (guest, host) -> listOf("-b", "${host.absolutePath}:$guest") }.toTypedArray(),
            "-w", "/workspace",
            "/bin/sh", "-c", prelude + inner
        ).toTypedArray()
    }

    /** The phone's time zone as an IANA name (America/Los_Angeles), if it is one. */
    private fun timeZone() = java.util.TimeZone.getDefault().id.takeIf { it.matches(Regex("[A-Za-z0-9_+-]+(/[A-Za-z0-9_+-]+)*")) }

    /** Starts [inner] in the sandbox as a plain (non-terminal) process; its [output] has proot's own errors too. */
    private fun spawn(inner: String, asRoot: Boolean = false, output: ProcessBuilder.Redirect = ProcessBuilder.Redirect.PIPE): Process {
        val pb = ProcessBuilder(*prootCommand(inner, asRoot)).directory(workspace).redirectErrorStream(true).redirectOutput(output)
        pb.environment().putAll(env())
        return pb.start()
    }

    /**
     * Installs the sandbox's helper commands from assets/helpers/ — sudo, the apk shim, xdg-open and
     * friends (each script documents itself). bin/ is /usr/local/bin; shims/ is first on PATH, for
     * wrappers that must shadow a real binary (proot, getprop). Plus Claude's notification hooks, a
     * linker config for the staged bionic linker (see assets/linkerconfig/ld.config.txt), and
     * Claude's system-prompt brief ([writeBrief]).
     *
     * Then each module's files (assets/modules/<id>/bin, libexec) while it's on; while it's off they're
     * removed, so Claude finds none of its commands.
     *
     * All of it is writable from inside (bound in), so each session starts from the APK's copies, and
     * an app update's fixes reach existing installs.
     */
    private fun writeHelpers() {
        copyAsset("app-settings.json", File(libexec, "app-settings.json"))
        copyAsset("app-remote-settings.json", File(libexec, "app-remote-settings.json"))
        copyAsset("app-notify", File(libexec, "app-notify"), executable = true)
        copyAsset("linkerconfig/ld.config.txt", File(rootfs, "linkerconfig/ld.config.txt"))
        for ((dir, target) in listOf("bin" to bin, "shims" to shims)) {
            for (name in ctx.assets.list("helpers/$dir").orEmpty()) {
                copyAsset("helpers/$dir/$name", File(target, name), executable = true)
            }
        }
        val on = Modules.enabled(ctx)
        for (module in Modules.all) {
            for ((dir, target) in listOf("bin" to bin, "libexec" to libexec)) {
                for (name in ctx.assets.list("modules/${module.id}/$dir").orEmpty()) {
                    val file = File(target, name)
                    if (module in on) copyAsset("modules/${module.id}/$dir/$name", file, executable = dir == "bin")
                    else file.delete()
                }
            }
        }
        writeBrief(on)
    }

    /**
     * Claude's brief (--append-system-prompt): the base text, a line naming the modules and where
     * they're turned on, and what each module that's on adds (assets/modules/<id>/brief.md).
     */
    private fun writeBrief(on: List<Module>) {
        fun asset(name: String) = ctx.assets.open(name).use { it.readBytes().decodeToString() }.trimEnd()
        val brief = buildString {
            append(asset("brief.md")).append('\n')
            append("- Airplane Mode Code's add-ons, which the user turns on in its ⋮ → Settings → Add-ons: ")
            append(Modules.all.joinToString("; ") { "${it.title} (${if (it in on) "on" else "off"}): ${it.blurb}" })
            append(". One that's off has none of its commands here.\n")
            on.forEach { append(asset("modules/${it.id}/brief.md")).append('\n') }
            // Only while Android's limit is on, and only what it is: how to work is Claude's own call.
            if (ProcessGuard.Limit.on(ctx)) append(LIMIT_BRIEF).append('\n')
            append(Access.brief(Access.files(), Access.localNetwork(ctx)))
        }
        replace(File(libexec, "app-brief.md"), executable = false) { it.write(brief.toByteArray()) }
    }

    private fun copyAsset(name: String, to: File, executable: Boolean = false) =
        replace(to, executable) { out -> ctx.assets.open(name).use { it.copyTo(out, 1 shl 16) } }

    /** Into a dir the sandbox can write: through [replace], so a link planted at [to] is replaced, not followed. */
    private fun writeText(to: File, text: String) = replace(to, executable = false) { it.write(text.toByteArray()) }

    /**
     * Claude Code's own update check is off (the prelude), so the app updates it: once a day, a minute
     * after Claude starts, as a sandbox process of its own, outside the Claude tab, which neither waits
     * for it nor ends it. Call off the main thread.
     */
    fun updateClaude() {
        val stamp = File(home, ".cache/app-update")
        if (System.currentTimeMillis() - stamp.lastModified() < DAY_MS) return
        writeText(stamp, "")
        // Its output goes to the log; proot's own, which nothing reads, to /dev/null.
        val quiet = ProcessBuilder.Redirect.to(File("/dev/null"))
        runCatching { spawn("sleep 60; exec /root/.local/bin/claude update </dev/null >/root/.cache/app-update.log 2>&1", output = quiet) }
    }

    // ---------------- setup: run off the main thread, report through [log] ----------------

    private val bootstrapStamp get() = File(root, ".bootstrap-v1")

    /** Whether the bundled Alpine rootfs has been unpacked ([bootstrap]). */
    val isUnpacked get() = bootstrapStamp.exists()

    /** Everything Claude Code needs before it can start: runtime, Claude Code itself, base tools. */
    val ready get() = isUnpacked && hasClaude && hasBaseTools

    /**
     * Unpacks the Alpine rootfs that ships inside the APK, once. (proot's libraries and the helpers
     * are copied out at every launch, by [prootCommand].) Claude Code itself is deliberately not
     * bundled — see [installClaude]. The stamp is written last, so a rootfs unpack that was
     * interrupted starts over next time.
     */
    fun bootstrap(log: (String) -> Unit) {
        ensureLayout()
        if (bootstrapStamp.exists()) return
        log("unpacking Alpine rootfs…")
        deleteTree(rootfs)
        ctx.assets.open("rootfs.tgz").use { raw ->
            GZIPInputStream(BufferedInputStream(raw)).use { extractTar(it, into = rootfs) }
        }
        bootstrapStamp.writeText("1")
    }

    /**
     * Copies proot's libraries out of the APK (see [replace]) at every launch, for the same reason as
     * [writeHelpers]. proot itself runs from [nativeLib].
     */
    private fun installRuntime() {
        copyAsset("libtalloc.so.2", File(lib, "libtalloc.so.2"))
        copyAsset("libandroid-shmem.so", File(lib, "libandroid-shmem.so"))
    }

    /**
     * Back to a fresh install: the rootfs (and everything installed into it), the staged Android
     * runtime and Claude Code's binaries. The login and settings (home/) and the user's files
     * (workspace/) stay.
     */
    fun reset() {
        bootstrapStamp.delete()
        claudeLink.delete()
        deleteTree(claudeVersions)
        deleteTree(androidLibexec)
        deleteTree(rootfs)
    }

    /**
     * Installs the latest Claude Code. The official linux-arm64-musl build of npm's current release
     * is downloaded — what `npm install` would fetch on a laptop — and checked against the sha512 npm
     * publishes for it, then its own `claude install` sets up the native install in $HOME. From
     * there the app keeps it up to date ([updateClaude]).
     */
    fun installClaude(log: (String) -> Unit) {
        val meta = org.json.JSONObject(open(NPM_LATEST).inputStream.use { it.readBytes() }.decodeToString())
        val version = meta.getString("version")
        val dist = meta.getJSONObject("dist")
        val expected = dist.getString("integrity").removePrefix("sha512-")
        val download = open(dist.getString("tarball"))
        val size = download.contentLengthLong   // -1 when the server doesn't say
        log("downloading Claude Code $version" + if (size > 0) " (${size shr 20} MB)…" else "…")
        val installer = File(tmp, "claude-installer")
        installer.delete()
        try {
            val sha512 = MessageDigest.getInstance("SHA-512")
            DigestInputStream(BufferedInputStream(progress(download.inputStream, size, log), 1 shl 16), sha512).use { hashed ->
                val gz = GZIPInputStream(hashed, 1 shl 16)
                extractTar(gz, onlyEntry = "package/claude") { entry ->
                    installer.outputStream().use { entry.copyTo(it, 1 shl 16) }
                }
                // Read to the very end, so every byte is hashed and gzip checks its CRC trailer.
                gz.drain()
                hashed.drain()
            }
            val got = Base64.encodeToString(sha512.digest(), Base64.NO_WRAP)
            check(got == expected) { "download failed verification (sha512 mismatch)" }
            check(installer.length() > 0) { "archive did not contain package/claude" }
            installer.setExecutable(true, false)
            log("installing…")
            run("/tmp/claude-installer install latest", log = log)
        } finally {
            installer.delete()
        }
        check(hasClaude) { "claude install did not complete" }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 30_000
        readTimeout = 60_000
    }

    /** [input], saying how much of the download has come every 25 MB: "50 MB of 172". */
    private fun progress(input: InputStream, size: Long, log: (String) -> Unit) = object : FilterInputStream(input) {
        var total = 0L
        var next = PROGRESS_STEP
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { n ->
            if (n > 0) total += n
            if (total >= next) { log("  ${total shr 20} MB" + if (size > 0) " of ${size shr 20}" else ""); next += PROGRESS_STEP }
        }
    }

    /**
     * Alpine's minirootfs has no bash, and Claude Code's Bash tool wants a real shell. Pull one
     * in with the tools it reaches for constantly, plus Python and Node; anything else the agent
     * can `apk add` itself.
     */
    fun installBaseTools(log: (String) -> Unit) {
        val packages = "bash coreutils findutils grep sed git ripgrep less curl python3 py3-pip nodejs npm " +
            "openssh-client make patch zip jq tzdata"
        log("apk add $packages …")
        // Real apk under proot -0, its progress ("(12/45) Installing …") logged as it happens.
        run("/sbin/apk add --no-cache $packages", asRoot = true, log = log)
        // Offline, an install whose tools are only missing their record still has them all: carry
        // on, and record them next launch.
        check(hasBaseFiles) { "bash, python3 or node is still missing" }
    }

    /** Deletes [dir] and everything under it without following symlinks out of it. */
    fun deleteTree(dir: File) {
        val start = dir.toPath()
        if (!Files.exists(start, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(start, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(d: Path, attrs: BasicFileAttributes): FileVisitResult {
                d.toFile().setWritable(true, true)   // packages ship read-only dirs (0555)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(f: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(f)
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(f: Path, e: IOException): FileVisitResult {
                Files.deleteIfExists(f)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(d: Path, e: IOException?): FileVisitResult {
                Files.deleteIfExists(d)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Runs [inner] in the sandbox, logging each line of its combined output; returns its exit status. */
    fun run(inner: String, asRoot: Boolean = false, log: (String) -> Unit): Int {
        val p = spawn(inner, asRoot)
        p.inputStream.bufferedReader().forEachLine { if (it.isNotBlank()) log("  ${it.trim()}") }
        return p.waitFor()
    }

    /**
     * Minimal tar reader: enough for npm tarballs and the Alpine minirootfs (ustar, longlink-free),
     * including the symlinks a rootfs depends on, and files executable as their mode says. With [onlyEntry],
     * hands just that entry to [handler].
     */
    private fun extractTar(
        input: InputStream,
        into: File? = null,
        onlyEntry: String? = null,
        handler: ((InputStream) -> Unit)? = null
    ) {
        val block = ByteArray(512)
        while (input.readFully(block) && block.any { it != 0.toByte() }) {
            val entry = TarHeader.parse(block)
            if (entry.name.isEmpty()) break
            val size = entry.size
            val padded = ((size + 511) / 512) * 512
            when {
                onlyEntry != null -> {
                    if (entry.name == onlyEntry && handler != null) {
                        handler(LimitedStream(input, size))
                        input.skipExactly(padded - size)
                    } else input.skipExactly(padded)
                }
                else -> {
                    val target = File(requireNotNull(into), entry.name.removePrefix("./"))
                    when (entry.type) {
                        '5' -> { target.mkdirs(); input.skipExactly(padded) }
                        '2' -> {
                            target.parentFile?.mkdirs()
                            runCatching { target.delete(); Os.symlink(entry.link, target.absolutePath) }
                            input.skipExactly(padded)
                        }
                        '1' -> input.skipExactly(padded)
                        else -> {
                            target.parentFile?.mkdirs()
                            target.delete()   // never write through a symlink left at this path
                            target.outputStream().use { LimitedStream(input, size).copyTo(it, 1 shl 16) }
                            input.skipExactly(padded - size)
                            if (entry.executable) target.setExecutable(true, false)
                        }
                    }
                }
            }
        }
    }

    private fun InputStream.readFully(buf: ByteArray): Boolean {
        var read = 0
        while (read < buf.size) {
            val n = read(buf, read, buf.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun InputStream.drain() {
        val junk = ByteArray(1 shl 16)
        while (read(junk) >= 0) { /* discard */ }
    }

    private fun InputStream.skipExactly(n: Long) {
        var left = n
        val junk = ByteArray(8192)
        while (left > 0) {
            val got = read(junk, 0, minOf(junk.size.toLong(), left).toInt())
            if (got < 0) return
            left -= got
        }
    }

    private class LimitedStream(val inner: InputStream, var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val b = inner.read()
            if (b >= 0) left--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
    }

    companion object {
        /** proot and its loader, as the APK's native libraries (jniLibs), and where the sandbox sees them (helpers/shims/proot). */
        internal const val PROOT = "libproot.so"
        internal const val PROOT_LOADER = "libproot-loader.so"
        internal const val APPLIB = "/usr/local/applib"

        /** Why Android's process limit exists, while it's on: what it is and does, and nothing on what to do about it. */
        internal const val LIMIT_BRIEF = "- Android caps the processes all apps start at 32, so runaway background work can't drain the battery; " +
            "everything here counts. Past it, Android ends the oldest and this app the newest commands first, so a command can end Killed (exit 137) by no fault of its own."

        /**
         * [deviceName] as a hostname: letters, digits and dashes, at most 63 ("Matt's Pixel 9" is Matts-Pixel-9). One with
         * none of those (a name in another script) gives way to [model], and that to "localhost".
         */
        fun hostname(deviceName: String?, model: String): String {
            fun clean(s: String?) = s.orEmpty().replace(Regex("['’]"), "").replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(63).trimEnd('-')
            return clean(deviceName).ifEmpty { clean(model) }.ifEmpty { "localhost" }
        }

        /**
         * proot's -k in its full form, `\sysname\nodename\release\version\machine\domainname\hwcap\`: uname as the kernel
         * has it but for the hostname. The real release means proot emulates no newer kernel; hwcap -1 keeps the real one.
         * A backslash in a field would end it early, so there are none.
         */
        fun kernelRelease(sysname: String, host: String, release: String, version: String, machine: String) =
            listOf(sysname, host, release, version, machine, "localdomain").joinToString("\\", "\\", "\\-1\\") { it.replace("\\", "") }

        /** The Alpine branch for [release] (/etc/alpine-release): "3.24.1" is v3.24; anything else, the rolling edge. */
        fun alpineBranch(release: String) =
            Regex("""^(\d+)\.(\d+)""").find(release.trim())?.let { "v${it.groupValues[1]}.${it.groupValues[2]}" } ?: "edge"

        /** The sandbox's /etc/hosts, [existing] (if any) with [host] as the one name on 127.0.1.1: so it resolves, and a renamed phone's old name goes. */
        fun hosts(existing: String?, host: String): String {
            val kept = existing.orEmpty().ifBlank { "127.0.0.1 localhost\n::1 localhost ip6-localhost\n" }.lines()
                .filterNot { it.trim().startsWith("127.0.1.1") }.joinToString("\n").trimEnd('\n')
            return "$kept\n127.0.1.1 $host\n"
        }

        private const val NPM_LATEST = "https://registry.npmjs.org/@anthropic-ai/claude-code-linux-arm64-musl/latest"
        private const val PROGRESS_STEP = 25L shl 20
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** What nested proot (sudo, apk) needs: libc and friends, plus liblog for libandroid-shmem. */
        private val NESTED_PROOT_LIBS = setOf("libc.so", "libdl.so", "libm.so", "ld-android.so", "liblog.so", "libc++.so")
    }
}

/** A tar header's fields, as [Sandbox]'s minimal reader needs them: ustar, no long names. */
internal class TarHeader(val name: String, val size: Long, val mode: Int, val type: Char, val link: String) {
    /** Any of the mode's x bits set. */
    val executable get() = (mode and 0b001_001_001) != 0

    companion object {
        fun parse(block: ByteArray) = TarHeader(
            name = text(block, 0, 100),
            size = octal(block, 124, 12),
            mode = octal(block, 100, 8).toInt(),
            type = block[156].toInt().toChar(),
            link = text(block, 157, 100),
        )

        private fun text(block: ByteArray, at: Int, length: Int) = String(block, at, length).substringBefore('\u0000')
        private fun octal(block: ByteArray, at: Int, length: Int) = String(block, at, length).trim { it <= ' ' }.ifEmpty { "0" }.toLong(8)
    }
}

/**
 * Reads a small file the sandbox can write, the way nothing in there can trick: not through a link,
 * not blocking on a pipe swapped in, and no more than [limit] bytes. Null if it isn't such a file.
 */
fun readSandboxFile(file: File, limit: Int = 1 shl 16): String? = runCatching {
    val fd = Os.open(file.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK, 0)
    try {
        val stat = Os.fstat(fd)
        if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size > limit) return null
        val buf = ByteArray(stat.st_size.toInt())
        var total = 0
        while (total < buf.size) {
            val n = Os.read(fd, buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        String(buf, 0, total)
    } finally {
        Os.close(fd)
    }
}.getOrNull()
