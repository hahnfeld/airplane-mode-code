package app.cinder.module.offline

import android.app.Activity
import android.content.Context
import android.util.Log
import app.cinder.MainActivity
import app.cinder.Sandbox
import app.cinder.Step
import app.cinder.module.Module
import app.cinder.prefs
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
    private const val NO_MODEL = "AICore has no Gemini Nano for Cinder Lite. It needs a phone with AICore (Pixel 9 and later, " +
        "and some others), with its bootloader locked. For Claude Code's long prompts it also needs the Developer Preview's " +
        "models: Settings → System → Developer options → AICore Settings → Enable AICore Developer Preview, then download " +
        "Gemini Nano 4 Full [Preview] in the AICore app and tap Retry."

    private var nano: Nano? = null
    private var bridge: Bridge? = null
    /** The best any model is at, as AICore last said (a [FeatureStatus]); null until it's been asked this run. */
    @Volatile private var best: Int? = null

    override val summary = "In the Shell (⋮ → Shell), claude-offline starts Claude Code on the phone's own model: no network, " +
        "no Claude account. claude-offline fast-preview (or full, fast) picks another of AICore's models, as does /model " +
        "once it's running. offline test measures what the models can take, and offline status lists them. The model " +
        "only answers while Cinder Lite is on screen, and it's far weaker than Claude: good for small, plain tasks."

    override fun steps(ctx: Context, sandbox: Sandbox) = listOf(
        Step.work("Find Gemini Nano on this phone", "Through AICore, Android's own service for on-device models.",
            done = { status(ctx) != FeatureStatus.UNAVAILABLE }) { log ->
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
        Step.work("Download the model", "A few GB, fetched and kept by AICore, not Cinder Lite. Wi-Fi recommended.",
            download = true, done = { status(ctx) == FeatureStatus.AVAILABLE }) { log ->
            val nano = engine(ctx)
            // The first that can be had, the Developer Preview's full model before the others.
            val which = Nano.Which.all.firstOrNull { nano.availability(it) != FeatureStatus.UNAVAILABLE } ?: error(NO_MODEL)
            log("asking AICore for ${which.label}…")
            nano.download(which, log)
            refresh(ctx)
        },
    )

    /** What [best] was when last known, across restarts: the checklist's rows are asked on the main thread, which can't ask AICore. */
    private fun status(ctx: Context) = best ?: prefs(ctx).getInt(STATUS, FeatureStatus.UNAVAILABLE)

    /** Asks AICore about every model; the best answer is the module's. Off the main thread. */
    private fun refresh(ctx: Context): Int {
        val nano = engine(ctx)
        val status = nano.survey().values.max()
        best = status
        prefs(ctx).edit().putInt(STATUS, status).apply()
        return status
    }

    @Synchronized private fun engine(ctx: Context) =
        nano ?: Nano(ctx.applicationContext) { MainActivity.visible }.also { nano = it }

    /** Where claude-offline and offline find the bridge: its address and this run's token, readable only by this app's uid. */
    private fun address(ctx: Context) = File(ctx.filesDir, "libexec/offline-bridge")

    /** Starts the bridge (once), and looks at what AICore has. */
    override fun start(ctx: Context) {
        val app = ctx.applicationContext
        thread(name = "offline-start") {
            runCatching {
                synchronized(this) {
                    if (bridge == null) {
                        val started = Bridge(engine(app)) { Log.w(TAG, it) }.also { it.start() }
                        bridge = started
                        // Written whole, then renamed: a helper never reads half of it.
                        val file = address(app)
                        file.parentFile?.mkdirs()
                        val part = File(file.path + ".part")
                        part.writeText("OFFLINE_URL=http://127.0.0.1:${started.port}\nOFFLINE_TOKEN=${started.token}\n")
                        check(part.renameTo(file)) { "couldn't write ${file.name}" }
                    }
                }
                refresh(app)
            }.onFailure { Log.e(TAG, "couldn't start the bridge", it) }
        }
    }

    override fun stop(ctx: Context) {
        synchronized(this) {
            bridge?.stop()
            bridge = null
        }
        address(ctx).delete()
    }

    /** Back from the AICore app or Settings, where a model may have been downloaded or the preview turned on. */
    override fun onResume(activity: Activity) {
        val app = activity.applicationContext
        thread(name = "offline-refresh") {
            val before = best
            if (runCatching { refresh(app) }.getOrNull() != before) MainActivity.recheck()
        }
    }
}
