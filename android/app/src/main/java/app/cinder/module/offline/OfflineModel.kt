package app.cinder.module.offline

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.cinder.MainActivity
import app.cinder.Sandbox
import app.cinder.Step
import app.cinder.module.Choice
import app.cinder.module.Module
import app.cinder.prefs
import app.cinder.readSandboxFile
import com.google.mlkit.genai.common.FeatureStatus
import java.io.File
import kotlin.concurrent.thread

/**
 * Offline Model: Claude Code on the phone's own model, for when there's no network. Gemini Nano,
 * which Android's AICore runs on the phone's AI chip ([Nano]), answers Anthropic's API on a
 * loopback port ([Bridge]), and `claude-offline` in the sandbox starts Claude Code pointed at it
 * with ANTHROPIC_BASE_URL, the setting Claude Code has for gateways. Claude Code itself is the same
 * unmodified binary, and the user's Claude login is neither used nor touched.
 *
 * Nothing to download into the sandbox: the model is AICore's, kept and updated by Android. Its
 * checklist only checks that AICore has one for this app, and has AICore fetch it if not.
 */
object OfflineModel : Module {
    override val id = "offline"
    override val title = "Offline Model"
    override val blurb = "run Claude Code on the phone's own model (Gemini Nano), with no network"

    private const val TAG = "cinder-offline"
    private const val STATUS = "offline.status"
    /** Whether the model a session would start on has the context Claude Code needs, as last found. */
    private const val ROOMY = "offline.roomy"
    private const val NO_MODEL = "AICore has no Gemini Nano for Cinder Lite. It needs a phone with AICore (Pixel 9 and later, " +
        "and some others), with its bootloader locked. If the phone has AICore and still offers nothing, its Developer " +
        "Preview has models of its own: Settings → System → Developer options → AICore Settings → Enable AICore Developer " +
        "Preview, then download one of its models in the AICore app and tap Retry."

    private var nano: Nano? = null
    private var bridge: Bridge? = null
    /** The best any model is at, as AICore last said (a [FeatureStatus]); null until it's been asked this run. */
    @Volatile private var best: Int? = null

    // Short lines: it's read on a phone, under the checklist.
    override val summary = "Claude now starts on this phone's own model whenever Claude itself can't work: no internet, " +
        "or not signed in here.\n\n" +
        "• To try it now: ⋮ → Offline Model → Always, even online.\n" +
        "• It's not Claude, and far weaker: best for small, plain tasks.\n" +
        "• It only answers while Cinder Lite is open and on screen.\n" +
        "• /model switches between the phone's models.\n\n" +
        "In the Shell: offline check proves it works on this phone (several minutes); offline status says what it's doing."

    override val restart = "This conversation stays with the side it's on: one on the phone's model is picked up with " +
        "claude-offline --continue in the Shell, and Claude itself keeps its own."

    /** When the Claude tab runs on the phone's model: [AUTO] (Claude starts with no internet, or no login), [ALWAYS] or [NEVER]. */
    private const val USE = "offline.use"
    /** Set for a model that asking AICore for turned out to mean a real download: asked for only on the user's tap. */
    private const val BIG = "offline.big."
    /** The most [prepare] lets AICore fetch unasked: room for a model's settings, not for a model. */
    private const val PREPARE_BYTES = 32L shl 20
    private const val AUTO = "auto"
    private const val ALWAYS = "always"
    private const val NEVER = "never"
    /** claude-offline's exit status for "couldn't start" (no bridge, no model): then its message stays up, and Enter tries again. */
    private const val COULD_NOT_START = 78
    // Not exec: when claude-offline can't start, the app's own "exited" notice would wipe what it said was wrong.
    private const val CLAUDE = "while :; do claude-offline; s=\$?; [ \$s = $COULD_NOT_START ] || exit \$s; " +
        "printf '\\nPress Enter to try again. The menu (⋮ → Offline Model) chooses when this model is used.\\n'; " +
        "read -r _ || exit \$s; done"

    private fun use(ctx: Context) = prefs(ctx).getString(USE, AUTO) ?: AUTO

