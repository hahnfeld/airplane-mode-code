package app.airplanemodecode.module

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.airplanemodecode.Diagram
import app.airplanemodecode.Sandbox
import app.airplanemodecode.Step
import app.airplanemodecode.prefs
import app.airplanemodecode.module.dev.AppDevelopment
import app.airplanemodecode.module.offline.OfflineModel
import app.airplanemodecode.module.phone.PhoneUse

/**
 * An optional part of Airplane Mode Code, off until the user turns it on in ⋮ → Settings. The base app runs
 * Claude Code; a module adds one kind of reach on top: Phone Use, App Development, Offline Model.
 *
 * Each one is a package under app/airplanemodecode/module/ plus a folder under assets/modules/<id>/:
 *   bin/        helpers, in /usr/local/bin (on PATH) only while it's on
 *   libexec/    other files it needs in the sandbox (/usr/local/libexec), likewise
 *   brief.md    what Claude is told about it, added to Claude's brief while it's on
 * The base goes through [Modules], and a module plugs in by overriding what it needs here. The one
 * exception is Phone Use, which the base names where it needs its parts: its Shizuku (ShizukuBridge)
 * for adb-shell commands of the app's own (Settings, ProcessGuard), and its phone screen window
 * (PhoneScreenActivity) for the terminal's keyboard. The iOS app's module protocol has the same shape.
 */
interface Module {
    /** Its folder under assets/modules/, and how settings remember it. */
    val id: String
    /** Its name in ⋮ → Settings. */
    val title: String
    /** What it lets Claude do, in a few words, for Claude's brief while it's off. */
    val blurb: String
    /** What it does, for the user: a few words under its name in Settings. */
    val about: String
    /** Its glyph in Settings (a res/drawable). */
    val icon: Int

    /** What the user should know before turning it on (what Claude can then do, what setup takes): asked first, from off; null for nothing. */
    val warning: String? get() = null

    /**
     * Why it can't work on this phone at all, in a line for the user; null if it can. Then Settings says it's not available
     * and won't turn it on (a tap shows this). Main thread: no waiting.
     */
    fun unavailable(ctx: Context): String? = null

    fun available(ctx: Context) = unavailable(ctx) == null

    /**
     * Manifest components only it uses, on only while the module is: an accessibility service the
     * user never wanted doesn't sit in Settings. They're android:enabled="false" in the manifest until then.
     */
    val components: List<Class<*>> get() = emptyList()

    /** Directories it adds to PATH, after Alpine's own and before Android's /system/bin. */
    val path: List<String> get() = emptyList()

    /** Lines (`export …; `) it adds to every session's shell prelude while it's on. */
    val prelude: String get() = ""

    /** Request files in /root/.app-requests it answers (see SessionService), only while it's on. */
    val requests: Set<String> get() = emptySet()

    /**
     * One of its [requests], with the file's contents (the file is gone by now). On SessionService's
     * FileObserver thread, which every request shares: hand anything slow to a thread of its own.
     */
    fun onRequest(ctx: Context, name: String, text: String) {}

    // ---- turning it on and off (⋮ → Settings) ----

    /**
     * What turning it on involves, as the rows of its checklist ([Checklist]): what the app installs
     * (it's on already by then, so its helpers are in place) and what only the user can grant. Asked
     * each time it's turned on, so a row that's already done is simply ticked.
     */
    fun steps(ctx: Context, sandbox: Sandbox): List<Step>

    /** What its checklist draws over its rows: what it connects, lit as the rows are done. */
    val diagram: Diagram? get() = null

    /** Shown once its checklist is done: a line on what it does now, then up to three short hints, a line each; null for none. */
    val summary: String? get() = null

    /**
     * A line for under the terminal while it has something worth saying (Offline Model: what the phone's model
     * is doing with a request); null when not. Asked on the main thread about once a second: no waiting in it.
     */
    fun status(ctx: Context): String? = null

    /** Whether its checklist has nothing left but optional rows. */
    fun isReady(ctx: Context, sandbox: Sandbox) = steps(ctx, sandbox).all { it.optional || it.done() }

    /** Says what turning it off can also delete, and about how much; null if nothing. */
    fun downloads(sandbox: Sandbox): String? = null

