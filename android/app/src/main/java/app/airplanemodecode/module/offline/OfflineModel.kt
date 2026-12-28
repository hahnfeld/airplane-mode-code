package app.airplanemodecode.module.offline

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.airplanemodecode.Diagram
import app.airplanemodecode.MainActivity
import app.airplanemodecode.R
import app.airplanemodecode.Sandbox
import app.airplanemodecode.Step
import app.airplanemodecode.module.Choice
import app.airplanemodecode.module.Module
import app.airplanemodecode.prefs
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
internal object OfflineModel : Module {
    override val id = "offline"
    override val title = "Offline Model"
    override val blurb = "run Claude Code on the phone's own model (Gemini Nano), with no network"
    override val about = "Get basic help with no internet"
    override val icon = R.drawable.ic_offline_model
    // Claude Code to AICore once it has a model for the app, and on to the model once one is ready.
    override val diagram = Diagram(listOf(R.drawable.ic_terminal, R.drawable.ic_phone, R.drawable.ic_offline_model), listOf(0, 1))

    private const val TAG = "offline"
    private const val STATUS = "offline.status"
    /** Whether the model a session would start on has the context Claude Code needs, as last found. */
    private const val ROOMY = "offline.roomy"
    private const val NO_MODEL = "AICore has no model for this app on this phone."
    /** Where more models are, for a phone with none, or none big enough: AICore's Developer Preview. */
    private const val PREVIEW = "For more models, go to Developer options → AICore Settings and turn on AICore Developer Preview."

    private val main = Handler(Looper.getMainLooper())
    private var nano: Nano? = null
    private var bridge: Bridge? = null
    /** The best any model is at, as AICore last said (a [FeatureStatus]); null until it's been asked this run. */
    @Volatile private var best: Int? = null

    override val summary = "With no internet, Claude Code now starts on the phone's own model.\n" +
        "This model is not Claude. It is much weaker, so give it small tasks.\n" +
        "It works only while the app is on the screen.\n" +
        "To try it now, go to ⋮ → Settings → Offline Model and choose Always."

    /** When the Claude tab runs on the phone's model: [AUTO] (Claude starts with no internet) or [ALWAYS]. */
    private const val USE = "offline.use"
    /** Set for a model that asking AICore for turned out to mean a real download: asked for only on the user's tap. */
    private const val BIG = "offline.big."
    /** The most [prepare] lets AICore fetch unasked: room for a model's settings, not for a model. */
    private const val PREPARE_BYTES = 32L shl 20
    private const val AUTO = "auto"
    private const val ALWAYS = "always"
    /** claude-offline's exit status for "couldn't start" (no bridge, no model): then its message stays up, and Enter tries again. */
    private const val COULD_NOT_START = 78
    // Not exec: when claude-offline can't start, the app's own "exited" notice would wipe what it said was wrong.
    private fun loop(args: String) = "while :; do claude-offline $args; s=\$?; [ \$s = $COULD_NOT_START ] || exit \$s; " +
        "printf '\\nPress Enter to try again. To change when this model is used, go to ⋮ → Settings → Offline Model.\\n'; " +
        "read -r _ || exit \$s; done"

    // claude-offline's own CLAUDE_CONFIG_DIR.
    override val sessions = ".claude-offline"

    override fun resume(ctx: Context, args: String): String {
        // claude-offline reads the bridge's address at once, so the bridge is up before it starts.
        runCatching { bridge(ctx.applicationContext) }.onFailure { Log.e(TAG, "couldn't start the bridge", it) }
        return loop(args)
    }

    private fun use(ctx: Context) = if (prefs(ctx).getString(USE, AUTO) == ALWAYS) ALWAYS else AUTO

    /** No AICore app, no phone model: nothing to turn on. Only whether it's installed: what it has is the checklist's to find. */
    override fun unavailable(ctx: Context) =
        if (runCatching { ctx.packageManager.getPackageInfo(Nano.AICORE, 0) }.isSuccess) null
        else "$title needs Google's AICore app, which this phone doesn't have."

    override fun choices(ctx: Context) = listOf("When offline" to AUTO, "Always" to ALWAYS)
        .mapIndexed { i, (title, value) ->
            Choice(title, use(ctx) == value, heading = USE_HEADING.takeIf { i == 0 }) { prefs(ctx).edit().putString(USE, value).apply() }
        } +
        // A model AICore offers this app but hasn't fetched for it: an app has to ask (Google's own
        // sample calls download() on this state), and the checklist only asks when no model is ready.
        states.filterValues { it == FeatureStatus.DOWNLOADABLE || it == FeatureStatus.DOWNLOADING }.keys.mapIndexed { i, which ->
            Choice("Get ${which.label}", chosen = false, restart = false, icon = R.drawable.ic_download,
                heading = MORE_HEADING.takeIf { i == 0 }) { confirmFetch(ctx, which) }
        }

    /** Its screen in Settings: the headings over when the phone's model is used, and over models to get. */
    private const val USE_HEADING = "Use the phone's model"
    private const val MORE_HEADING = "More models"

    /** A model being fetched, as a line for under the terminal ([status]). */
    @Volatile private var fetching: String? = null

    override fun status(ctx: Context) = fetching ?: nano?.progress()