    override fun choices(ctx: Context) = listOf(
        "Automatic (offline or signed out)" to AUTO, "Always, even online" to ALWAYS, "Only from the Shell" to NEVER,
    ).map { (title, value) -> Choice(title, use(ctx) == value) { prefs(ctx).edit().putString(USE, value).apply() } } +
        // Signed out, Claude's own sign-in is never reached while this module stands in for it: this lets it through, once.
        listOfNotNull(Choice("Sign in to Claude…", chosen = false) { claudeOnce = true }.takeIf { signedOut && use(ctx) != NEVER }) +
        // A model AICore offers this app but hasn't fetched for it: an app has to ask (Google's own
        // sample calls download() on this state), and the checklist only asks when no model is ready.
        states.filterValues { it == FeatureStatus.DOWNLOADABLE || it == FeatureStatus.DOWNLOADING }.keys.map { which ->
            Choice("Get ${which.label} (not downloaded)", chosen = false, restart = false) { confirmFetch(ctx, which) }
        }

    /** The next start of Claude is Claude itself, whatever the choice says: the user asked to sign in. */
    @Volatile private var claudeOnce = false
    /** Whether Claude Code had no login when that was last looked at (off the main thread, which the menu isn't). */
    @Volatile private var signedOut = false
    /** A model being fetched, as a line for under the terminal ([status]). */
    @Volatile private var fetching: String? = null

    override fun status(ctx: Context) = fetching ?: nano?.progress()

    /** How big a model is can't be known before AICore is asked for it, so the user is told what it may come to first. */
    private fun confirmFetch(ctx: Context, which: Nano.Which) {
        if (ctx !is Activity) return fetch(ctx.applicationContext, which)
        android.app.AlertDialog.Builder(ctx)
            .setTitle("Get ${which.label}?")
            .setMessage("If the phone has it already, it's ready in a few seconds. If not, AICore downloads it: a few GB, " +
                "so Wi-Fi is best. How it's going shows under the terminal, and the model is kept by AICore, not Cinder Lite.")
            .setPositiveButton("Get it") { _, _ -> fetch(ctx.applicationContext, which) }
            .setNegativeButton("Not now", null)
            .show()
    }

    /** What AICore last said of each model; [choices] is asked on the main thread, which can't ask AICore. */
    @Volatile private var states: Map<Nano.Which, Int> = emptyMap()

    /** Has AICore fetch [which], saying how it went: how much there was to fetch isn't known until it's asked. */
    private fun fetch(app: Context, which: Nano.Which) {
        val main = Handler(Looper.getMainLooper())
        fun say(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        say("Asking AICore for ${which.label}…")
        thread(name = "offline-download") {
            var last = ""
            var size = ""
            fetching = "Getting ${which.label}…"
            runCatching {
                engine(app).download(which.id) { line ->
                    Log.i(TAG, line)
                    last = line.trim()
                    if (last.endsWith("MB") || last.endsWith("MB…")) fetching = "Getting ${which.label}: ${last.removePrefix("downloading ")}"
                    // The one line worth interrupting for on the way: that it's a real download, and how big.
                    if (last.startsWith("downloading") && size.isEmpty()) { size = last; say("${which.label}: $last Keep Cinder Lite open.") }
                }
                refresh(app)
            }.onFailure { last = "couldn't fetch it: ${it.message ?: it}" }
            fetching = null
            say(last)
        }
    }

    /**
     * Claude on the phone's model, when the user's choice says so. [AUTO] goes by whether Claude
     * itself could work as it starts: the phone needs a working connection, and Claude Code a login
     * (without one it would only ask for it, which is no use to someone here for the phone's model).
     * A session that's running keeps the side it started on, and ⋮ → Restart Claude looks again.
     */
    override fun claude(ctx: Context): String? {
        // Why it's the phone's model and not Claude: in a toast, and (since a toast is gone in seconds) for claude-offline to say as it starts.
        signedOut = !signedIn(ctx)
        if (claudeOnce) { claudeOnce = false; return null }
        val (why, more) = when (use(ctx)) {
            NEVER -> return null
            ALWAYS -> "" to "⋮ → Offline Model chooses when this model is used."
            else -> when {
                !online(ctx) -> "No internet: " to "No internet, so Claude itself can not work. ⋮ → Restart Claude goes back to it once the phone is online."
                signedOut -> "Not signed in to Claude: " to "Not signed in to Claude here. To sign in: ⋮ → Offline Model → Sign in to Claude…"
                else -> return null
            }
        }
        // claude-offline reads the bridge's address at once, so the bridge is up before it starts.
        runCatching { bridge(ctx.applicationContext) }.onFailure { Log.e(TAG, "couldn't start the bridge", it) }
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(ctx, "${why}Claude Code is starting on this phone's model", Toast.LENGTH_LONG).show()
        }
        return "export CLAUDE_OFFLINE_WHY=\"$more\"; $CLAUDE"
    }

