package app.airplanemodecode

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.airplanemodecode.module.Module
import app.airplanemodecode.module.Modules
import app.airplanemodecode.module.phone.ShizukuBridge
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** The app's settings: autocorrect, which modules are on. */
internal fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

/**
 * One screen: Claude Code's own TUI in a Termux terminal view, with a row of the keys a phone
 * keyboard lacks. While the sandbox is being set up (or reinstalled), a module turned on or off, or
 * after a start fails, a checklist stands in for the terminal ([Checklist]). ⋮ → Settings ([Settings])
 * covers the whole screen until Back.
 *
 * Two terminals — Claude Code and a shell — each keep their own session; ⋮ switches between them
 * without stopping either. Sessions and setup state live in the companion object, not the
 * activity: the foreground service keeps the process (and so them) alive while the activity comes
 * and goes. Background threads reach whichever activity is current through [ui].
 */
class MainActivity : Activity(), TerminalViewClient, TerminalSessionClient {

    private lateinit var sandbox: Sandbox
    private lateinit var terminal: TerminalView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    /** Whether the open log is kept at its end: until the user scrolls back, and again once they drag to the end. */
    private var follow = true
    private lateinit var setupPane: LinearLayout
    private lateinit var heading: TextView
    private lateinit var rows: LinearLayout
    private lateinit var details: Button
    private lateinit var footer: LinearLayout
    private lateinit var strip: TextView
    private lateinit var ctrlKey: Button
    private lateinit var root: FrameLayout
    /** ⋮ → Settings, over everything while it's open. */
    private var settings: Settings? = null
    private var ctrl = false
    private var fontSize = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = this
        quit = false   // opened again after Quit: Remote Control may run again
        appContext = applicationContext
        sandbox = Sandbox(applicationContext)
        fontSize = sp(11f)

