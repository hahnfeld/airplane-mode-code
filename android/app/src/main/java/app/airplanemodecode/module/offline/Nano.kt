package app.airplanemodecode.module.offline

import android.content.Context
import android.os.Build
import android.util.Log
import app.airplanemodecode.prefs
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.FunctionCall
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.StreamingCallback
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelConfig
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import com.google.mlkit.genai.prompt.generationConfig
import com.google.mlkit.genai.prompt.modelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.locks.ReentrantLock

/**
 * The phone's own model: Gemini Nano, which Android's AICore runs on the phone's AI chip, reached
 * through ML Kit's Prompt API. This is the [Engine] behind [Bridge].
 *
 * AICore has up to four models, by release stage (stable, or the Developer Preview's) and size
 * (full or fast). Which of them a request gets is in its model name ([Which]); the API can't list
 * them, only say whether the one asked for is there.
 *
 * Two of AICore's rules shape this. It answers only while the app is the one on screen, so a
 * request that arrives while Airplane Mode Code is in the background waits until it's back ([visible]).
 * And its context is small next to what Claude Code sends, so tool descriptions are cut down, a long
 * tool result is cut to its ends, and a conversation that still outgrows the model's limit is refused,
 * for Claude Code to compact ([Chat.fit]).
 *
 * Everything here blocks (on AICore, over binder): never call it on the main thread.
 */