    /**
     * Whether Claude Code in the sandbox has something to sign in with: a Claude login or Console key
     * (its credentials file, or the account it records in ~/.claude.json), or settings that point it
     * at another provider or key. When that can't be told (a file too big to read), it's taken as yes:
     * the user's own Claude is never set aside on a guess.
     */
    private fun signedIn(ctx: Context): Boolean {
        val home = File(ctx.filesDir, "home")
        if (File(home, ".claude/.credentials.json").length() > 0) return true
        val config = File(home, ".claude.json")
        if (config.exists()) {
            val text = readSandboxFile(config, 8 shl 20) ?: return true
            if ("\"oauthAccount\"" in text || "\"primaryApiKey\"" in text) return true
        }
        for (name in listOf(".claude/settings.json", ".claude/settings.local.json")) {
            val file = File(home, name).takeIf { it.exists() } ?: continue
            val text = readSandboxFile(file, 1 shl 20) ?: return true
            if (listOf("apiKeyHelper", "ANTHROPIC_", "CLAUDE_CODE_USE_", "AWS_").any { it in text }) return true
        }
        return false
    }

    /** Whether the phone has a connection that Android has seen reach the internet (not just a Wi-Fi it's joined). */
    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun steps(ctx: Context, sandbox: Sandbox) = listOf(
        Step.work("Find Gemini Nano on this phone", "Through AICore, Android's own service for on-device models.",
            done = { state(ctx) != FeatureStatus.UNAVAILABLE }) { log ->
            if (refresh(ctx) != FeatureStatus.UNAVAILABLE) return@work
            // What AICore actually said, model by model: under Details, and the first of it in the row itself.
            val nano = engine(ctx)
            val said = Nano.Which.all.map { "${it.id}: ${nano.problem(it) ?: "AICore says it's unavailable to this app"}" } + nano.environment()
            said.forEach(log)
            nano.trace?.let { trace ->
                // Where it failed, for a bug report: in Downloads if storage is allowed, and under Details either way.
                val saved = runCatching {
                    File(android.os.Environment.getExternalStorageDirectory(), "Download/cinder-offline-error.txt")
                        .also { it.writeText((said + "" + trace).joinToString("\n") + "\n") }
                }.getOrNull()
                log(if (saved != null) "Saved with the trace below to Download/${saved.name}:" else "Where it failed:")
                trace.lines().forEach(log)
            }
            error("$NO_MODEL\n\n${said.joinToString("\n")}")
        },
        // Usually nothing to fetch: a phone with AICore has its models already, and the row is just ticked.
        Step.work("Make sure a model is ready", "One with room for Claude Code (8,000 tokens of context). If none is on the " +
            "phone yet, AICore can download one: a few GB, kept by AICore, not Cinder Lite. Wi-Fi recommended.",
            download = true, done = { state(ctx) == FeatureStatus.AVAILABLE && prefs(ctx).getBoolean(ROOMY, true) }) { log ->
            val nano = engine(ctx)
            // A model that isn't here yet, in AICore's own order: the one an app gets by default, then the others.
            // (Which of them has room for Claude Code isn't known until it's on the phone.) One after another,
            // until what a session would start on has room.
            for (which in Nano.Which.all) {
                val state = nano.availability(which)
                if (state != FeatureStatus.DOWNLOADABLE && state != FeatureStatus.DOWNLOADING) continue
                log("asking AICore for ${which.label}…")
                nano.download(which, log)
                if (refresh(ctx) == FeatureStatus.AVAILABLE && prefs(ctx).getBoolean(ROOMY, true)) return@work
            }
            if (refresh(ctx) != FeatureStatus.AVAILABLE) error(NO_MODEL)
            if (!prefs(ctx).getBoolean(ROOMY, true)) error(tooSmall(nano))
        },
    )

    /** What [best] was when last known, across restarts: the checklist's rows are asked on the main thread, which can't ask AICore. */
    private fun state(ctx: Context) = best ?: prefs(ctx).getInt(STATUS, FeatureStatus.UNAVAILABLE)

    /** Asks AICore about every model; the best answer is the module's. Off the main thread. */
    private fun refresh(ctx: Context): Int {
        val nano = engine(ctx)
        states = nano.survey()
        val status = states.values.max()
        best = status
        // A model that's ready but too small for Claude Code is no use to it: the checklist says so, where
        // otherwise every request of a session would be turned away as too long.
        val roomy = status != FeatureStatus.AVAILABLE || nano.preferred(states)?.let { nano.roomy(it) } == true
        prefs(ctx).edit().putInt(STATUS, status).putBoolean(ROOMY, roomy).apply()
        return status
    }

    private fun tooSmall(nano: Nano): String {
        val ready = states.filterValues { it == FeatureStatus.AVAILABLE }.keys.joinToString(", ") { "${it.label} (${nano.context(it)?.let { n -> "%,d".format(n) } ?: "?"} tokens)" }
        return "The model on this phone is too small for Claude Code, which needs 8,000 tokens of context: $ready. The AICore " +
            "Developer Preview has bigger ones: Settings → System → Developer options → AICore Settings → Enable AICore " +
            "Developer Preview, then download one of its models in the AICore app and tap Retry."
    }

    @Synchronized private fun engine(ctx: Context) =
        nano ?: Nano(ctx.applicationContext, { MainActivity.visible }, { online(ctx.applicationContext) }, MainActivity::keepAwake) {
            app.cinder.SessionService.alert(ctx.applicationContext, "Paused: the phone's model only works while Cinder Lite is open. Tap to carry on.")
        }.also { nano = it }

    /** Where claude-offline and offline find the bridge: its address and this run's token, readable only by this app's uid. */
    private fun address(ctx: Context) = File(ctx.filesDir, "libexec/offline-bridge")

    /** The bridge, started if it isn't running, with its address where the helpers look. Off the main thread. */
    @Synchronized private fun bridge(app: Context): Bridge = bridge ?: Bridge(engine(app)) { Log.w(TAG, it) }.also { started ->
        try {
            // Written whole, then renamed: a helper never reads half of it.
            val file = address(app)
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeText("OFFLINE_URL=http://127.0.0.1:${started.port}\nOFFLINE_TOKEN=${started.token}\n")
            check(part.renameTo(file)) { "couldn't write ${file.name}" }
        } catch (e: Exception) {
            // Not kept as the bridge: one the helpers can't find is no use, and the next call tries again.
            started.stop()
            throw e
        }
        started.start()
        bridge = started
    }

    /** Starts the bridge, looks at what AICore has, and has it make ready what's on the phone already. */
    override fun start(ctx: Context) {
        val app = ctx.applicationContext
        // Once at a time: the app starts a module as it's turned on and again as its service comes up.
        if (!starting.compareAndSet(false, true)) return
        thread(name = "offline-start") {
            runCatching {
                bridge(app)
                refresh(app)
                prepare(app)
            }.onFailure { Log.e(TAG, "couldn't start the bridge", it) }
            starting.set(false)
        }
    }

    private val starting = java.util.concurrent.atomic.AtomicBoolean()

    /**
     * A model AICore lists as "not downloaded" may be on the phone all the same, waiting only for
     * this app to ask ([Nano.prepare]): asked here, so it's simply there. One that turns out to be a
     * real download is let go of and not tried again; ⋮ → Offline Model → Get… is the user's to tap.
     */
    private fun prepare(app: Context) {
        val nano = engine(app)
        var changed = false
        for ((which, state) in states) {
            if (state != FeatureStatus.DOWNLOADABLE || prefs(app).getBoolean(BIG + which.id, false)) continue
            when (nano.prepare(which, PREPARE_BYTES)) {
                Nano.Prepared.READY -> changed = true
                Nano.Prepared.TOO_BIG -> prefs(app).edit().putBoolean(BIG + which.id, true).apply()
                Nano.Prepared.FAILED -> {}   // no network, perhaps: asked again the next time the module starts
            }
        }
        if (changed) refresh(app)
    }

    @Synchronized override fun stop(ctx: Context) {
        bridge?.stop()
        bridge = null
        address(ctx).delete()
    }

    /** Back from the AICore app or Settings, where a model may have been downloaded or the preview turned on. */
    override fun onResume(activity: Activity) {
        val app = activity.applicationContext
        thread(name = "offline-refresh") {
            val before = best to prefs(app).getBoolean(ROOMY, true)
            signedOut = !signedIn(app)
            if (runCatching { refresh(app) }.getOrNull() to prefs(app).getBoolean(ROOMY, true) != before) MainActivity.recheck()
        }
    }
}