        terminal = TerminalView(this, null).apply {
            setTerminalViewClient(this@MainActivity)
            setTextSize(fontSize)
            setTypeface(terminalTypeface())
            isFocusable = true
            isFocusableInTouchMode = true
        }
        // Setup's raw output: for a bug report, so quiet, and in the same type as the rest. Selectable text
        // pulls the screen to its cursor (the top) each time it's set; the log is kept at its end instead.
        logView = object : TextView(this) { override fun bringPointIntoView(offset: Int) = false }.apply {
            textSize = 12f
            setTextColor(Checklist.MUTED)
            setTextIsSelectable(true)
            setPadding(0, sp(4f), 0, sp(16f))
        }
        // The checklist (title, rows, Details), its output under Details, and its own buttons at the foot.
        heading = TextView(this).apply {
            textSize = 24f
            setTextColor(Color.WHITE)
            isAccessibilityHeading = true
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, sp(16f), 0, sp(16f))
        }
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        details = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false
            textSize = 13f
            setTextColor(Checklist.MUTED)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
            setOnClickListener { showDetails = !showDetails; follow = true; showChecklist() }
        }
        logScroll = ScrollView(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sp(24f), sp(12f), sp(24f), 0)
                addView(heading)
                addView(rows)
                addView(details)
                addView(logView)
                // The open log stays at its end as it grows, unless the user has scrolled back to read.
                addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ -> if (showDetails && follow) logScroll.scrollTo(0, bottom) }
            })
            setOnScrollChangeListener { _, _, _, _, _ -> follow = !canScrollVertically(1) }
        }
        footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        setupPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(logScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(footer, LinearLayout.LayoutParams(-1, -2))
        }

        val screen = FrameLayout(this).apply {
            addView(terminal)
            addView(setupPane)
        }
        // One line from a module that has something to say about what the terminal is waiting on ([Module.status]).
        strip = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setBackgroundColor(Color.rgb(32, 32, 32))
            setPadding(sp(8f), sp(3f), sp(8f), sp(3f))
            maxLines = 2
            visibility = View.GONE
        }
        root = FrameLayout(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(screen, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(strip, LinearLayout.LayoutParams(-1, -2))
                addView(keysRow(), LinearLayout.LayoutParams(-1, -2))
            })
        }
        setContentView(root)

        val live = current
        when {
            checklist != null -> showChecklist()   // from an earlier activity: setup, an add-on's, a delete, a failed start
            live != null -> attach(live)
            busy.get() -> {}   // Claude starting: its terminal shows once it has, or its row if it fails
            checkSelfPermission(STORAGE) != PackageManager.PERMISSION_GRANTED ->
                requestPermissions(arrayOf(STORAGE), 1)   // boots from onRequestPermissionsResult
            else -> boot()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (sessions[Tab.Claude] == null && checklist == null) boot()   // Remote Control's may be running without it
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacks(tick)
        tick.run()
        // Back in the app: Claude's alert has done its job.
        SessionService.clearAlert(this)
        ensureRemote(this)   // back in the app: if Remote Control is on and down (logged in since, say), now, not at the next retry
        checklist?.advance()   // back from Settings or another app, where a step may have been done
        Modules.enabled(this).forEach { it.onResume(this) }
        val home = sandbox.home
        thread { recent = Sessions.recent(home, listOf(Sessions.CLAUDE) + Modules.all.mapNotNull { it.sessions }) }
    }

    /** While the app is on screen, once a second: what the modules have to say under the terminal. */
    private val tick = object : Runnable {
        override fun run() {
            val line = runCatching { Modules.status(this@MainActivity) }.getOrNull()
            if (line != strip.text.toString()) strip.text = line.orEmpty()
            strip.visibility = if (line == null) View.GONE else View.VISIBLE
            main.postDelayed(this, 1000)
        }
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        visible = false
        if (shown == Tab.Remote) SessionService.rewake()   // as leaving its tab: once answered, it no longer needs an answer
        super.onPause()
    }

    override fun onDestroy() {
        if (ui === this) ui = null
        super.onDestroy()
    }

    /** Back steps back in Settings (an add-on's screen, then Settings), or closes a module's checklist as Later does; otherwise it leaves the app, keeping the session (and the activity) around. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val list = checklist
        val open = settings
        when {
            open != null -> open.back()
            list?.module != null && list.running == null -> later()
            list == null && shown == Tab.Remote -> show(Tab.Claude)   // a tab apart, opened from Settings: Back returns to Claude
            else -> moveTaskToBack(true)
        }
    }

    // ---------------- setup + launch ----------------

    /**
     * Gets the sandbox ready and starts Claude. Its checklist unpacks the bundled runtime and installs
     * the latest Claude Code and the base tools; what's done already is ticked, so on an installed
     * device this goes straight to launching. After Clean reinstall, [clear] (deleting the old setup)
     * is its first row, and no row after it counts as done until it is.
     */
    private fun boot(clear: Step? = null) {
        val sandbox = sandbox
        val app = applicationContext
        SessionService.start(app)   // keep the process alive through a long first download
        if (clear == null && sandbox.ready) return launchClaude(sandbox, app)
        val cleared = clear?.done ?: { true }
        val steps = listOfNotNull(clear,
            Step.work("Unpack Alpine Linux", done = { cleared() && sandbox.isUnpacked }) { sandbox.bootstrap(it) },
            Step.work("Get Claude Code", CLAUDE_NOTICE, download = true,
                done = { cleared() && sandbox.hasClaude }) { sandbox.installClaude(it) },
            Step.work("Install the base tools", BASE_TOOLS, done = { cleared() && sandbox.hasBaseTools }) { sandbox.installBaseTools(it) },
        )
        // The phone, the Linux on it, Claude Code fetched into that, and the tools Claude uses: lit by the last three rows.
        val diagram = Diagram(listOf(R.drawable.ic_phone, R.drawable.ic_terminal, R.drawable.ic_download, R.drawable.ic_package), (steps.size - 3 until steps.size).toList())
        open(checklist("Setting up", steps, diagram = diagram) { launchClaude(sandbox, app) }.also { setup = it })
    }

    /** Setup's done: Claude starts. */
    private fun launchClaude(sandbox: Sandbox, app: Context) {
        checklist = null
        if (!busy.compareAndSet(false, true)) return
        thread {
            try {
                sandbox.bootstrap(::log)
                launch(sandbox, Tab.Claude, app)
                main.post { ensureRemote(app) }
            } catch (e: Exception) {
                startFailed(Tab.Claude, e) { sandbox.bootstrap(it); launch(sandbox, Tab.Claude, app) }
            } finally {
                busy.set(false)
            }
        }
    }

    /** (Re)starts [tab]'s session and shows it; ignored while setup is running. */
    private fun restart(tab: Tab, resume: Session? = null) {
        if (working || settingUp) return
        // Remote Control started by hand (Enter in its tab, after answering no, say) is Remote Control turned on.
        if (tab == Tab.Remote) prefs(this).edit().putBoolean(REMOTE_CONTROL, true).apply()
        checklist = null   // a module's list: as if Later
        val sandbox = sandbox
        val app = applicationContext
        thread {
            try { launch(sandbox, tab, app, resume) }
            catch (e: Exception) { startFailed(tab, e) { launch(sandbox, tab, app, resume) } }
        }
    }

    /** Switches the screen to [tab], starting its session the first time. The other keeps running. */
    private fun show(tab: Tab) {
        if (settingUp) return
        checklist = null   // a module's list: as if Later
        autocorrect?.forget()
        // Leaving Remote Control's terminal, where its question may just have been answered: the notification looks again.
        if (shown == Tab.Remote && tab != Tab.Remote) SessionService.rewake()
        shown = tab
        sessions[tab]?.let { attach(it) } ?: restart(tab)
    }

    /** Shows [s]; under Settings, if that's open, which stays: the user is still in it. */
    private fun attach(s: TerminalSession) {
        setupPane.visibility = View.GONE
        terminal.visibility = View.VISIBLE
        sessions.values.forEach { it.updateTerminalSessionClient(this) }
        terminal.attachSession(s)
        if (hasWindowFocus() && settings == null) showKeyboard()
    }

    /**
     * Bring the keyboard up whenever the window gets focus with a terminal showing: at launch, and
     * on every return to the app, where Android won't restore it by itself. Asking any earlier
     * (before focus) makes Android defer it to the first touch and slide it up mid-tap, moving
     * the key row so that tap misses.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) settings?.refresh()   // what one of its dialogs, or another app, may have changed
        if (hasFocus && terminal.visibility == View.VISIBLE && settings == null) showKeyboard()
    }

    /** A checklist that logs to setup's log, and waits while a start or a delete is under way. */
    private fun checklist(title: String, steps: List<Step>, module: Module? = null, diagram: Diagram? = module?.diagram,
                          footer: List<Pair<String, () -> Unit>> = emptyList(), failed: Pair<Step, String>? = null, finished: () -> Unit = {}) =
        Checklist(title, steps, module, module?.summary, diagram, footer, failed, ::log, paused = { busy.get() }, finished = finished)

    /** Shows [list] in place of the terminal and gets it going. */
    private fun open(list: Checklist) {
        setupLog.setLength(0)
        logView.text = ""
        showDetails = false
        checklist = list
        list.changed = { ui?.showChecklist() }
        showChecklist()
        closeSettings()
        list.advance()
    }

    /** The log under Details: drawn only while it's open, and only when it has grown. */
    private fun showLog() {
        logView.visibility = if (showDetails) View.VISIBLE else View.GONE
        if (showDetails && logView.length() != setupLog.length) logView.text = setupLog
    }

    /** Draws the current checklist, with Details and the buttons for where it's at. */
    private fun showChecklist() {
        val list = checklist ?: return
        val module = list.module
        heading.text = if (module != null && list.complete) "${module.title} is on" else list.title
        list.render(this, rows, ::sp)
        details.text = if (showDetails) "▾ Details" else "▸ Details"
        showLog()
        footer.removeAllViews()
        fun button(label: String, onClick: () -> Unit) = footer.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setTextColor(Checklist.ORANGE)
            setOnClickListener { onClick() }
        })
        // A module's, finished: just Done. Unfinished: leave it for later, or don't want it after all. Any other: its own.
        if (list.running == null) when {
            module == null -> list.footer.forEach { (label, action) -> button(label, action) }
            list.complete -> button("Done") { back(); offerRestart() }
            else -> { button("Turn off") { turnOff(module) }; button("Later") { later() } }
        }
        terminal.visibility = View.INVISIBLE
        setupPane.visibility = View.VISIBLE
    }

    // ---------------- extra keys ----------------

    private fun keysRow() = LinearLayout(this).apply {
        setBackgroundColor(Color.rgb(0x1D, 0x1A, 0x15))
        fun key(label: String, onClick: (View) -> Unit) = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, sp(10f), 0, sp(10f))   // ten keys share a phone's width; keep the row short
            maxLines = 1
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setOnClickListener { autocorrect?.forget(); onClick(it) }   // the word being typed is unknown after any of these
        }.also { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }

        fun send(keyCode: Int, mod: Int = 0) = { _: View ->
            // handleKeyCode dereferences the emulator, which exists only once a session is attached
            // and laid out — not during setup.
            if (terminal.currentSession?.emulator != null) terminal.handleKeyCode(keyCode, mod)
        }
        key("esc", send(KeyEvent.KEYCODE_ESCAPE))
        key("tab", send(KeyEvent.KEYCODE_TAB))
        key("⇧tab", send(KeyEvent.KEYCODE_TAB, KeyHandler.KEYMOD_SHIFT))   // Claude Code's mode switch
        ctrlKey = key("ctrl") { setCtrl(!ctrl) }
        key("←", send(KeyEvent.KEYCODE_DPAD_LEFT))
        key("↑", send(KeyEvent.KEYCODE_DPAD_UP))
        key("↓", send(KeyEvent.KEYCODE_DPAD_DOWN))
        key("→", send(KeyEvent.KEYCODE_DPAD_RIGHT))
        key("🎤") { listen() }
        key("⋮") { menu(it) }
    }

    private fun setCtrl(on: Boolean) {
        ctrl = on
        ctrlKey.setTextColor(if (on) Color.rgb(0xE0, 0x7A, 0x3A) else Color.LTGRAY)
    }

    private fun menu(anchor: View) = PopupMenu(this, anchor).apply {
        // While setup's checklist shows, only what can't get in its way: Quit, and starting over.
        if (settingUp) {
            menu.add("Quit").setOnMenuItemClickListener { stop(applicationContext); true }
            menu.add("Clean reinstall").setOnMenuItemClickListener { confirmReinstall(); true }
            return@apply
        }
        // The other terminal. Not Remote Control's, which has nothing to show: Settings opens it when there's something wrong.
        val other = if (shown == Tab.Claude) Tab.Shell else Tab.Claude
        menu.add(other.title).setOnMenuItemClickListener { show(other); true }
        menu.add("Restart ${shown.title}").setOnMenuItemClickListener { restart(shown); true }
        recentSessions(menu)
        menu.add("Settings").setOnMenuItemClickListener { openSettings(); true }
        menu.add(if (remoteControl) "Quit (stops Remote Control)" else "Quit").setOnMenuItemClickListener { stop(applicationContext); true }
    }.show()

    /** ⋮ → Recent sessions: Claude's past conversations, newest first, one tap to pick one up in the Claude tab. */
    private fun recentSessions(menu: Menu) {
        val on = Modules.enabled(this)
        val sub by lazy { menu.addSubMenu("Recent sessions") }
        for (session in recent) {
            val owner = on.find { it.sessions == session.dir }
            // A module's own only while it's on to pick them up; none whose file has gone since.
            if (owner == null && session.dir != Sessions.CLAUDE || !session.file.exists()) continue
            sub.add(owner?.let { marked(session.title, it.icon) } ?: session.title)
                .setOnMenuItemClickListener { restart(Tab.Claude, session); true }
        }
    }

    /** [title] with a small glyph ahead of it: in the list of sessions, the module's that kept it. */
    private fun marked(title: String, glyph: Int): CharSequence = SpannableString("  $title").apply {
        val size = sp(14f)
        val mark = getDrawable(glyph)!!.mutate().apply { setTint(Color.LTGRAY); setBounds(0, 0, size, size) }
        setSpan(ImageSpan(mark, ImageSpan.ALIGN_CENTER), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun openSettings() {
        if (settings != null) return
        // Logged in since, in the Claude tab (which never leaves the app, so onResume says nothing): Remote Control tries now.
        ensureRemote(this, again = true)
        settings = Settings(this, sandbox).also { root.addView(it.view) }
        window.insetsController?.hide(WindowInsets.Type.ime())
        covered(true)
    }

    /** Back to whatever Settings covered: on Back, or when a checklist needs the screen. */
    internal fun closeSettings() {
        root.removeView(settings?.view ?: return)
        settings = null
        covered(false)
        if (terminal.isShown && hasWindowFocus()) showKeyboard()
    }

    /** What Settings covers, while it's open: out of reach of a hardware keyboard and of TalkBack, which only find Settings. */
    private fun covered(yes: Boolean) = (root.getChildAt(0) as ViewGroup).run {
        importantForAccessibility = if (yes) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        descendantFocusability = if (yes) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        if (yes) findFocus()?.clearFocus()   // the terminal's: it can only go to Settings now
    }

    /** Settings → Clean reinstall, once the user agrees: it deletes a lot, and one mis-tap shouldn't. */
    internal fun confirmReinstall() {
        if (working) return
        AlertDialog.Builder(this)
            .setTitle("Clean reinstall?")
            .setMessage("Every session ends (Remote Control starts again after), everything installed in the sandbox is deleted (packages, Claude Code " +
                "itself, which downloads again, and what add-ons downloaded), and every add-on turns off. Your " +
                "login, settings and files (/workspace) are kept.")
            .setPositiveButton("Reinstall") { _, _ -> reinstall() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Back to a fresh sandbox (see [Sandbox.reset]) as the first row of setup's checklist, which then runs as on a first start. */
    private fun reinstall() {
        if (working) return
        finishAll()
        // A clean start: every module off, until it's turned on again (and its checklist run). The iOS app does the same.
        val app = applicationContext
        for (module in Modules.enabled(app)) Modules.set(app, module, false)
        val sandbox = sandbox
        val cleared = AtomicBoolean(false)
        boot(Step.work("Clear the old setup", done = { cleared.get() }) {
            log("resetting the sandbox…")   // under Details only, not on the row
            sandbox.reset()
            cleared.set(true)
        })
    }

    // ---------------- modules (see module/Module.kt) ----------------

    /**
     * Settings, a module that's off (or its Finish setup): on, and its checklist, which
     * installs what it needs and asks for what only the user can grant. Done rows are ticked.
     */
    internal fun turnOn(module: Module) {
        if (working || settingUp) return
        val app = applicationContext
        Modules.set(app, module, true)
        SessionService.start(app)   // keep the process alive through a download
        open(checklist("Turning on ${module.title}", module.steps(app, sandbox), module))
    }

    /**
     * Claude reads its brief when it starts, so it learns of a module turned on (its list done) or off, or a
     * choice of one, only then. The same question for each; [then] once it's answered.
     */
    internal fun offerRestart(then: () -> Unit = {}) {
        AlertDialog.Builder(this)
            .setTitle("Restart Claude?")
            .setMessage("It takes effect when Claude restarts; this conversation stays in ⋮ → Recent sessions." +
                (if (remoteControl) " Remote Control restarts too, ending sessions started from the Claude app." else ""))
            .setPositiveButton("Restart") { _, _ -> restart(Tab.Claude); ensureRemote(this, restart = true) }
            .setNegativeButton("Later", null)
            .setOnDismissListener { then() }
            .show()
    }

    /** Back from a checklist to the terminal that was showing. */
    private fun back() {
        checklist = null
        current?.let(::attach) ?: show(shown)
    }

    /** Later, or Back, on a module's checklist: back to Settings, where it was turned on. */
    private fun later() {
        val done = checklist?.complete == true
        openSettings()   // first, so the terminal coming back under it doesn't raise the keyboard
        back()
        if (done) offerRestart()
    }

    /** Settings, a module's switch on, or its checklist's Turn off: off, and if the user says so, its downloads deleted too. */
    internal fun turnOff(module: Module) {
        if (working || settingUp) return
        val downloads = module.downloads(sandbox)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Turn off ${module.title}?")
            .setMessage("Claude stops seeing its commands when it next starts." +
                (downloads?.let { "\n\nAlso delete $it? Turning it on again downloads them again." } ?: ""))
            .setNegativeButton("Cancel", null)
        if (downloads == null) dialog.setPositiveButton("Turn off") { _, _ -> switchOff(module, delete = false) }
        else dialog.setPositiveButton("Turn off, keep files") { _, _ -> switchOff(module, delete = false) }
            .setNeutralButton("Turn off and delete") { _, _ -> switchOff(module, delete = true) }
        dialog.show()
    }

    /** Off; and with [delete], a checklist of one row that deletes its downloads, then the restart question. */
    private fun switchOff(module: Module, delete: Boolean) {
        if (busy.get()) return
        val sandbox = sandbox
        val app = applicationContext
        Modules.set(app, module, false)
        if (checklist?.module === module) later()
        if (!delete) return offerRestart()
        val deleted = AtomicBoolean(false)
        val step = Step.work("Delete its downloads", done = { deleted.get() }) {
            // Busy, as a delete always was: nothing else starts even if the list is left (⋮ → Shell).
            busy.set(true)
            try { module.deleteDownloads(app, sandbox, it) } finally { busy.set(false) }
            deleted.set(true)
        }
        // Ticked, under the restart question; then the terminal.
        open(checklist("Turning off ${module.title}", listOf(step), footer = listOf("Later" to { ui?.later() })) {
            ui?.offerRestart { ui?.back() } ?: run { checklist = null }
        })
    }

    /**
     * Voice typing through the phone's own speech recognizer (no microphone permission here; the
     * recognizer app handles that). What it hears is pasted into the terminal that's showing.
     */
    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        runCatching { startActivityForResult(intent, VOICE) }
            .onFailure { Toast.makeText(this, "No speech recognizer on this phone", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != VOICE || resultCode != RESULT_OK) return
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        autocorrect?.forget()
        current?.emulator?.paste(text)
    }

    private fun showKeyboard() {
        terminal.requestFocus()
        // Not InputMethodManager.showSoftInput: Android drops that when it arrives before the window
        // is ready for the keyboard, as it can at launch. This waits until it is.
        window.insetsController?.show(WindowInsets.Type.ime())
    }

    /**
     * Android's monospace font, then a 70 KB cut of Noto Sans Symbols 2 for symbols (Claude Code's
     * ⏵⏵ mode marker among them, which no system font has), then the system's usual fallbacks
     * (emoji, CJK…). Plain monospace if the system font isn't at AOSP's path.
     */
    private fun terminalTypeface(): Typeface = runCatching {
        fun family(font: Font) = FontFamily.Builder(font).build()
        Typeface.CustomFallbackBuilder(family(Font.Builder(File("/system/fonts/DroidSansMono.ttf")).build()))
            .addCustomFallback(family(Font.Builder(assets, "fonts/symbols.ttf").build()))
            .setSystemFallback("monospace")
            .build()
    }.getOrDefault(Typeface.MONOSPACE)

    internal fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics).toInt()

    // ---------------- TerminalViewClient ----------------

    override fun onScale(scale: Float): Float {
        if (scale in 0.9f..1.1f) return scale
        fontSize = (fontSize + if (scale > 1f) 2 else -2).coerceIn(sp(6f), sp(24f))
        terminal.setTextSize(fontSize)
        return 1f
    }

    override fun onSingleTapUp(e: MotionEvent) = showKeyboard()

    /** A finished session says "Press Enter to start it again". */
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning) {
            restart(tabOf(session) ?: return false)
            return true
        }
        val fix = corrector(session) ?: return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> fix.backspace()
            // Alt/Shift+Enter is a newline in Claude Code, ctrl a different key: only a plain Enter waits.
            KeyEvent.KEYCODE_ENTER -> if (e.hasNoModifiers() && !ctrl) fix.typed('\r'.code) else { fix.forget(); false }
            else -> { if (e.unicodeChar == 0) fix.forget(); false }   // characters arrive in onCodePoint
        }
    }

    /** Sticky: one press of the ctrl key applies to the next key typed. */
    override fun readControlKey(): Boolean = ctrl.also { if (it) setCtrl(false) }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true   // no autocorrect/composing text in a terminal
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
        val fix = corrector(session) ?: return false
        // A keyboard that commits Enter as text arrives as ctrl+M, which is the same CR.
        if (ctrlDown) return if (codePoint == 'm'.code) fix.typed('\r'.code) else { fix.forget(); false }
        return fix.typed(codePoint)
    }

    /** Claude's prompt gets autocorrect (⋮ → Settings → Autocorrect, on by default); the shell never does. */
    internal var autocorrects: Boolean
        get() = prefs(this).getBoolean(AUTOCORRECT, true)
        set(on) {
            autocorrect?.forget()
            prefs(this).edit().putBoolean(AUTOCORRECT, on).apply()
        }

    /**
     * ⋮ → Settings → Remote Control (off by default): while it's on, `claude remote-control` runs, out of sight in a tab of
     * its own ([ensureRemote]). It has nothing to show, so turning it on stays in Settings. The one exception is the
     * first time ever: Claude Code asks once whether to enable Remote Control, and that's the user's to answer, in its
     * own terminal. The app never types into Claude Code; it only reads whether the question was answered.
     */
    internal var remoteControl: Boolean
        get() = remoteOn(this)
        set(on) {
            prefs(this).edit().putBoolean(REMOTE_CONTROL, on).apply()
            remoteFailure = null
            remoteTries = 0
            quickFails = 0
            if (on) {
                if (remoteConsented()) return ensureRemote(this)
                Toast.makeText(this, "Claude Code asks once: type y to allow Remote Control", Toast.LENGTH_LONG).show()
                val from = shown
                showRemote()
                return awaitAnswer(from, SystemClock.elapsedRealtime())
            }
            cancelRetry()
            SessionService.rewake()   // its notification no longer speaks of Remote Control
            if (shown == Tab.Remote) show(Tab.Claude)
            // Running, its end stops the service if nothing else runs (onSessionFinished); down, nothing would.
            if (remoteRunning) sessions[Tab.Remote]?.finishIfRunning()
            else stopServiceIfIdle(applicationContext)
        }

    /** Whether Claude Code has been told yes, once, to "Enable Remote Control?": it doesn't ask again. Its own global config says. */
    private fun remoteConsented() =
        RemoteControl.consented(readSandboxFile(sandbox.hostFile("/root/.claude.json"), limit = 16 shl 20))

    /**
     * The first time, while its tab shows for Claude Code's question: once it's answered, back to Settings over [from], where
     * the user turned it on. Yes (Claude Code's config says so): after a moment to see it start. No, or it couldn't start:
     * at once, and Settings says which. Looked at each second, only until then, or until the user leaves the tab.
     */
    private fun awaitAnswer(from: Tab, since: Long) {
        main.postDelayed(object : Runnable {
            override fun run() {
                if (isDestroyed) return
                // The session this start made: not there yet while proot gets ready (a second or two), and its tab with it.
                val s = sessions[Tab.Remote]?.takeIf { remoteSince >= since }
                    ?: return run { if (SystemClock.elapsedRealtime() - since < 30_000) main.postDelayed(this, 1000) }
                if (shown != Tab.Remote || settings != null) return   // left it already
                when {
                    remoteConsented() -> main.postDelayed({ backFromAnswer(from) }, ANSWERED_MS)
                    !s.isRunning -> backFromAnswer(from)
                    else -> main.postDelayed(this, 1000)
                }
            }
        }, 1000)
    }

    private fun backFromAnswer(from: Tab) {
        if (isDestroyed || shown != Tab.Remote || settings != null) return
        show(from)
        openSettings()
    }

    /** Remote Control's tab, from Settings: started if it isn't running. To answer its question, or see why it stopped. */
    internal fun showRemote() {
        closeSettings()
        if (sessions[Tab.Remote]?.isRunning == true) show(Tab.Remote) else restart(Tab.Remote)
    }

    /**
     * What's wrong with Remote Control, for Settings to say in place of its description (in the accent); null if nothing
     * is: it's off, running, or about to be. In the user's words ([RemoteControl.Failure]); what Claude Code said is in its tab.
     */
    internal val remoteProblem: String?
        get() {
            if (!remoteControl) return null
            val s = sessions[Tab.Remote] ?: return null
            if (!s.isRunning) return remoteFailure?.summary
            // Running, but asking something (whether to enable it, or to trust the folder) where no one can see.
            return if (RemoteControl.asking(s.emulator?.screen?.transcriptText.orEmpty())) "Waiting for your answer: tap to answer" else null
        }

    /**
     * Android's phantom-process limit turned [off], or back on (Settings → Keep Android from stopping Claude): in one tap through Shizuku if
     * it's running and allowed; else Developer options, at its switch, for the user to flip (Android 14 and later); else
     * how to, from a computer. Settings shows what's set once the app's back in view, or at once after Shizuku's done.
     */
    internal fun processLimit(off: Boolean) {
        val limit = ProcessGuard.Limit
        if (!ShizukuBridge.hasPermission()) return processLimitByHand(off)
        thread {
            val failed = runCatching { ShizukuBridge.shell(this, limit.command(off)) }.isFailure
            main.post {
                when {
                    failed -> processLimitByHand(off, "Shizuku couldn't change it. ")
                    // Back on, but still off: Developer options' switch has it off too, and only it can undo that.
                    !off && !limit.on(this) -> limit.developerOptions(this)?.let {
                        Toast.makeText(this, "Turn off \"Disable child process restrictions\" too, then come back", Toast.LENGTH_LONG).show()
                        runCatching { startActivity(it) }
                    }
                }
                settings?.refresh()
            }
        }
    }

    /**
     * Without Shizuku: Developer options, at the switch, for the user to flip, then come back (Android 14 and later),
     * unless the shell set it, which the switch can't undo; else the way to do it from a computer, to copy.
     */
    private fun processLimitByHand(off: Boolean, before: String = "") {
        val limit = ProcessGuard.Limit
        val developer = limit.developerOptions(this)
        val shellSet = limit.setByShell(this)
        when {
            developer != null && !shellSet -> {
                Toast.makeText(this, "${before}Turn ${if (off) "on" else "off"} \"Disable child process restrictions\" (under Apps), then come back", Toast.LENGTH_LONG).show()
                runCatching { startActivity(developer) }
            }
            android.os.Build.VERSION.SDK_INT >= 34 && !shellSet -> {
                Toast.makeText(this, "${before}Turn on Developer options first: tap Build number 7 times, then come back", Toast.LENGTH_LONG).show()
                runCatching { startActivity(limit.aboutPhone()) }
            }
            else -> {
                val shizuku = if (ShizukuBridge.isRunning()) "Allow this app in Shizuku (Phone Use's checklist)" else "Start Shizuku (Phone Use, below, sets it up)"
                val why = if (shellSet) "It was set through Shizuku or adb, so only they can change it. " else ""
                AlertDialog.Builder(this)
                    .setTitle("Needs Shizuku")
                    .setMessage("$before$why$shizuku, then tap this again. Or, from a computer:\n\nadb shell ${limit.command(off)}")
                    .setPositiveButton("OK", null)
                    .show()
                    .findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)   // the command, to copy
            }
        }
    }

    /** What tapping the limit's row does, for TalkBack, when it leaves the app; null when it's done here. */
    internal fun processLimitLeaves(): String? = when {
        ShizukuBridge.hasPermission() -> null
        ProcessGuard.Limit.setByShell(this) -> null
        android.os.Build.VERSION.SDK_INT >= 34 -> "open Android's settings"
        else -> null
    }

    private fun corrector(session: TerminalSession): Autocorrect? {
        if (session !== sessions[Tab.Claude] || !autocorrects) return null
        return autocorrect ?: Autocorrect(applicationContext) { sessions[Tab.Claude]?.write(it) }.also { autocorrect = it }
    }
    override fun onEmulatorSet() {}

    // ---------------- TerminalSessionClient ----------------

    override fun onTextChanged(changedSession: TerminalSession) {
        if (changedSession === current) terminal.onScreenUpdated()
    }

    override fun onSessionFinished(finishedSession: TerminalSession) {
        val tab = tabOf(finishedSession) ?: return   // a session that was already replaced
        // Before the notice below clears the screen: what it said as it exited.
        if (tab == Tab.Remote) remoteExited(finishedSession)
        // Not while setup runs (Reinstall ends the sessions it then outlasts): it needs the service too. Nor while
        // Remote Control is on: the service is what tries it again, and keeps the app alive till then.
        stopServiceIfIdle(applicationContext)
        // Termux has just printed "[Process completed … - press Enter]" wherever the cursor was —
        // for Claude's TUI that's mid-screen, on top of its input box. Start the visible screen over
        // (scrollback is kept) with normal terminal state and a plain notice instead.
        val status = finishedSession.exitStatus
        val what = tab.noun
        val how = when {
            status == 0 -> "exited"
            status < 0 -> "was stopped"   // killed by a signal: Quit, Restart, or Android
            else -> "exited with code $status"
        }
        // Remote Control's screen is kept, below its last words: why it stopped is what's worth reading there.
        val clear = if (tab == Tab.Remote) "\r\n\n" else "\u001b[2J\u001b[H"
        val again = if (tab == Tab.Remote && !remoteControl) "Remote Control is off. Press Enter to turn it on." else "Press Enter to start it again."
        val notice = "\u001b[?1049l\u001b[0m\u001b[?25h$clear$what $how. $again\r\n"
        finishedSession.emulator?.let {
            val bytes = notice.toByteArray()
            it.append(bytes, bytes.size)
            if (finishedSession === current) terminal.onScreenUpdated()
        }
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession) {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return
        val text = clip.getItemAt(0).coerceToText(this).toString()
        if (text.isNotEmpty()) { autocorrect?.forget(); session.emulator?.paste(text) }
    }

    override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}

    // ---------------- logging (both interfaces) ----------------

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "", e) }

    companion object {
        private const val TAG = "app"
        private const val BASE_TOOLS = "bash, Python, Node.js, git and more"
        private const val STORAGE = Manifest.permission.WRITE_EXTERNAL_STORAGE
        private const val VOICE = 2   // startActivityForResult codes; modules use 100 and up
        // Claude Code can't verify who owns its default messaging-socket directory under proot (its
        // uid reads as the kernel overflow uid), so it turns cross-session messaging off and warns.
        // An explicit socket path (one per process, like its default) skips that check.
        // --settings adds the hooks that turn Claude's notifications into phone notifications
        // (assets/app-settings.json), without touching the user's own settings files.
        private const val CLAUDE =
            "mkdir -p -m 700 /tmp/cc-socks && exec /root/.local/bin/claude --messaging-socket-path /tmp/cc-socks/\$\$.sock " +
                "--settings /usr/local/libexec/app-settings.json --append-system-prompt \"\$(cat /usr/local/libexec/app-brief.md)\""
        // Sessions the Claude app starts get the Claude tab's brief, with what the add-ons that are on tell Claude, as
        // SessionStart context (assets/app-remote-settings.json): `claude remote-control` has no flag for a system prompt.
        // Their commands come with the sandbox, as in any tab. Not the notification hooks: the Claude app notifies for them.
        private const val REMOTE = "exec /root/.local/bin/claude remote-control --settings /usr/local/libexec/app-remote-settings.json"
        private const val REMOTE_CONTROL = "remoteControl"
        private const val ASK_CHECK_MS = 15_000L
        /** After yes to Claude Code's question, how long its tab stays to show it starting, before Settings comes back. */
        private const val ANSWERED_MS = 1_500L
        // Not a login shell: Alpine's /etc/profile would reset PATH and drop the sandbox's tools.
        // $SHELL is bash once installed, busybox sh before that — so a shell works for recovery too.
        private const val SHELL = "exec \$SHELL"

        /**
         * Shown before Claude Code is downloaded, as the iOS app's longer notice is. Claude Code isn't this
         * app's to hand out: it's Anthropic's (© Anthropic PBC), under its own license. So its download, the
         * latest from npm, is the user's call, made by a tap, never automatic.
         */
        private const val CLAUDE_NOTICE = "Anthropic's software, not part of this app. About 200 MB. " +
            "Downloading it accepts [Anthropic's terms](https://code.claude.com/docs/en/legal-and-compliance)."

        /** The terminals the app keeps, each with its own session: switching keeps them all alive. */
        private enum class Tab(val title: String, val noun: String, val command: String) {
            Claude("Claude", "Claude Code", CLAUDE),
            Shell("Shell", "The shell", SHELL),
            Remote("Remote Control", "Remote Control", REMOTE)
        }

        private val main = Handler(Looper.getMainLooper())
        private val busy = AtomicBoolean(false)
        private val setupLog = StringBuilder()
        /** The checklist on screen in place of the terminal, if any; touched on main only. */
        private var checklist: Checklist? = null
        private var showDetails = false
        /** Claude starting, a delete or a checklist's step is running: nothing else may start meanwhile. */
        private val working get() = busy.get() || checklist?.running != null
        /** Setup's checklist, as [boot] last made it. */
        private var setup: Checklist? = null
        /** Setup's checklist is showing: until it's done, the rest of the app waits. */
        private val settingUp get() = checklist.let { it != null && it === setup }

        // Outlive the activity; touched on the main thread only.
        private val sessions = mutableMapOf<Tab, TerminalSession>()
        private var autocorrect: Autocorrect? = null
        private const val AUTOCORRECT = "autocorrect"
        private var shown = Tab.Claude
        private val current get() = sessions[shown]
        private var ui: MainActivity? = null

        /** Whether the app is on screen; Claude's alerts only become phone notifications when not. */
        @Volatile var visible = false

        /** Claude's past conversations, as last read ([Sessions.recent]): read off the main thread, for the menu to show at once. */
        @Volatile private var recent: List<Session> = emptyList()

        private var awake = false

        /**
         * Keeps the screen from timing out while [on]. For the Offline Model: AICore stops the phone's model the
         * moment the app leaves the screen, and a screen that goes dark half-way through a long step is the app leaving it.
         */
        fun keepAwake(on: Boolean) {
            main.post {
                awake = on
                ui?.window?.run { if (on) addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }

        private fun tabOf(s: TerminalSession) = sessions.entries.find { it.value === s }?.key
        private fun finishAll() = sessions.values.forEach { it.finishIfRunning() }

        private fun log(line: String) {
            main.post {
                setupLog.append(line).append('\n')
                ui?.showLog()
            }
        }

        /** Something a checklist waits on has happened elsewhere (a Shizuku prompt's answer): look again. */
        fun recheck() = main.post { checklist?.advance() }

        /**
         * Starts [tab] in a fresh session (replacing its old one, if any) and shows it. Call off main; throws if it
         * can't ([startFailed]).
         */
        private fun launch(sandbox: Sandbox, tab: Tab, ctx: Context, resume: Session? = null, show: Boolean = true) {
            // Touches files and runs getprop, hence off the main thread.
            val command = when {
                tab != Tab.Claude -> tab.command
                resume == null -> null
                // A past conversation goes back to whichever side had it: Claude, or the module that stood in for it, if it still can.
                resume.dir == Sessions.CLAUDE -> "${tab.command} ${resume.resumeArgs}"
                else -> Modules.enabled(ctx).find { it.sessions == resume.dir }?.resume(ctx, resume.resumeArgs)
            }
                // A module may have Claude start another way (Offline Model, on the phone's own model).
                ?: runCatching { Modules.claude(ctx) }.getOrNull() ?: tab.command
            val argv = sandbox.prootCommand(command)
            val host = sandbox.hostname()   // what it's known by, for as long as it runs
            if (tab == Tab.Claude) sandbox.updateClaude()
            main.post {
                // Without an activity there's no client to give a session that would show; the next onCreate
                // finds no session and boots, which goes straight to launching. One out of sight runs regardless.
                val activity = ui
                val client = activity ?: headless.takeIf { !show } ?: return@post
                sessions[tab]?.finishIfRunning()
                autocorrect?.forget()
                val env = sandbox.env().map { "${it.key}=${it.value}" }.toTypedArray()
                val s = TerminalSession(argv[0], sandbox.workspace.absolutePath, argv, env, 2000, client)
                sessions[tab] = s
                if (tab == Tab.Remote) {
                    remoteSince = SystemClock.elapsedRealtime()
                    remoteHost = host
                    checkAsking(s, ctx)
                    activity?.settings?.refresh()   // Settings, if open, says it's starting
                    // Then, still running, it's on: the notification and Settings say so.
                    main.postDelayed({ if (sessions[Tab.Remote] === s && s.isRunning) { SessionService.rewake(); ui?.settings?.refresh() } },
                        RemoteControl.UP_MS)
                }
                // Started out of sight while its tab is showing (a retry): it shows, not the session that ended.
                if (activity != null && (show || shown == tab)) {
                    shown = tab
                    activity.attach(s)
                } else s.updateSize(80, 40)   // the process starts once it has a size; a view resizes it if it's ever shown
                SessionService.start(ctx, remote = tab == Tab.Remote)
            }
        }

        // ---------------- Remote Control ----------------

        fun remoteOn(ctx: Context) = prefs(ctx).getBoolean(REMOTE_CONTROL, false)

        /** Whether Remote Control's process is up (or about to be: a session counts as running till it ends). Main thread. */
        val remoteRunning get() = sessions[Tab.Remote]?.isRunning == true

        /** Running long enough to have registered ([RemoteControl.UP_MS]): there for the Claude app. Main thread. */
        val remoteUp get() = remoteRunning && SystemClock.elapsedRealtime() - remoteSince >= RemoteControl.UP_MS

        /** ⋮ → Quit, or the notification's Quit: nothing starts again until the app is opened (or the phone restarted). */
        @Volatile private var quit = false
        /** A start is under way, between [ensureRemote] and its session being in place. Main thread, as all of these. */
        var remoteStarting = false
            private set
        /** A retry is set ([retryIn]): an alarm, which Doze lets through, where a Handler's delay would wait for the phone to wake. */
        private var retryDue = false
        /** When that retry is due, by the wall clock, for the notification to say; 0 with none set. */
        var remoteRetryAt = 0L
            private set
        private var remoteTries = 0
        /** Runs in a row that failed at once ([RemoteControl.quickFails]): two, and the next registers afresh ([fresh]). */
        private var quickFails = 0
        /** The next start registers afresh ([registerAfresh]). */
        private var fresh = false
        private var remoteSince = 0L
        /** Why it last stopped, while it's down ([remoteProblem]); null while it runs, or before it's ever stopped. */
        internal var remoteFailure: RemoteControl.Failure? = null
            private set
        /** The name the running Remote Control goes by: the phone's, as it was when it started. */
        var remoteHost = ""
            private set
        /** For [remoteExited] and retries, which can come with no activity about. */
        private var appContext: Context? = null

        private fun cancelRetry() {
            remoteRetryAt = 0
            if (!retryDue) return
            retryDue = false
            appContext?.let { it.getSystemService(android.app.AlarmManager::class.java).cancel(SessionService.ensureLater(it)) }
        }

        /** Tries again in [ms], asleep or not: the alarm starts the service for it ([SessionService.ensureLater]), as after a reboot. */
        private fun retryIn(app: Context, ms: Long) {
            retryDue = true
            remoteRetryAt = System.currentTimeMillis() + ms
            app.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(
                android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ms, SessionService.ensureLater(app))
        }

        /**
         * Makes it so: Remote Control running if it's on, as nothing else is. Asked whenever that may have changed: Claude
         * started, the app back on screen, the phone back online ([onlineAgain]), a retry due, the service started after a
         * reboot, an update or Android killing the app. So whatever happened in between, it comes back. [restart] replaces
         * a running one, once the user has said to restart Claude: Remote Control's environment is read as it starts.
         */
        fun ensureRemote(ctx: Context, restart: Boolean = false, again: Boolean = true) {
            val app = ctx.applicationContext.also { appContext = it }
            if (quit || !remoteOn(app)) return cancelRetry()
            if (!again && remoteFailure?.retries == false) return   // the account or the organization: only the user changes that
            if (remoteRunning && !restart || remoteStarting) return
            // Not over setup, a reinstall or a delete: look again once it's likely done.
            if (settingUp || checklist?.running != null) return retryIn(app, RemoteControl.RETRY_MS)
            cancelRetry()
            remoteStarting = true
            remoteFailure = null   // trying again: what stopped it last may be past (Settings says so until it stops again)
            val afresh = fresh.also { fresh = false }
            thread {
                try {
                    if (afresh) registerAfresh(app)
                    val sandbox = Sandbox(app)
                    if (sandbox.ready) launch(sandbox, Tab.Remote, app, show = false)   // not set up yet: setup's end asks again
                } catch (e: Exception) {
                    Log.e(TAG, "Remote Control didn't start", e)
                    main.post { remoteFailure = RemoteControl.Failure.Other; retryIn(app, RemoteControl.RETRY_MS) }
                } finally {
                    // After launch's own post: the session is in place by then. Started or not, the notification follows.
                    main.post { remoteStarting = false; SessionService.rewake() }
                }
            }
        }

        /** The phone has a network again: worth a try now, unless what stopped it was the account or the organization. */
        fun onlineAgain(ctx: Context) = ensureRemote(ctx, again = false)

        /** The network now reaches the internet: if it was down for want of that, now. (Not for other failures: their waits stand.) */
        fun validatedAgain(ctx: Context) {
            if (remoteFailure == RemoteControl.Failure.Offline) ensureRemote(ctx, again = false)
        }

        /** Remote Control's process has ended, [s] its session: why, and when to try again, if it's still on and [s] still its session. */
        private fun remoteExited(s: TerminalSession) {
            val app = appContext ?: return
            if (sessions[Tab.Remote] !== s) return
            if (quit || !remoteOn(app)) { remoteFailure = null; SessionService.rewake(); return }
            val failure = RemoteControl.classify(s.emulator?.screen?.transcriptText.orEmpty(), s.exitStatus, online(app))
            remoteFailure = failure
            // Asked whether to enable it, the user said no: it's off, as they want, and Settings shows it so.
            if (failure == RemoteControl.Failure.Declined) {
                prefs(app).edit().putBoolean(REMOTE_CONTROL, false).apply()
                SessionService.rewake()
                return
            }
            ui?.settings?.refresh()   // Settings, if open, says why
            val ran = SystemClock.elapsedRealtime() - remoteSince
            remoteTries = if (ran > RemoteControl.RAN_MS) 0 else remoteTries + 1
            quickFails = RemoteControl.quickFails(failure, ran, quickFails)
            if (RemoteControl.registerAfresh(quickFails)) {
                quickFails = 0
                fresh = true
                val note = "\r\nStopped twice right away. Next time it starts with a new registration.\r\n".toByteArray()
                s.emulator?.append(note, note.size)
            }
            RemoteControl.retryDelay(failure, remoteTries)?.let { retryIn(app, it) }
            SessionService.rewake()   // no wake lock for it while it's down; the notification says it's down, and till when
            stopServiceIfIdle(app)   // with no retry due, nothing's left to keep alive: the app's return, or a reboot, brings it back
        }

        /**
         * After quick failures in a row: the record of Claude Code's last registration moved aside (kept, beside it, as
         * .stale) as its next start begins, so it registers afresh, not asking to reuse one Anthropic's end no longer
         * answers for (it gives up after 15 seconds, every time, and only this ends that). Two quick failures of other
         * kinds (a server error, a crash) move it too: then the cost is only a new registration, where the cost of not
         * moving it is Remote Control down until the user finds this file. Its own file, as the user would move it:
         * nothing is typed into Claude Code. Off the main thread.
         */
        private fun registerAfresh(app: Context) {
            val pointer = Sandbox(app).hostFile(RemoteControl.POINTER)
            if (pointer.isFile && pointer.renameTo(File(pointer.path + ".stale"))) Log.w(TAG, "Remote Control registers afresh")
        }

        /**
         * Stops the keep-alive service if it has nothing left to do: no session running, no setup or delete under way, and
         * Remote Control not waiting to be tried again. A notification saying Claude Code runs would be untrue.
         */
        private fun stopServiceIfIdle(app: Context) {
            val remoteDue = remoteOn(app) && !quit && (retryDue || remoteStarting)
            if (!working && sessions.values.none { it.isRunning } && !remoteDue) SessionService.stop(app)
        }

        /**
         * Remote Control is waiting on a question (whether to enable it, or trust the folder), read from its screen each
         * time it's asked: answered, it's no longer. While it waits it holds no wake lock, and the notification says so.
         * Main thread.
         */
        val remoteAsking get() = sessions[Tab.Remote]?.takeIf { it.isRunning }?.let { RemoteControl.asking(it.emulator?.screen?.transcriptText.orEmpty()) } == true

        /** A hidden start of [s] asks its questions (enable it? trust the folder?) at once: looked at once, a little after. */
        private fun checkAsking(s: TerminalSession, app: Context) = main.postDelayed({
            if (sessions[Tab.Remote] !== s || !s.isRunning || s === current && ui?.hasWindowFocus() == true) return@postDelayed
            if (!remoteAsking) return@postDelayed
            SessionService.rewake()
            SessionService.alert(app, "Remote Control needs your answer: tap, then ⋮ → Settings → Remote Control")
            ui?.settings?.refresh()
        }, ASK_CHECK_MS)

        /** Whether the phone has a network that reaches the internet. */
        private fun online(ctx: Context) = runCatching {
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }.getOrDefault(true)

        /** The client of a session no activity has: Remote Control's, started while the app's screen is gone. An activity takes it over ([attach]). */
        private val headless = object : TerminalSessionClient {
            override fun onSessionFinished(finishedSession: TerminalSession) = remoteExited(finishedSession)
            override fun onTextChanged(changedSession: TerminalSession) {}
            override fun onTitleChanged(changedSession: TerminalSession) {}
            override fun onCopyTextToClipboard(session: TerminalSession, text: String) {}
            override fun onPasteTextFromClipboard(session: TerminalSession) {}
            override fun onBell(session: TerminalSession) {}
            override fun onColorsChanged(session: TerminalSession) {}
            override fun onTerminalCursorStateChange(state: Boolean) {}
            override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
            override fun logError(tag: String, message: String) { Log.e(tag, message) }
            override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
            override fun logInfo(tag: String, message: String) {}
            override fun logDebug(tag: String, message: String) {}
            override fun logVerbose(tag: String, message: String) {}
            override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
            override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "", e) }
        }

        /**
         * [tab] didn't start ([e]): a checklist of its one row, crossed, with Retry ([again]) and Clean reinstall,
         * the error under Details. Off main. With no activity, nothing: the next one boots, which starts Claude again.
         */
        private fun startFailed(tab: Tab, e: Exception, again: (log: (String) -> Unit) -> Unit) {
            Log.e(TAG, "${tab.title} didn't start", e)
            val why = e.message ?: e.toString()
            main.post {
                val activity = ui?.takeIf { checklist?.running == null } ?: return@post   // not over work under way
                val started = AtomicBoolean(false)
                val start = Step.work("Start ${tab.title}", help = "Check the free space, then Retry.", done = { started.get() }) {
                    again(it)
                    started.set(true)
                }
                activity.open(activity.checklist("Starting ${tab.title}", listOf(start),
                    diagram = Diagram(listOf(R.drawable.ic_phone, R.drawable.ic_terminal), listOf(0)),
                    footer = listOf("Clean reinstall" to { ui?.confirmReinstall() }), failed = start to why) { ui?.back() ?: run { checklist = null } })
                log("${start.title}: failed: $why")   // as a row's failure is logged
            }
        }

        /**
         * Ends every session, whatever modules are running (the phone screen, the offline model's bridge), the
         * keep-alive service and the app: ⋮ → Quit, or the notification's Stop.
         */
        fun stop(ctx: Context) {
            quit = true
            main.post {
                quickFails = 0   // a quick failure before Quit and one after the next open aren't "in a row"
                cancelRetry()
                finishAll()
                Modules.all.forEach { runCatching { it.stop(ctx) } }
                SessionService.stop(ctx)
                ui?.finishAndRemoveTask()
            }
        }
    }
}