    /** How big a model is can't be known before AICore is asked for it, so the user is told what it may come to first. */
    private fun confirmFetch(ctx: Context, which: Nano.Which) {
        if (ctx !is Activity) return fetch(ctx.applicationContext, which)
        android.app.AlertDialog.Builder(ctx)
            .setTitle("Get ${which.label}?")
            .setMessage("If the phone has it already, it is ready in a few seconds. If not, AICore downloads it. " +
                "That can be a few GB, so use Wi-Fi.\n\nProgress shows under the terminal. AICore keeps the model, not this app.")
            .setPositiveButton("Get it") { _, _ -> fetch(ctx.applicationContext, which) }
            .setNegativeButton("Not now", null)
            .show()
    }

    /** What AICore last said of each model; [choices] is asked on the main thread, which can't ask AICore. */
    @Volatile private var states: Map<Nano.Which, Int> = emptyMap()

    /** Has AICore fetch [which], saying how it went: how much there was to fetch isn't known until it's asked. */
    private fun fetch(app: Context, which: Nano.Which) {
        fun say(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        say("Asking AICore for ${which.label}…")
        thread(name = "offline-download") {
            var last = ""
            var told = false
            fetching = "Getting ${which.label}…"
            runCatching {
                val lines = { line: String -> Log.i(TAG, line); last = line.trim() }
                engine(app).download(which.id, lines) { done, total ->
                    if (done != null) fetching = "Getting ${which.label}: ${done shr 20} of ${total shr 20} MB"
                    else {
                        fetching = "Getting ${which.label}: ${total shr 20} MB…"
                        // The one thing worth interrupting for on the way: that it's a real download, and how big.
                        if (!told) { told = true; say("Downloading ${which.label} (${total shr 20} MB). Keep the app open.") }
                    }
                }
                refresh(app)
            }.onFailure { last = "Couldn't get ${which.label}: ${it.message ?: it}" }
            fetching = null
            say(last)
        }
    }

    /**
     * Claude on the phone's model: when the phone has no working connection as Claude starts, or always, if
     * that's the user's choice. A session that's running keeps the side it started on, and ⋮ → Restart Claude
     * looks again. Not when Claude Code has no login: that would send someone who has only just turned the module
     * on, online, straight to the phone's model, with their way to Claude's sign-in hidden.
     */
    override fun claude(ctx: Context): String? {
        // Why it's the phone's model and not Claude: in a toast, and (since a toast is gone in seconds) for claude-offline to say as it starts.
        val (why, more) = when {
            use(ctx) == ALWAYS -> "" to "To change when this model is used, go to ⋮ → Settings → Offline Model."
            !online(ctx) -> "No internet. " to "No internet, so Claude can't work now. When the phone is online again, tap ⋮ → Restart Claude."
            else -> return null
        }
        main.post {
            Toast.makeText(ctx, "${why}Claude Code is starting on the phone's model.", Toast.LENGTH_LONG).show()
        }
        return "export CLAUDE_OFFLINE_WHY=\"$more\"; ${resume(ctx, "")}"
    }

    /** Whether the phone has a connection that Android has seen reach the internet (not just a Wi-Fi it's joined). */
    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun steps(ctx: Context, sandbox: Sandbox) = listOf(
        Step.work("Find Gemini Nano", help = "This needs a phone with Google's AICore, like a Pixel 9 or newer or a Galaxy S25 or newer, " +
            "with a locked bootloader.\n$PREVIEW",
            done = { state(ctx) != FeatureStatus.UNAVAILABLE }) { log ->
            if (refresh(ctx) != FeatureStatus.UNAVAILABLE) return@work
            // What AICore actually said, model by model: under Details.
            val nano = engine(ctx)
            val said = Nano.Which.all.map { "${it.id}: ${nano.problem(it) ?: "AICore says it's unavailable to this app"}" } + nano.environment()
            said.forEach(log)
            nano.trace?.let { trace ->
                // Where it failed, for a bug report: in Downloads if storage is allowed, and under Details either way.
                val saved = runCatching {
                    File(android.os.Environment.getExternalStorageDirectory(), "Download/offline-error.txt")
                        .also { it.writeText((said + "" + trace).joinToString("\n") + "\n") }
                }.getOrNull()
                log(if (saved != null) "Saved with the trace below to Download/${saved.name}:" else "Where it failed:")
                trace.lines().forEach(log)
            }
            error(NO_MODEL)
        },
        // Usually nothing to fetch: a phone with AICore has its models already, and the row is just ticked. If not,
        // AICore downloads one (it keeps it, not Airplane Mode Code), with room for Claude Code: Nano.ROOM tokens of context.
        Step.work("Get a model ready", "If the phone has no model, AICore downloads one. It can be a few GB, so use Wi-Fi.", help = PREVIEW,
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
        val ready = states.filterValues { it == FeatureStatus.AVAILABLE }.keys.joinToString(", ") { "${it.label} (${nano.context(it)?.let { n -> "%,d".format(n) } ?: "?"})" }
        return "The model is too small: $ready. Claude Code needs ${"%,d".format(java.util.Locale.US, Nano.ROOM)} tokens."
    }

    @Synchronized private fun engine(ctx: Context) =
        nano ?: Nano(ctx.applicationContext, { MainActivity.visible }, { online(ctx.applicationContext) }, MainActivity::keepAwake) {
            app.airplanemodecode.SessionService.alert(ctx.applicationContext, "Paused. The phone's model works only while the app is open. Tap to continue.")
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
     * real download is let go of and not tried again; ⋮ → Settings → Offline Model → Get… is the user's to tap.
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
            if (runCatching { refresh(app) }.getOrNull() to prefs(app).getBoolean(ROOMY, true) != before) MainActivity.recheck()
        }
    }
}