    /** Deletes what [downloads] describes. Off the main thread. */
    fun deleteDownloads(ctx: Context, sandbox: Sandbox, log: (String) -> Unit) {}

    /** Ends what it's running and any switch of its own (Shizuku): it's being turned off. */
    fun turnedOff(ctx: Context) = stop(ctx)

    // ---- while it's on ----

    /** SessionService has started, or it was just turned on: anything that should run while sessions do. */
    fun start(ctx: Context) {}

    /** ⋮ → Quit: end anything it's running. Asked of every module, on or off. */
    fun stop(ctx: Context) {}

    /** The app is back on screen (from Settings, say): anything it should look at again. */
    fun onResume(activity: Activity) {}

    /**
     * What the Claude tab runs in place of Claude Code's own start (a /bin/sh command line), or null
     * for the usual. Asked each time Claude starts, off the main thread. Offline Model answers when
     * Claude should run on the phone's model.
     */
    fun claude(ctx: Context): String? = null

    /** The config dir under the sandbox's /root where the Claude Code it starts ([claude]) keeps its conversations; null if it keeps none. */
    val sessions: String? get() = null

    /**
     * The command line that picks up one of its own past conversations (one in [sessions]), given what Claude Code
     * needs added for it ([args]); null to start Claude the usual way. Off the main thread.
     */
    fun resume(ctx: Context, args: String): String? = null

    /**
     * Its own entries, on a screen of its own that its row in ⋮ → Settings opens while it's on. Asked on
     * the main thread. Mostly alternatives, one of them in force, which take effect when Claude next starts:
     * the app offers to restart it. One with [Choice.restart] false is something to do, there and then.
     */
    fun choices(ctx: Context): List<Choice> = emptyList()
}

/**
 * One of a module's entries in Settings: its label, whether it's the alternative in force, and
 * choosing it. [restart] says the choice only counts once Claude starts again; false for an action,
 * which has a glyph ([icon], a res/drawable) where an alternative has its radio button. [heading]: a group's heading,
 * drawn above it.
 */
class Choice(val title: String, val chosen: Boolean, val restart: Boolean = true, val icon: Int? = null, val heading: String? = null,
             val choose: () -> Unit)

/** The modules, which are on, and switching them. */
object Modules {
    /** In the order Settings lists them. */
    val all: List<Module> = listOf(PhoneUse, AppDevelopment, OfflineModel)

    private const val KEY = "modules"

    fun enabled(ctx: Context): List<Module> {
        val ids = prefs(ctx).getStringSet(KEY, emptySet()).orEmpty()
        return all.filter { it.id in ids }
    }

    fun isOn(ctx: Context, module: Module) = module in enabled(ctx)

    /** What the Claude tab should run in place of Claude Code's own start, if a module that's on says so. */
    fun claude(ctx: Context) = enabled(ctx).firstNotNullOfOrNull { it.claude(ctx) }

    /** What the modules that are on have to say under the terminal ([Module.status]). */
    fun status(ctx: Context) = enabled(ctx).firstNotNullOfOrNull { it.status(ctx) }

    /** The module that answers request file [name], if one is on. */
    fun answering(ctx: Context, name: String) = enabled(ctx).find { name in it.requests }

    /** Every module's request file names, on or off: a request for one that's off is dropped. */
    val requests get() = all.flatMap { it.requests }.toSet()

    /** Turns [module] on or off: the setting, its components, then [Module.start] or [Module.turnedOff]. Its files follow at the next session start. */
    fun set(ctx: Context, module: Module, on: Boolean) {
        val ids = prefs(ctx).getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        if (on) ids += module.id else ids -= module.id
        prefs(ctx).edit().putStringSet(KEY, ids).commit()
        if (on) {
            components(ctx, module, true)
            runCatching { module.start(ctx) }
        } else {
            runCatching { module.turnedOff(ctx) }
            components(ctx, module, false)
        }
    }

    private fun components(ctx: Context, module: Module, on: Boolean) {
        val pm = ctx.packageManager
        // Always an explicit state, whatever the manifest says. DONT_KILL_APP, or Android kills this
        // process (and Claude with it) to apply the change.
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        for (c in module.components) {
            val name = ComponentName(ctx, c)
            if (pm.getComponentEnabledSetting(name) != state) pm.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP)
        }
    }
}