internal class Nano(
    private val ctx: Context,
    internal val visible: () -> Boolean,
    private val online: () -> Boolean,
    /** Told when the model starts on a request and when it's done: the screen is kept on between, since AICore stops when it goes off. */
    private val busy: (Boolean) -> Unit = {},
    /** Told when a request has had to stop and wait because the app left the screen. */
    private val away: () -> Unit = {},
) : Engine {

    /**
     * One of AICore's models, by the two things the API lets an app choose: a size ([preference]: full,
     * fast) and a release stage ([stage]: stable, preview). Neither list is written here. Both are
     * numbered constants in Google's library, and are read out of it ([all]), with their names: a
     * library that gains a third size or stage gains its models here, named after it. What the API
     * can't do is say which of them a phone has, short of asking about each ([survey]).
     */
    data class Which(val preference: Int, val stage: Int) {
        private val size get() = preferences[preference] ?: "size$preference"
        /** "stable", "preview": the library's own word for it, in lower case. */
        val stageName get() = stages[stage] ?: "stage$stage"
        /** Whether this is the stage an app gets without asking for one. */
        val usual get() = stage == default.stage
        /** Its name in requests (ANTHROPIC_MODEL), which Claude Code shows as the model in use: nano-full-preview, nano-full-stable… */
        val id get() = "nano-$size-$stageName"
        /** What the user types for it (claude-offline full, offline set model fast-preview): the usual stage needs no suffix. */
        val word get() = if (usual) size else "$size-$stageName"
        val label get() = label(null)

        /**
         * Its name as the AICore app has it: Gemini Nano 4 Full [Preview]. The generation is in
         * AICore's own name for the model ([baseName]: nano-v4-full), once that's known.
         */
        fun label(baseName: String?): String {
            val generation = baseName?.let { Regex("""v(\d+)""").find(it)?.groupValues?.get(1) }?.let { "$it " }.orEmpty()
            fun String.capital() = replaceFirstChar { it.uppercase() }
            return "Gemini Nano $generation${size.capital()}" + if (usual) "" else " [${stageName.capital()}]"
        }

        companion object {
            /** The int constants a library class declares, by value: {1: "fast", 2: "full"}. */
            private fun constants(type: Class<*>): Map<Int, String> = type.fields
                .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType }
                .associate { it.getInt(null) to it.name.lowercase() }

            private val preferences = constants(ModelPreference::class.java)
            private val stages = constants(ModelReleaseStage::class.java)
            /** The model an app gets when it chooses nothing: Google's default. */
            val default = ModelConfig.DEFAULT.let { Which(it.preference, it.releaseStage) }
            /** Every size at every stage, Google's default first, then its stage's other sizes, then the other stages. */
            val all: List<Which> = (listOf(default.stage) + (stages.keys - default.stage).sorted()).flatMap { stage ->
                (listOf(default.preference) + (preferences.keys - default.preference).sortedDescending()).map { Which(it, stage) }
            }
            /** The model a request names, by [id] or [word] (less any mark of Claude Code's own, like [1m]); null for any other name. */
            fun named(model: String) = model.substringBefore('[').removePrefix("nano-").let { name ->
                all.firstOrNull { it.word == name || it.id == "nano-$name" }
            }
        }
    }

    /** A model that's on the phone and ready. */
    class Model(val which: Which, val client: GenerativeModel, val name: String?, val limit: Int?, val features: Set<Int>)

    private val queue = ReentrantLock(true)   // AICore runs one request at a time; ours wait their turn, in order
    private val models = java.util.concurrent.ConcurrentHashMap<Which, Model>()
    /** One connection to AICore for each model, kept for as long as the app runs. */
    private val clients = java.util.concurrent.ConcurrentHashMap<Which, GenerativeModel>()
    private fun kept(which: Which): GenerativeModel = clients.computeIfAbsent(which) { client(it) }
    /** The model the last request named: what a request that names none is answered by. */
    @Volatile private var latest: Which? = null
    /** Characters per token, as the model last counted them: turns a size in characters into an estimate. */
    @Volatile private var charsPerToken = 3.5

    private fun client(which: Which): GenerativeModel = Generation.getClient(generationConfig {
        modelConfig = modelConfig {
            releaseStage = which.stage
            preference = which.preference
        }
    })

    /** Why [availability] last found a model unavailable, when asking failed outright rather than AICore saying so. */
    private val problems = java.util.concurrent.ConcurrentHashMap<Which, String>()

    /** AICore's word on [which]: a [FeatureStatus], or UNAVAILABLE if it can't be asked ([problem] then says why). */
    fun availability(which: Which): Int = try {
        val status = ask { kept(which).checkStatus() }
        problems.remove(which)
        // A model that has gone (removed in the AICore app) is asked about afresh when it's back.
        if (status != FeatureStatus.AVAILABLE) models.remove(which)
        status
    } catch (e: Throwable) {   // a missing class or a refused binding is as much "unavailable" as an exception
        Log.w(TAG, "checkStatus(${which.id}) failed", e)
        problems[which] = describe(e)
        trace = "checkStatus(${which.id})\n" + e.stackTraceToString().lines().take(TRACE_LINES).joinToString("\n")
        FeatureStatus.UNAVAILABLE
    }

    /** Where the last failed lookup failed: for a bug report, since the phone's log isn't the user's to read. */
    @Volatile var trace: String? = null
        private set

    /**
     * AICore's word on every model, asked at once: one after another, four lookups that each wait
     * out their time would keep the checklist and `offline status` waiting longer than they will.
     */
    fun survey(): Map<Which, Int> = together(Which.all.map { which -> { which to availability(which) } }).toMap()

    private fun <T> together(tasks: List<() -> T>): List<T> {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(tasks.size)
        try {
            return tasks.map { task -> pool.submit(java.util.concurrent.Callable { task() }) }.map { it.get() }   // each is within its own time (ask)
        } finally {
            pool.shutdown()
        }
    }

    /** What went wrong asking about [which], if asking is what failed. */
    fun problem(which: Which): String? = problems[which]

    /**
     * What a failed lookup can't say for itself: whether AICore is on the phone and which version,
     * and what it says of the model an app gets without choosing one.
     */
    fun environment(): List<String> = listOf(
        "AICore app: " + runCatching { ctx.packageManager.getPackageInfo(AICORE, 0).let { "${it.versionName} (${it.longVersionCode})" } }
            .getOrElse { "not found (${it.javaClass.simpleName})" },
        "AICore's default model: " + try {
            val c = Generation.getClient()
            try { STATUS[ask { c.checkStatus() }] ?: "unknown" } finally { c.close() }
        } catch (e: Throwable) { "asking failed: ${describe(e)}" },
        "ML Kit's usage reports to Google: " + reporters().let { if (it.isEmpty()) "off (the app has nothing to send them with)" else "ON, sent with ${it.joinToString()}" },
        // (R8 renames this class, which is how a shrunk build is told from one that isn't.)
        "this app: ${ctx.packageName}, ${if (Nano::class.java.name.endsWith(".Nano")) "not shrunk" else "shrunk (R8)"}, " +
            "targets API ${ctx.applicationInfo.targetSdkVersion}, on ${Build.MODEL}, Android " +
            "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    )

    /**
     * What ML Kit's usage reports to Google could be sent with: the uploaders Google's reporting library
     * (datatransport) finds in the installed app's manifest. Airplane Mode Code's manifest takes out the service
     * that lists them, so there should be none, and a report is dropped as it's made.
     */
    fun reporters(): List<String> = runCatching {
        ctx.packageManager.getServiceInfo(android.content.ComponentName(ctx, REPORTERS), android.content.pm.PackageManager.GET_META_DATA)
            .metaData?.keySet()?.filter { it.startsWith("backend:") }.orEmpty()
    }.getOrDefault(emptyList())   // no such service: none

    /** An error from AICore or on the way to it, with AICore's own codes where it gave them. */
    private fun describe(e: Throwable): String {
        val ai = generateSequence(e) { it.cause }.filterIsInstance<GenAiException>().firstOrNull()
        val what = if (e is java.util.concurrent.TimeoutException) "AICore didn't answer in time"
            else "${e.javaClass.simpleName}: ${e.message ?: "no message"}"
        val cause = e.cause?.takeIf { it !== ai && it !== e }?.let { "; caused by ${it.javaClass.simpleName}: ${it.message}" }.orEmpty()
        return (ai?.let { "AICore error ${it.errorCode} (its own code ${runCatching { it.aiCoreErrorCode }.getOrNull()}, type " +
            "${runCatching { it.aiCoreErrorType }.getOrNull()}), " } ?: "") + (what + cause).take(400)
    }

    /** [which], if it's downloaded: with its name, token limit and features as AICore reports them. */
    @Synchronized fun model(which: Which): Model? {
        models[which]?.let { return it }
        if (availability(which) != FeatureStatus.AVAILABLE) return null
        val c = kept(which)
        val name = runCatching { ask { c.getBaseModelName() } }
        val limit = runCatching { ask { c.getTokenLimit() } }
        val features = runCatching { ask { c.getAvailableFeatures() } }
        val model = Model(which, c, name.getOrNull(), limit.getOrNull()?.takeIf { it > 0 }, features.getOrNull().orEmpty().toSet())
        // Kept only when AICore answered all three: one that timed out as the app started would otherwise leave
        // the model with a guessed limit and no features until the app was stopped. It's asked again next time.
        if (name.isSuccess && limit.isSuccess && features.isSuccess) models[which] = model
        else Log.w(TAG, "AICore didn't say everything about ${which.id}: asking again at the next request")
        return model
    }

    /**
     * Downloads [which] through AICore (a few GB), reporting progress to [log] as lines, and to [progress] in bytes:
     * first with done null, as it starts and only its size is known, then every 100 MB.
     */
    fun download(which: Which, log: (String) -> Unit, progress: (done: Long?, total: Long) -> Unit = { _, _ -> }) {
        val c = client(which)
        try {
            runBlocking {
                var total = 0L
                var next = 0L
                c.download().collect { status ->
                    when (status) {
                        is DownloadStatus.DownloadStarted -> {
                            total = status.bytesToDownload
                            log("downloading ${total shr 20} MB…")
                            progress(null, total)
                        }
                        is DownloadStatus.DownloadProgress -> if (status.totalBytesDownloaded >= next) {
                            log("  ${status.totalBytesDownloaded shr 20} of ${total shr 20} MB")
                            progress(status.totalBytesDownloaded, total)
                            next = status.totalBytesDownloaded + (100L shl 20)
                        }
                        is DownloadStatus.DownloadFailed -> throw status.e
                        else -> log("downloaded")
                    }
                }
            }
        } finally {
            c.close()
        }
    }

    /**
     * `offline download`: AICore lists a model an app hasn't used as "not downloaded" even when the
     * phone has it (the stable full model, on a Pixel that shows it in the AICore app), and says
     * nothing of how much is left to fetch. Asking is the only way to find out.
     */
    override fun download(model: String, out: (String) -> Unit) = download(model, out) { _, _ -> }

    /** `offline download`, with how far it has got in bytes as well, as [download] gives it, for the app's own line on it. */
    fun download(model: String, out: (String) -> Unit, progress: (done: Long?, total: Long) -> Unit) {
        val which = Which.named(model)
            ?: return out("No such model. There are: " + Which.all.joinToString(", ") { it.word })
        when (availability(which)) {
            FeatureStatus.AVAILABLE -> return out("${which.label} is ready already.")
            FeatureStatus.UNAVAILABLE -> return out("AICore doesn't offer ${which.label} to this app" + (problem(which)?.let { " ($it)" } ?: "") + ".")
        }
        out("asking AICore for ${which.label}…")
        try {
            download(which, out, progress)
        } catch (e: Exception) {
            return out("AICore couldn't fetch it: ${describe(e)}")
        }
        val ready = model(which)
        out(if (ready == null) "AICore finished, but says ${which.label} is ${STATUS[availability(which)]}."
            else "${which.label} is ready: ${ready.name ?: "unnamed"}, token limit ${ready.limit ?: "not reported"}. " +
                "It's in /model when Claude next starts (claude-offline ${which.word} in the Shell).")
    }

    /** How [prepare] went. */
    enum class Prepared { READY, TOO_BIG, FAILED }

    /**
     * Asks AICore for [which] when that costs next to nothing. A model the phone already has still
     * reads "not downloaded" to an app until the app asks for it once, and then it's ready at once
     * (the stable model, on a Pixel). But the same call on another phone is a download of gigabytes,
     * and how big is only said once it starts: more than [most] bytes, and this lets go of it
     * ([Prepared.TOO_BIG]), leaving the user to ask for it knowingly ([download]). What AICore said
     * there was to fetch, and whether the phone was online, is kept ([note]): whether this step
     * needs the network at all is something only a phone can show. (That note is for the owner's lab
     * work, through offline status; nothing in the app acts on it.)
     */
    fun prepare(which: Which, most: Long): Prepared {
        val c = client(which)
        var bytes: Long? = null
        val wasOnline = online()
        val result = try {
            within(PREPARE_MS, "offline-prepare") {
                runBlocking {
                    c.download().collect { status ->
                        when (status) {
                            is DownloadStatus.DownloadStarted -> { bytes = status.bytesToDownload; if (status.bytesToDownload > most) throw TooBig() }
                            is DownloadStatus.DownloadFailed -> throw status.e
                            else -> {}
                        }
                    }
                }
            }
            // AICore says the asking is over a moment before it says the model is there: seen on a Pixel 10 Pro,
            // where the stable model read "not downloaded" as the asking ended and "ready" seconds later.
            val until = System.currentTimeMillis() + SETTLE_MS
            while (availability(which) != FeatureStatus.AVAILABLE && System.currentTimeMillis() < until) Thread.sleep(500)
            if (availability(which) == FeatureStatus.AVAILABLE) Prepared.READY else Prepared.FAILED
        } catch (e: TooBig) {
            Prepared.TOO_BIG
        } catch (e: Throwable) {
            val why = if (e is java.util.concurrent.TimeoutException) "AICore didn't answer in ${PREPARE_MS / 1000} s" else describe(e)
            Log.w(TAG, "couldn't prepare ${which.id}: $why")
            Prepared.FAILED
        } finally {
            runCatching { c.close() }
        }
        val fetched = bytes?.let { "AICore said there were $it bytes to fetch" } ?: "AICore named nothing to fetch"
        val at = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())
        prefs(ctx).edit().putString("offline.note.${which.id}", when (result) {
            Prepared.READY -> "made ready on asking at $at, with the phone ${if (wasOnline) "online" else "OFFLINE"}: $fetched"
            // (Whether AICore goes on fetching a download this let go of, only its own word afterwards can show.)
            Prepared.TOO_BIG -> "a real download ($fetched, asked at $at, and let go of; AICore then said " +
                "\"${STATUS[availability(which)]}\"): ⋮ → Settings → Offline Model → Get… starts it"
            Prepared.FAILED -> "asking at $at didn't make it ready, with the phone ${if (wasOnline) "online" else "offline"}: $fetched"
        }).apply()
        return result
    }

    /** What happened when AICore was last asked to make [which] ready for this app, if it was: a lab note, for offline status. */
    fun note(which: Which): String? = prefs(ctx).getString("offline.note.${which.id}", null)

    private class TooBig : Exception()

    /** The model stopped without writing anything or calling a tool; the message is AICore's reason. */
    private class Empty(val why: String, val raw: Int, val head: String) : Exception(why)

    private val emptyReplies = java.util.concurrent.atomic.AtomicInteger()
    /** How often AICore has said it was busy (its quota for the app) and been asked again, since the app started. */
    private val busyReplies = java.util.concurrent.atomic.AtomicInteger()
    /** Whether each conversation was last told the phone was online: the latest few, by Claude Code's name for the session. */
    private val networkTold = object : LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 32
    }
    private val notesFor = object : LinkedHashMap<String, Map<String, String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, String>>?) = size > 32
    }
    /** The last summary the model wrote for Claude Code, as it wrote it (offline status has it). */
    @Volatile private var lastSummaryText = ""

    /**
     * Has AICore load [model] now, so that a session's first request isn't the one that waits for it
     * (two seconds on a Pixel 10 Pro, which Claude Code spends starting up anyway).
     */
    override fun warm(model: String) {
        val which = Which.named(model) ?: return
        val ready = model(which) ?: return
        runCatching { within(PREPARE_MS, "offline-warm") { runBlocking { ready.client.warmup() } } }
            .onFailure { Log.w(TAG, "couldn't warm ${which.id}: ${describe(it)}") }
    }

    /** For AICore's quick questions: an answer, or an exception if it doesn't come in [ASK_MS]. */
    private fun <T> ask(question: suspend () -> T): T = within(ASK_MS, "offline-ask") { runBlocking { question() } }

    /**
     * [work] on a thread of its own, and given up on from here after [ms] (TimeoutException), the thread left to end when
     * it does: AICore has been seen to leave a request unanswered (asked with the phone offline) far past any timeout a
     * coroutine could enforce, and whatever waited on it would wait as long.
     */
    private fun <T> within(ms: Long, name: String, work: () -> T): T {
        val task = java.util.concurrent.FutureTask(work)
        kotlin.concurrent.thread(name = name, isDaemon = true) { task.run() }
        try {
            return task.get(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        } finally {
            task.cancel(true)
        }
    }

    // ---------------- settings ----------------

    internal fun setting(key: String) = prefs(ctx).getString("offline.$key", null) ?: SETTINGS.getValue(key).first()

    init {
        // A setting kept at what is its default anyway is no choice: forgotten, so that a later default applies to it.
        val kept = prefs(ctx)
        // Nor is one for a setting there no longer is (notes, toolset, thinking).
        (SETTINGS.filter { (key, values) -> kept.getString("offline.$key", null) == values.first() }.keys +
            listOf("notes", "toolset", "thinking").filter { kept.contains("offline.$it") })
            .takeIf { it.isNotEmpty() }?.let { gone -> kept.edit().apply { gone.forEach { remove("offline.$it") } }.apply() }
    }

    override fun set(key: String, value: String): String {
        val allowed = SETTINGS[key] ?: return "No such setting. There are: " +
            SETTINGS.entries.joinToString("; ") { "${it.key} (${it.value.joinToString(", ")})" }
        // Back to whatever the default is, now and in later versions: nothing is kept for it. Nor for the default
        // named outright, which kept would stand as a choice the user never made.
        if (value == "default" || value == allowed.first()) {
            prefs(ctx).edit().remove("offline.$key").apply()
            return "$key is back to its default (${setting(key)})"
        }
        val fine = when (key) {
            "limit" -> value.toIntOrNull()?.let { it in ROOM..MOST_LIMIT } == true
            "temperature" -> value.toFloatOrNull()?.let { it in 0f..1f } == true
            else -> value in allowed
        }
        if (!fine) return when (key) {
            "limit" -> "limit can be auto, or a number of tokens from $ROOM (the least Claude Code works in) to $MOST_LIMIT"
            "temperature" -> "temperature can be auto, or a number from 0 to 1"
            else -> "$key can be: ${allowed.joinToString(", ")}"
        }
        prefs(ctx).edit().putString("offline.$key", value).apply()
        return "$key is now $value"
    }

    /** The context a request to [model] may fill, in tokens: what AICore reports, unless `offline set limit` says otherwise. */
    private fun limit(model: Model) = setting("limit").toIntOrNull()?.takeIf { it in ROOM..MOST_LIMIT } ?: model.limit
        ?: if (model.which.usual) UNKNOWN_LIMIT else UNKNOWN_PREVIEW_LIMIT

    /** Whether tools go to [model] as AICore's own function calling, or written into the prompt ([TextTools]). */
    private fun native(model: Model) = when (setting("tools")) {
        "native" -> true
        "text" -> false
        else -> Feature.FUNCTION_CALLING in model.features
    }

    /**
     * The model a session starts on when none is named: the one `offline set model` names, if it's
     * ready. Otherwise Google's default, if that has room for Claude Code (its documented stable
     * models don't; a Pixel 10 Pro's does), and failing that the ready model with the most context.
     */
    fun preferred(states: Map<Which, Int> = survey()): Which? {
        val ready = states.filterValues { it == FeatureStatus.AVAILABLE }.keys.mapNotNull { model(it) }
        Which.named(setting("model"))?.let { wanted -> if (ready.any { it.which == wanted }) return wanted }
        ready.firstOrNull { it.which == Which.default && limit(it) >= ROOM }?.let { return it.which }
        return ready.maxByOrNull { limit(it) }?.which
    }

    override fun status(): JSONObject {
        val installed = JSONArray()
        // Alongside the survey, for the same reason the survey asks about every model at once.
        val environment = java.util.concurrent.FutureTask { environment() }.also { kotlin.concurrent.thread(isDaemon = true) { it.run() } }
        val states = survey()
        val preferred = preferred(states)
        // The one a session would start on first: it's the order /model lists them in, and its "default".
        for ((which, state) in states.entries.sortedByDescending { it.key == preferred }) {
            val model = if (state == FeatureStatus.AVAILABLE) model(which) else null
            installed.put(JSONObject().put("id", which.id).put("word", which.word).put("stage", which.stageName)
                .put("label", which.label(model?.name)).put("status", STATUS[state] ?: "unknown ($state)")
                .put("problem", problem(which) ?: JSONObject.NULL).put("note", note(which) ?: JSONObject.NULL)
                .put("name", model?.name ?: JSONObject.NULL).put("token_limit", model?.limit ?: JSONObject.NULL)
                .put("features", JSONArray(model?.features.orEmpty().map { FEATURES[it] ?: "feature $it" })))
        }
        return JSONObject().put("models", installed).put("default", Which.default.id).put("on_screen", visible())
            .put("online", online()).put("configured", (preferred ?: Which.default).id)
            .put("environment", JSONArray(environment.get())).put("reporters", JSONArray(reporters())).put("trace", trace ?: JSONObject.NULL)
            .put("settings", JSONObject(SETTINGS.keys.associateWith { setting(it) }))
            // Those of them that have been set, as against left at their defaults.
            .put("settings_set", JSONArray(SETTINGS.keys.filter { prefs(ctx).contains("offline.$it") }))
            // Lab only: what a test may ask for with a request ([Chat.lab]), for tools/offline-lab.py to know what it can try.
            .put("lab", JSONArray(listOf("online", "caching")))
            .put("last_request", lastRequest ?: JSONObject.NULL).put("last_trimmed", lastTrimmed ?: JSONObject.NULL)
            .put("requests", answered.get()).put("requests_trimmed", cutDown.get())
            .put("summaries", summaries.get()).put("last_summary", lastSummary ?: JSONObject.NULL)
            .put("empty_replies", emptyReplies.get()).put("busy_replies", busyReplies.get())
            .put("in_progress", now?.json() ?: JSONObject.NULL).put("queued", queued.size)
    }

    // ---------------- answering ----------------

    override fun estimate(chat: Chat) = (chat.chars() / charsPerToken).toInt() + 16

    override fun online() = online.invoke()

    /**
     * Claude Code's tools as this model is shown them: its six everyday ones, each with a short description and only
     * the arguments a phone has a use for. (claude-offline offers Claude Code no others; this is for a request that
     * comes with more all the same.)
     */
    private fun condense(chat: Chat) = chat.condense(CORE_TOOLS, DESCRIPTION, LEAN_ARGUMENTS)

    /**
     * What the add-ons that are on have for this model (their libexec/offline-note-<word>.md), by the word each is
     * about. As they were when [chat]'s session first asked: its commands were put in place then (claude-offline), and
     * an add-on turned on or off since has changed neither.
     */
    private fun notes(chat: Chat): Map<String, String> {
        fun read() = java.io.File(ctx.filesDir, "libexec").listFiles().orEmpty()
            .filter { it.name.startsWith("offline-note-") && it.name.endsWith(".md") }.sortedBy { it.name }
            .associate { it.name.removePrefix("offline-note-").removeSuffix(".md") to runCatching { it.readText() }.getOrDefault("") }
        return chat.session?.let { synchronized(notesFor) { notesFor.getOrPut(it, ::read) } } ?: read()
    }

    /** [chat]'s size as the model it would go to counts it, without running the model; the estimate if AICore won't say. */
    override fun count(chat: Chat): Int {
        val model = (Which.named(chat.model) ?: latest ?: preferred())?.let { model(it) } ?: return estimate(chat)
        condense(chat)
        chat.unclutter()
        chat.notes(notes(chat))
        chat.network(chat.lab["online"]?.toBooleanStrictOrNull() ?: online())
        return count(model, request(chat, model, native(model), 256)) ?: estimate(chat)
    }

    // Claude Code may have given up while this waited its turn (Esc, and the same thing asked again).
    override fun answer(chat: Chat, reply: Reply) = exclusive(Progress(chat.model), skip = { reply.gone }) { answerNow(chat, reply) }

    /**
     * Runs [work] once AICore is free, after whatever was asked of it first: [progress] waits in [queued] until then,
     * and is what's [now] in progress while [work] runs, with the screen kept on ([busy]). Nothing runs if [skip]
     * says so once it's this one's turn.
     */
    private inline fun exclusive(progress: Progress, skip: () -> Boolean = { false }, work: () -> Unit) {
        queued += progress
        queue.lock()
        try {
            queued -= progress
            if (skip()) return
            now = progress
            busy(true)
            work()
        } finally {
            if (now === progress) { now = null; busy(false) }
            queue.unlock()
        }
    }

    /**
     * A request being answered, for offline status: a long prompt takes the model most of a minute to
     * read before it writes a word, and from Claude Code that looks the same as a request that's stuck.
     */
    private class Progress(val model: String) {
        val since = System.currentTimeMillis()
        @Volatile var doing = "waiting for the model to be free"
        @Volatile var tokens = 0
        @Volatile var reading = 0L       // when the model was handed the prompt
        @Volatile var firstWord = 0L     // when it wrote its first
        val written = java.util.concurrent.atomic.AtomicInteger()
        @Volatile var tries = 0

        fun json(): JSONObject = JSONObject().put("model", model).put("doing", doing).put("seconds", (System.currentTimeMillis() - since) / 1000)
            .put("tokens", tokens).put("written_chars", written.get()).put("tries", tries)
            .put("first_word_ms", if (firstWord > 0) firstWord - reading else JSONObject.NULL)
            .put("reading_seconds", if (reading > 0 && firstWord == 0L) (System.currentTimeMillis() - reading) / 1000 else JSONObject.NULL)
    }

    @Volatile private var now: Progress? = null
    private val queued: MutableSet<Progress> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * What the model is doing with a request, in a line, once that has gone on for a couple of seconds: every
     * wait looks the same in Claude Code (its spinner), whether the model is reading a long prompt, waiting for
     * the app to be on screen, or being held back by Android's quota. Null when there's nothing to say. Asks AICore nothing.
     */
    fun progress(): String? {
        val p = now ?: return null
        if (System.currentTimeMillis() - p.since < 2000) return null
        val doing = p.doing.removePrefix("the model is ").let { if (it == "reading the prompt" && p.tokens > 0) "reading ${"%,d".format(p.tokens)} tokens" else it }
        val waiting = queued.size.let { if (it == 0) "" else " · $it waiting" }
        return "Phone's model: $doing$waiting"   // no seconds: Claude Code counts them, from a moment this can't know
    }

    /** Whether [which] is ready and has the context Claude Code needs ([ROOM]). Asks AICore: off the main thread. */
    fun roomy(which: Which): Boolean = model(which)?.let { limit(it) >= ROOM } == true

    /** [which]'s context in tokens, if it's ready. */
    fun context(which: Which): Int? = model(which)?.let { limit(it) }

    private fun answerNow(chat: Chat, reply: Reply) {
        // A request that names one of AICore's models gets it. Any other name (nano-background, which is
        // what Claude Code's background requests are given, so they follow /model) gets the model the
        // session last used: AICore keeps one loaded. Failing that, the one a session would start on ([preferred]).
        val which = Which.named(chat.model)?.also { latest = it }
            ?: latest?.takeIf { model(it) != null } ?: preferred() ?: Which.default
        // (Not an error Claude Code tries again by itself: asking again won't make the model ready.)
        val model = model(which) ?: return reply.error("invalid_request_error", "${which.label} isn't ready on this phone " +
            "(AICore says: ${STATUS[availability(which)]}). /model lists the models that are; ⋮ → Settings → Offline Model → Get… downloads one.")
        // Claude Code compacting the conversation: a job cut down to this model's size ([Chat.summarise]).
        val summarising = chat.summarise(SUMMARY_WORDS)
        val native = native(model)
        condense(chat)
        val advice = chat.unclutter()
        val toldOnline = chat.lab["online"]?.toBooleanStrictOrNull() ?: online()
        if (!summarising) chat.notes(notes(chat))
        chat.network(toldOnline)
        // And once more, after the user's words, when a conversation that was offline finds the phone back online.
        // (Of the session's own requests, the ones with tools: its asides to the model, for a title and the like,
        // come under the same name, and one of those told would leave the conversation itself untold.)
        val noted = !summarising && chat.tools.isNotEmpty() && chat.session?.let { id ->
            synchronized(networkTold) {
                val before = networkTold[id]
                // What the conversation was last told stays as it is until the model can be told otherwise: a
                // connection that comes back in the middle of a run of tool calls is said at the user's next words.
                val said = before == false && toldOnline && chat.backOnline()
                if (before == null || before == toldOnline || said || !toldOnline) networkTold[id] = toldOnline
                said
            }
        } == true
        // Claude Code's own notes go ahead of what each turn says, so that what the model reads last is what it's to answer.
        chat.asidesFirst()
        // As Claude Code sent it (its tools' descriptions apart): what offline status sets what was sent against.
        val received = estimate(chat)
        val turns = chat.turns.size
        val limit = limit(model)
        // The files Claude Code puts back after compacting get an eighth of the context between them.
        chat.capRestored((limit / 8 * charsPerToken).toInt())
        val maxOutput = if (summarising) minOf(SUMMARY_TOKENS, limit / 4) else minOf(chat.maxTokens, MAX_OUTPUT, limit / 4)
        // Claude Code's /effort, which for Claude is how hard to think, here is whether to: AICore has thinking
        // on or off and nothing between, so the upper levels turn it on. Never for a summary, which is to be quick.
        val thinking = !summarising && Feature.THINKING_MODE in model.features && chat.effort in THINKS
        var budget = limit - maxOutput - MARGIN
        var tries = 0
        var empties = 0
        var busies = 0
        while (true) {
            // By the model's own count, before anything is cut: characters to a token run from under three
            // (JSON, code) to over five (plain prose), and going by a guess cut tool results that would
            // have fitted. Only when AICore won't count is the estimate what decides.
            var request = request(chat, model, native, maxOutput, thinking)
            var tokens = count(model, request)
            var fits: Boolean
            if (tokens == null) {
                fits = chat.fit(budget, summarising, ::estimate)
                request = request(chat, model, native, maxOutput, thinking)
            } else {
                var counted: Int = tokens
                // A small request's count is mostly the fixed cost of a request: only a real one teaches the estimate.
                if (counted >= CALIBRATE) charsPerToken = (chat.chars().toDouble() / counted).coerceIn(1.5, 6.0)
                var passes = 0
                while (counted > budget && passes++ < 3) {
                    // Over: cut by this request's own measure of characters to a token, to a little under
                    // the budget (the fixed cost isn't in that measure), and count again.
                    val ratio = chat.chars().toDouble() / counted
                    val size = chat.chars()
                    chat.fit(budget - budget / 20, summarising) { (it.chars() / ratio).toInt() }
                    if (chat.chars() == size) break   // nothing more that may be left out
                    request = request(chat, model, native, maxOutput, thinking)
                    counted = count(model, request) ?: (chat.chars() / ratio).toInt()
                }
                tokens = counted
                fits = counted <= budget
            }
            // Nothing is left out to make it fit beyond what [Chat.fit] tells the model of: Claude Code is
            // told, in Anthropic's own words for it, and tells the user to /compact or /clear.
            if (!fits) return reply.error("invalid_request_error",
                "prompt is too long: ${tokens ?: estimate(chat)} tokens > $budget maximum")
            reply.start(tokens ?: estimate(chat))
            now?.let { it.tokens = tokens ?: estimate(chat); it.tries = tries; it.doing = "waiting for the app to be on screen" }
            if (!awaitScreen(reply)) return
            now?.let { it.doing = "the model is reading the prompt"; it.reading = System.currentTimeMillis(); it.firstWord = 0 }
            val error = try {
                val sent = tokens ?: estimate(chat)
                val began = System.currentTimeMillis()
                val firstWord = generate(model, request, native, reply, sent, chat.tools, chat.takeIf { summarising }, again = empties == 0)
                return record(chat, Outcome(which = which, received = received, turns = turns, sent = sent, limit = limit,
                    firstWordMs = firstWord, totalMs = System.currentTimeMillis() - began, written = reply.written, summary = summarising,
                    thinking = thinking, thoughts = reply.thoughts, empties = empties, advice = advice, busies = busies,
                    toldOnline = toldOnline, noted = noted))
            } catch (e: Empty) {
                empties++
                emptyReplies.incrementAndGet()
                Log.w(TAG, "the model answered nothing (${e.message}): asking again")
                now?.doing = "asking again: the model answered nothing"
                // The same prompt would mostly get the same nothing: it's told what happened and what's wanted.
                chat.turns.lastOrNull()?.takeIf { it.user }?.pieces?.add(Piece.Text(NUDGE))
                continue
            } catch (e: Stuck) {
                Log.w(TAG, "the model stopped responding (${e.message})")
                return reply.error("api_error", "The phone's model stopped responding (${e.message}). Nothing was lost: send your " +
                    "message again. If it keeps happening, ⋮ → Quit, and open the app again.")
            } catch (e: CancellationException) {
                return   // the client went away
            } catch (e: Exception) {
                e
            }
            if (reply.gone) return
            val code = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<GenAiException>().firstOrNull()?.errorCode
            Log.w(TAG, "generate failed (AICore error $code)", error)
            now?.doing = when (code) {
                GenAiException.ErrorCode.BUSY -> "waiting to ask again: Android is limiting how much the model is used (AICore's quota)"
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> "asking again: the app wasn't on screen"
                GenAiException.ErrorCode.REQUEST_TOO_LARGE, COMPUTE_ERROR -> "asking again with less: AICore refused the size"
                else -> "AICore failed (error ${code ?: "unknown"})"
            }
            // Once the client has part of an answer, a second attempt would repeat it.
            val again = !reply.answered && ++tries <= RETRIES
            when (code) {
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> if (again) { Thread.sleep(1000); continue }
                // AICore's quota for the app, mostly: it's asked again after a wait, and that it happened is kept
                // (offline status, offline check), since from outside it's only a request that took seconds longer.
                GenAiException.ErrorCode.BUSY -> if (again) { busies++; busyReplies.incrementAndGet(); Thread.sleep(2000L * tries); continue }
                // The limit AICore reported (or we assumed) was too generous for this request. Past its limit
                // the preview answers with a plain compute error (seen at 46,847 tokens against 32,768).
                GenAiException.ErrorCode.REQUEST_TOO_LARGE, COMPUTE_ERROR -> if (again) { budget = budget * 3 / 4; continue }
            }
            return reply.error(if (code == GenAiException.ErrorCode.BUSY) "overloaded_error" else "api_error", explain(code, error, small = received < limit / 2))
        }
    }

    /** AICore refuses an app that isn't on screen, so wait for Airplane Mode Code to be. False if the client gave up first. */
    private fun awaitScreen(reply: Reply): Boolean {
        val start = System.currentTimeMillis()
        val until = start + OFF_SCREEN_MS
        var told = false
        while (!visible()) {
            if (reply.gone) return false
            // Long enough off screen that it wasn't a glance at another app: the user is told the work has stopped.
            if (!told && System.currentTimeMillis() > start + AWAY_MS) { told = true; runCatching { away() } }
            if (System.currentTimeMillis() > until) {
                reply.error("api_error", "Waited ${OFF_SCREEN_MS / 60_000} minutes for the app to be on screen, then gave up: the phone's model " +
                    "only works while the app is open. Nothing was lost: send your message again, and keep the app open until it answers.")
                return false
            }
            Thread.sleep(300)
        }
        return true
    }

    /** Runs [request] and passes what the model writes to [reply] as it comes: text, then any tool calls. */
    private fun generate(model: Model, request: GenerateContentRequest, native: Boolean, reply: Reply, inputTokens: Int, tools: List<Tool>,
                         summarised: Chat? = null, again: Boolean = false): Long {
        // A summary goes to Claude Code whole, in the form it takes one in ([Chat.summary]); it shows none of it as it's written anyway.
        val whole = if (summarised != null) StringBuilder() else null
        val started = System.currentTimeMillis()
        var firstWord = 0L
        val calls = Collections.synchronizedList(mutableListOf<Piece.Call>())
        val order = ThoughtsFirst(reply)
        val out: (String) -> Unit = { text -> whole?.append(text) ?: order.text(text) }
        val scanner = if (native) null else TextTools.Scanner(out)
        // The model's own call markup comes out of the text first, whichever way tools were offered.
        val markup = CallMarkup { text -> scanner?.feed(text) ?: out(text) }
        var streamed = false
        // What the model wrote before any of it was taken for call markup: a reply of nothing may have been one of markup.
        val raw = StringBuilder()
        var rawChars = 0
        val response = watched(reply) { heard, over ->
            model.client.generateContent(request, object : StreamingCallback {
                override fun onNewText(text: String) {
                    if (over()) return
                    heard()
                    if (firstWord == 0L) firstWord = System.currentTimeMillis() - started
                    now?.let { if (it.firstWord == 0L) it.firstWord = System.currentTimeMillis(); it.doing = "the model is writing"; it.written.addAndGet(text.length) }
                    streamed = true
                    synchronized(markup) { rawChars += text.length; if (raw.length < 300) raw.append(text.take(300 - raw.length)); markup.feed(text) }
                }

                override fun onNewFunctionCall(call: FunctionCall) {
                    if (over()) return
                    heard()
                    if (firstWord == 0L) firstWord = System.currentTimeMillis() - started
                    calls += piece(call)
                }

                override fun onNewThought(thought: String) {
                    if (over()) return
                    heard()
                    if (firstWord == 0L) firstWord = System.currentTimeMillis() - started
                    now?.let { if (it.firstWord == 0L) it.firstWord = System.currentTimeMillis(); it.doing = "the model is thinking" }
                    order.thought(thought)
                }
            })
        }
        val candidate = response.candidates.firstOrNull()
        // Whatever the callback wasn't given (some responses arrive whole) is in the response itself.
        if (!streamed) candidate?.text?.takeIf { it.isNotEmpty() }?.let { rawChars = it.length; raw.append(it.take(300)); markup.feed(it) }
        if (calls.isEmpty()) candidate?.functionCalls?.forEach { calls += piece(it) }
        // What AICore handed over as calls is the same thing as the markup: one or the other, not both.
        val written = markup.finish()
        if (calls.isEmpty()) calls += written
        scanner?.finish()?.let { calls += it }
        order.finish()
        if (summarised != null && whole != null) {
            // Asked for a summary, a call is no answer: it's dropped, and what the model wrote stands.
            calls.clear()
            lastSummaryText = whole.toString().trim().take(1500)
            reply.text(summarised.summary(whole.toString().ifBlank { "(The on-device model wrote no summary.)" }))
        }
        // The model sometimes stops without a word or a call. Where that was looked into it
        // had given its answer through a command, an echo, and been handed what the command printed: the
        // same request got nothing every time. So it's asked once more, told what happened, before nothing
        // is the answer. Heading it off, with a line after every tool's result saying to carry on, was tried
        // and taken out: the model then answered after the first result of a task that needed six.
        if (calls.isEmpty() && !reply.answered) {
            val why = FINISH[candidate?.finishReason] ?: "no reason given"
            if (again) throw Empty(why, rawChars, raw.toString())
            reply.text("(The on-device model gave no answer, asked twice: it stopped without writing anything. AICore's reason: $why.)")
        }
        val named = calls.toList().named(tools)
        named.forEach(reply::call)
        reply.finish(
            when {
                named.isNotEmpty() -> "tool_use"
                candidate?.finishReason == Candidate.FinishReason.MAX_TOKENS -> "max_tokens"
                else -> "end_turn"
            }, inputTokens)
        return if (firstWord == 0L) System.currentTimeMillis() - started else firstWord
    }

    /** AICore gave no sign of life for longer than a model takes over anything; the message says for how long. */
    private class Stuck(message: String) : Exception(message)

    /**
     * Runs one request to the model, on a thread of its own, and waits for it from here: so that it can be
     * walked away from. AICore has been seen to leave a call unanswered for good ([prepare]), and one that did
     * that to a request would hold up every request after it, with nothing the user could do but stop the app.
     * [work] is given something to call at each sign of life, and a way to ask whether it's been given up on.
     * It's given up on when the client has gone ([Reply.gone]: a CancellationException), and when the model has
     * been silent longer than it ever is ([Stuck]): [FIRST_WORD_MS] before its first word, [STALL_MS] between words.
     */
    private fun <T> watched(reply: Reply, work: suspend (heard: () -> Unit, over: () -> Boolean) -> T): T {
        val last = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val words = java.util.concurrent.atomic.AtomicBoolean()
        val over = java.util.concurrent.atomic.AtomicBoolean()
        val task = java.util.concurrent.FutureTask {
            runBlocking { work({ last.set(System.currentTimeMillis()); words.set(true) }, { over.get() }) }
        }
        // Cancelling interrupts the thread, which ends runBlocking and with it the call, if AICore is listening.
        fun giveUp() { over.set(true); task.cancel(true) }
        reply.onGone = ::giveUp
        kotlin.concurrent.thread(name = "offline-generate", isDaemon = true) { task.run() }
        try {
            while (true) {
                try {
                    return task.get(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (e: java.util.concurrent.TimeoutException) {
                    // still at it
                } catch (e: java.util.concurrent.ExecutionException) {
                    throw e.cause ?: e
                }
                if (reply.gone) throw CancellationException("the client went away")
                val quiet = System.currentTimeMillis() - last.get()
                if (quiet > if (words.get()) STALL_MS else FIRST_WORD_MS)
                    throw Stuck(if (words.get()) "nothing more for ${quiet / 1000} s, part-way through its answer" else "not a word in ${quiet / 60_000} minutes")
            }
        } finally {
            reply.onGone = null
            giveUp()
        }
    }

    /** The last request answered, and the last that had to be cut down to fit, for offline status. */
    @Volatile private var lastRequest: JSONObject? = null
    @Volatile private var lastTrimmed: JSONObject? = null
    private val answered = java.util.concurrent.atomic.AtomicInteger()
    private val cutDown = java.util.concurrent.atomic.AtomicInteger()
    /** Claude Code's compactions, answered as the short job [Chat.summarise] makes of them: how many, and the last. */
    private val summaries = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var lastSummary: JSONObject? = null

    /** What became of a request that was answered, for [record]: the counts are tokens unless they say otherwise. */
    private data class Outcome(
        val which: Which,
        /** The request's size as Claude Code sent it (its tools' descriptions apart), before anything was cut. */
        val received: Int,
        val turns: Int,
        /** Its size as the model was given it. */
        val sent: Int,
        val limit: Int,
        val firstWordMs: Long,
        val totalMs: Long,
        /** What the model wrote, in characters. */
        val written: Int,
        /** Whether it was Claude Code's request to compact the conversation ([Chat.summarise]). */
        val summary: Boolean,
        val thinking: Boolean,
        /** What the model thought, in characters. */
        val thoughts: Int,
        /** How often the model answered nothing and was asked again. */
        val empties: Int,
        /** Characters of Claude Code's advice written for Claude that were left out ([Chat.unclutter]). */
        val advice: Int,
        /** How often AICore said it was busy and was asked again after a wait. */
        val busies: Int,
        /** Whether the model was told the phone is online. */
        val toldOnline: Boolean,
        /** Whether it was told, after the user's words, that the phone is back online ([Chat.backOnline]). */
        val noted: Boolean,
    )

    /**
     * Notes what a request came to. Claude Code isn't told when the bridge cuts a long tool result to fit
     * (the model is, in the result itself), and its own /context counts what it sent, not what the model
     * was given: this is where the difference can be seen.
     */
    private fun record(chat: Chat, outcome: Outcome): Unit = with(outcome) {
        val left = chat.turns.flatMap { it.pieces }.filter { it in chat.trimmed.cut }
        val entry = JSONObject().put("at", java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()))
            .put("model", which.id).put("received_tokens", received).put("sent_tokens", sent).put("limit", limit).put("system_chars", chat.system.length).put("advice_chars", advice).put("busy_retries", busies).put("told_online", toldOnline).put("told_back_online", noted)
            .put("turns", turns).put("turns_dropped", chat.trimmed.turns)
            .put("results_cut", left.count { it is Piece.Result }).put("messages_cut", left.count { it is Piece.Text })
            .put("system_cut", chat.trimmed.system).put("restored_cut", chat.trimmed.restored)
            .put("trimmed", chat.trimmed.any).put("first_word_ms", firstWordMs)
            .put("total_ms", totalMs).put("written_chars", written).put("summary", summary)
            .put("effort", chat.effort ?: JSONObject.NULL).put("thinking", thinking).put("thought_chars", thoughts)
            .put("asked_again", empties).put("images", chat.turns.flatMap { it.pieces }.count { it is Piece.Image })
            .put("prefix_cache", models[which]?.let { cached(chat, it, native(it), thinking, if (setting("images") == "off") 0 else chat.turns.sumOf { t -> t.pieces.count { p -> p is Piece.Image } }) } ?: false)
        answered.incrementAndGet()
        if (summary) { summaries.incrementAndGet(); lastSummary = entry.put("text", lastSummaryText) }
        lastRequest = entry
        if (chat.trimmed.any) { cutDown.incrementAndGet(); lastTrimmed = entry }
    }

    /** [request]'s size as the model counts it, or null if AICore won't say. */
    internal fun count(model: Model, request: GenerateContentRequest): Int? =
        runCatching { ask { model.client.countTokens(request) }.totalTokens }.getOrNull()?.takeIf { it > 0 }

    /** What went wrong, for the user. [small]: the request as it arrived, before any cutting, was under half the model's limit. */
    private fun explain(code: Int?, error: Throwable, small: Boolean): String = when (code) {
        GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> "The answer was cut off because the app left the screen: the phone's " +
            "model only works while the app is open. Keep it open and send: continue"
        GenAiException.ErrorCode.BUSY -> "Android is limiting how much the app may use the phone's model right now (AICore's " +
            "quota for an app). Nothing was lost: wait a minute, then send your message again. (offline status says more.)"
        GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> "Android's battery allowance for the phone's model is used " +
            "up for now (AICore's quota for an app); it comes back by itself. Nothing was lost. (offline status says more.)"
        // AICore now and then fails like this, several times running, on a request nowhere near the limit, which then
        // goes through when it's sent again (seen at 2,000 characters): that isn't the conversation's length.
        COMPUTE_ERROR if small -> "The phone's model failed on this request (AICore's compute error), though it was far from " +
            "too long. Nothing was lost: send your message again. If it keeps happening, ⋮ → Quit, and open the app again."
        GenAiException.ErrorCode.REQUEST_TOO_LARGE, COMPUTE_ERROR -> "The conversation is too long for the on-device model even after " +
            "trimming. /compact or /clear, or lower the limit: offline set limit <tokens>."
        GenAiException.ErrorCode.NOT_AVAILABLE, GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE, GenAiException.ErrorCode.AICORE_INCOMPATIBLE ->
            "AICore can't run this model right now (error $code). Update AICore in the Play Store, and check the model is " +
                "downloaded in the AICore app."
        else -> "AICore failed (error ${code ?: "unknown"}): ${error.message ?: error}"
    }

    // ---------------- offline test ----------------

    /**
     * Finds out what the models on this phone really take, since Google's documentation and the
     * preview differ: which are there, their limits, how fast a long prompt is read, where the
     * context actually ends, and whether tool calls come back, as function calls and as text.
     */
    override fun test(out: (String) -> Unit) =
        exclusive(Progress("offline test").also { it.doing = "offline test is trying the models out" }) { SelfTest(this, out).run() }


    companion object {
        /** The least context Claude Code can work in: a first request, a reply and a few steps of work. */
        internal const val ROOM = 8_000
        /** AICore's word on a model ([FeatureStatus]), as offline status says it. */
        internal val STATUS = mapOf(
            FeatureStatus.UNAVAILABLE to "unavailable", FeatureStatus.DOWNLOADABLE to "not downloaded",
            FeatureStatus.DOWNLOADING to "downloading", FeatureStatus.AVAILABLE to "ready",
        )
        /** What a model can do ([Feature]), as offline status says it. */
        internal val FEATURES = mapOf(
            Feature.SYSTEM_PROMPT to "system prompt", Feature.THINKING_MODE to "thinking", Feature.PREFIX_CACHING to "prefix caching",
            Feature.STRUCTURED_OUTPUT to "structured output", Feature.FUNCTION_CALLING to "function calling",
        )

        private const val TAG = "offline"
        internal const val AICORE = "com.google.android.aicore"
        private const val REPORTERS = "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery"
        private const val TRACE_LINES = 40
        private const val PREPARE_MS = 60_000L
        /** How long after asking AICore for a model it's given to say the model is there. */
        private const val SETTLE_MS = 15_000L
        /** What the model is told when it's asked again after answering nothing. */
        private const val NUDGE = "(You answered with nothing at all. Carry on from where things stand: answer the user, or call the tool you need next.)"
        /** The levels of Claude Code's /effort at which the model thinks first: the upper three of its five. */
        private val THINKS = setOf("high", "xhigh", "max")
        /** A request big enough for its count to say how many characters make a token. */
        private const val CALIBRATE = 2000
        /** A compaction summary's length: enough to carry on from, and seconds to write, not minutes. */
        private const val SUMMARY_WORDS = 300
        private const val SUMMARY_TOKENS = 700
        /** The most `offline set limit` takes: far past any model AICore has, and short of nonsense. */
        private const val MOST_LIMIT = 1_000_000
        /** AICore's "inference failed: compute error", which has no name in ML Kit's own list. */
        private const val COMPUTE_ERROR = 5
        private const val ASK_MS = 20_000L
        /** How long a request waits for Airplane Mode Code to come back on screen: a little less than Claude Code waits for an answer (claude-offline's API_TIMEOUT_MS), so that the bridge's own word on it is what the user reads. */
        private const val OFF_SCREEN_MS = 25 * 60_000L
        /**
         * How long the model may be silent before it's taken to have hung ([watched]): before its first word, which
         * a long prompt on the slowest model seen comes within a minute of (and a reply that arrives whole, a few more);
         * and between one word and the next, which it has never been seen to take a second over.
         */
        private const val FIRST_WORD_MS = 10 * 60_000L
        /** How long a request waits off screen before the user is told it has stopped. */
        private const val AWAY_MS = 3_000L
        private const val STALL_MS = 3 * 60_000L
        private const val RETRIES = 5
        /**
         * The context assumed when AICore doesn't report one: Google's documented figure for the stable
         * models, and a cautious one for the preview's, which take several times that. A guess that's
         * too high is found out by AICore refusing the request, and the next try is smaller.
         */
        private const val UNKNOWN_LIMIT = 4000
        private const val UNKNOWN_PREVIEW_LIMIT = 16000
        /** The most one reply may be: the AICore app's own default. */
        private const val MAX_OUTPUT = 4096
        /** Tokens kept free for what the model adds around a request (turn markers, the tool format). */
        private const val MARGIN = 256
        /** A tool description's share of the prompt, in characters. */
        private const val DESCRIPTION = 600
        /**
         * Claude Code's tools that work with no network and that a small model can keep straight: the six that
         * claude-offline starts Claude Code with (its --tools), which change together with these.
         */
        private val CORE_TOOLS = setOf("Bash", "Read", "Edit", "Write", "Glob", "Grep")
        /** What `offline set` changes; the first of each is what it is when nothing is set. */
        private val SETTINGS = mapOf(
            // The model Claude starts on when none is named, until /model picks another (offline set model forgets the pick /model had saved).
            "model" to listOf("auto") + Which.all.map { it.word },
            // The context a request may fill, in tokens: what AICore reports (auto), or a number.
            "limit" to listOf("auto"),
            // The rest are lab knobs, for trying things out (tools/offline-lab.py, offline check), not for everyday use.
            // How tools reach the model: AICore's function calling where the model has it, or as text.
            "tools" to listOf("auto", "native", "text"),
            // Whether AICore keeps its reading of the system prompt and tools between requests, where the model can.
            "caching" to listOf("auto", "off"),
            // The model's sampling temperature: its own (auto), or a number from 0 to 1.
            "temperature" to listOf("auto"),
            // Whether pictures in a conversation go to the model, or a line saying one was there.
            "images" to listOf("auto", "off"),
        )
        /** Why the model stopped, as AICore names it. */
        private val FINISH = mapOf(Candidate.FinishReason.STOP to "it finished", Candidate.FinishReason.MAX_TOKENS to "it ran out of output tokens",
            Candidate.FinishReason.OTHER to "another reason, which AICore doesn't name")
    }
}
