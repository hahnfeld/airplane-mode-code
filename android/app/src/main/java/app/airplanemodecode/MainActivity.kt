package app.airplanemodecode

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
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
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.airplanemodecode.module.Module
import app.airplanemodecode.module.Modules
import app.airplanemodecode.module.phone.PhoneScreenActivity
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** The app's settings: autocorrect, Remote Control, which modules are on. */
internal fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

/**
 * One screen: Claude Code's own TUI in a Termux terminal view, with a row of the keys a phone
 * keyboard lacks. While the sandbox is being set up (or reinstalled), a module turned on or off, or
 * after a start fails, a checklist stands in for the terminal ([Checklist]). ⋮ → Settings ([Settings])
 * covers the whole screen until Back.
 *
 * Its terminals ([Tab]) each keep their own session: Claude Code and a shell, which ⋮ switches between
 * without stopping either, and Remote Control's, out of sight ([RemoteSupervisor]). The sessions live
 * in [Terminals], and setup's state in the companion object, not the activity: the foreground service
 * keeps the process (and so them) alive while the activity comes and goes. Background threads reach
 * whichever activity is current through [ui].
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
    /** esc and the mic, which go to the terminal showing: hidden while a checklist covers it. */
    private var terminalKeys: List<View> = emptyList()
    /** The key row's keys for typing (all but esc, the mic and ⋮): shown only while the keyboard is. */
    private var typingKeys: List<View> = emptyList()
    private lateinit var root: FrameLayout
    /** All but Settings: the screen, the strip and the key row. */
    private lateinit var content: LinearLayout
    /** ⋮ → Settings, over everything while it's open. */
    private var settings: Settings? = null
    private var ctrl = false
    /** The add-ons tip over the key row ([AddOnsTip]). */
    private lateinit var tip: View
    private var fontSize = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = this
        Terminals.quit = false   // opened again after Quit: Remote Control may run again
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
            setTextColor(getColor(R.color.muted))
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
            setTextColor(getColor(R.color.muted))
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
            setTextColor(getColor(R.color.label))
            setBackgroundColor(getColor(R.color.strip))
            setPadding(sp(8f), sp(3f), sp(8f), sp(3f))
            maxLines = 2
            visibility = View.GONE
        }
        val keys = keysRow()
        tip = tipCard()
        // The key row's colour runs under a cutout beside it, in landscape, as it does under the navigation bar.
        root = Fitted(this, getColor(R.color.ground), getColor(R.color.bar), bottomBand = { keys.height }).apply {
            // With the keyboard down, the key row keeps esc (to stop Claude while you read), the mic and ⋮, where they always are.
            onKeyboard = { up -> typingKeys.forEach { it.visibility = if (up) View.VISIBLE else View.INVISIBLE } }
            content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(screen, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(strip, LinearLayout.LayoutParams(-1, -2))
                addView(tip, LinearLayout.LayoutParams(-1, -2))
                addView(keys, LinearLayout.LayoutParams(-1, -2))
            }
            addView(content)
        }
        Fitted.edgeToEdge(window)
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }

        val live = Terminals.current
        when {
            checklist != null -> showChecklist()   // from an earlier activity: setup, an add-on's, a delete, a failed start
            live != null -> attach(live)
            // Claude starting (its terminal shows once it has, or its row if it fails), or a step of a list left for the terminal.
            working -> {}
            else -> boot()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        // Answered at once, with no prompt shown: Android no longer asks, after "Don't allow" twice. Its switch is on a page
        // of Android's Settings instead.
        if (SystemClock.elapsedRealtime() - askedAt >= UNASKED_MS) return
        when (requestCode) {
            ASK_NOTIFICATIONS -> if (!notifies()) openPage(Access.notificationsPage(this), "Turn on notifications for this app")
            ASK_LOCAL_NETWORK -> if (!Access.localNetwork(this)) openPage(Access.appPage(this), Access.LOCAL_NETWORK_ON_HINT)
        }
    }

    /** Whether Android shows this app's notifications: a permission it asks about from Android 13. */
    private fun notifies() = Build.VERSION.SDK_INT < 33 || checkSelfPermission(NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** When Android was last asked to ask: an answer quicker than a person gives means Android answered by itself. */
    private var askedAt = 0L

    private fun ask(permission: String, code: Int) {
        askedAt = SystemClock.elapsedRealtime()
        requestPermissions(arrayOf(permission), code)
    }

    /** One of Android's Settings pages, saying [hint] over it; the app's own page if that one won't open (some phones lack it). */
    internal fun openPage(page: Intent, hint: String? = null) {
        if (runCatching { startActivity(page) }.isFailure) runCatching { startActivity(Access.appPage(this)) }
        hint?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
    }

    /** ⋮ → Settings → Local network: Android's prompt for it; once Android no longer asks, the app's page, where it's turned on. */
    internal fun askLocalNetwork() = ask(Access.LOCAL_NETWORK, ASK_LOCAL_NETWORK)

    /**
     * Turning off what Claude may reach ends the app: Android stops an app it takes a permission from. So that's said
     * first, and only then Android's [page] (with [hint]).
     */
    internal fun confirmAccessOff(title: String, page: Intent, hint: String? = null) {
        AlertDialog.Builder(this)
            .setTitle("Turn off $title?")
            .setMessage("Android will close Airplane Mode Code. This ends Claude's sessions" +
                (if (RemoteSupervisor.on(this)) " and Remote Control" else "") + ". Your conversations stay in ⋮ → Recent sessions.")
            .setPositiveButton("Turn off") { _, _ -> openPage(page, hint) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacks(tick)
        tick.run()
        // Back in the app: Claude's alert has done its job.
        SessionService.clearAlert(this)
        RemoteSupervisor.ensure(this)   // back in the app: if Remote Control is on and down (logged in since, say), now, not at the next retry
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
            val terminal = Terminals.current != null
            val seen = prefs(this@MainActivity).getBoolean(AddOnsTip.SEEN, false)
            if (terminal && !seen && !claudeOnboarded) checkOnboarded()
            showTip(AddOnsTip.shows(terminal, checklist = checklist != null, seen = seen, onboarded = claudeOnboarded))
            main.postDelayed(this, 1000)
        }
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        visible = false
        if (Terminals.shown == Tab.Remote) SessionService.rewake()   // as leaving its tab: once answered, it no longer needs an answer
        super.onPause()
    }

    override fun onDestroy() {
        if (ui === this) {
            ui = null
            // The sessions run on without a screen, and their ends still need handling: the service stopped, Remote Control tried again.
            val headless = Terminals.headless(this)
            Terminals.sessions.values.forEach { it.updateTerminalSessionClient(headless) }
        }
        super.onDestroy()
    }

    /** Back on Android 11 and 12; from 13 it comes to [goBack] by itself (registered in onCreate), and this isn't called. */
    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")   // only Android 11 and 12 call it, with no callbacks to register there
    override fun onBackPressed() = goBack()

    /** Back steps back in Settings (an add-on's screen, then Settings), or closes a module's checklist as Later does; otherwise it leaves the app, keeping the session (and the activity) around. */
    private fun goBack() {
        val list = checklist
        val open = settings
        when {
            open != null -> open.back()
            list?.module != null && list.running == null -> later()
            list == null && Terminals.shown == Tab.Remote -> show(Tab.Claude)   // a tab apart, opened from Settings: Back returns to Claude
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
            // First, so the user's part is done while they're here, and the rest runs by itself after the Download tap.
            Step.ask("Get alerts from Claude", "Allow", "When Claude needs you, or when a long task is done.",
                help = "Android didn't ask? Turn on notifications for Airplane Mode Code in Android's Settings.\nDon't want alerts? Tap Skip.",
                optional = true, done = { notifies() }) { ask(NOTIFICATIONS, ASK_NOTIFICATIONS) },
            Step.ask(Access.FILES_SUMMARY, "Allow", "Android calls this All files access.",
                help = "Can't find it? Search Android's Settings for All files access.\n" +
                    "Don't want this now? Tap Skip. You can turn it on later in ⋮ → Settings → ${Access.FILES_TITLE}.",
                optional = true, done = { Access.files() }) { openPage(Access.filesPage(it)) },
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
                Terminals.launch(sandbox, Tab.Claude, app)
                main.post { RemoteSupervisor.ensure(app) }
            } catch (e: Exception) {
                startFailed(Tab.Claude, e) { sandbox.bootstrap(it); Terminals.launch(sandbox, Tab.Claude, app) }
            } finally {
                busy.set(false)
            }
        }
    }

    /** (Re)starts [tab]'s session and shows it; not while setup, or any step, is running. */
    private fun restart(tab: Tab, resume: Session? = null) {
        if (settingUp) return
        if (working) return notNow()
        // Remote Control started by hand (Enter in its tab, after answering no, say) is Remote Control turned on.
        if (tab == Tab.Remote) RemoteSupervisor.setOn(this, true)
        checklist = null   // a module's list: as if Later
        val sandbox = sandbox
        val app = applicationContext
        thread {
            try { Terminals.launch(sandbox, tab, app, resume) }
            catch (e: Exception) { startFailed(tab, e) { Terminals.launch(sandbox, tab, app, resume) } }
        }
    }

    /** No session starts while Claude starts or a step changes the sandbox: said, so a tap doesn't seem lost. */
    private fun notNow() = Toast.makeText(this, "Please wait. The app is still busy.", Toast.LENGTH_SHORT).show()

    /** Switches the screen to [tab], starting its session the first time. The others keep running. */
    private fun show(tab: Tab) {
        if (settingUp) return
        // One that would start, while it can't: the checklist stays, not a screen that can't follow.
        if (Terminals.sessions[tab] == null && working) return notNow()
        checklist = null   // a module's list: as if Later
        Terminals.autocorrect?.forget()
        // Leaving Remote Control's terminal, where its question may just have been answered: the notification looks again.
        if (Terminals.shown == Tab.Remote && tab != Tab.Remote) SessionService.rewake()
        Terminals.shown = tab
        Terminals.sessions[tab]?.let { attach(it) } ?: restart(tab)
    }

    /** Shows [s]; under Settings, if that's open, which stays: the user is still in it. */
    internal fun attach(s: TerminalSession) {
        setupPane.visibility = View.GONE
        terminal.visibility = View.VISIBLE
        terminalKeys.forEach { it.visibility = View.VISIBLE }
        Terminals.sessions.values.forEach { it.updateTerminalSessionClient(this) }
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
        if (hasFocus && wantsKeyboard()) showKeyboard()
    }

    /** A checklist that logs to setup's log, and waits while Claude starts or another list's step runs. */
    private fun checklist(title: String, steps: List<Step>, module: Module? = null, diagram: Diagram? = module?.diagram,
                          footer: List<Pair<String, () -> Unit>> = emptyList(), failed: Pair<Step, String>? = null,
                          summary: String? = module?.summary, finished: () -> Unit = {}) =
        Checklist(title, steps, module, summary, diagram, footer, failed, ::log, paused = { working }, finished = finished)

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

    /** The log under Details: drawn only while it's open, and only what it has grown by. */
    private fun showLog() {
        logView.visibility = if (showDetails) View.VISIBLE else View.GONE
        if (showDetails && logView.length() < setupLog.length) logView.append(setupLog, logView.length(), setupLog.length)
    }

    /** Draws the current checklist, with Details and the buttons for where it's at. */
    private fun showChecklist() {
        val list = checklist ?: return
        val module = list.module
        heading.text = when {
            !list.complete -> list.title
            module != null -> "${module.title} is on"
            else -> list.title
        }
        list.render(this, rows, ::sp)
        details.text = if (showDetails) "▾ Details" else "▸ Details"
        details.contentDescription = if (showDetails) "Hide details" else "Show details"
        showLog()
        footer.removeAllViews()
        fun button(label: String, onClick: () -> Unit) = footer.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setTextColor(getColor(R.color.accent))
            setOnClickListener { onClick() }
        })
        // A module's, finished: Claude restarted to see it, or later. Unfinished: leave it for later, or don't want it after
        // all. Any other: its own.
        if (list.running == null) when {
            module == null -> list.footer.forEach { (label, action) -> button(label, action) }
            list.complete -> { button("Later") { back() }; button("Restart Claude") { back(); restartClaude() } }
            else -> { button("Turn off") { turnOff(module) }; button("Later") { later() } }
        }
        terminal.visibility = View.INVISIBLE
        terminalKeys.forEach { it.visibility = View.INVISIBLE }   // what they send goes to a terminal
        setupPane.visibility = View.VISIBLE
    }

    // ---------------- extra keys ----------------

    private fun keysRow() = LinearLayout(this).apply {
        setBackgroundColor(getColor(R.color.bar))
        gravity = Gravity.CENTER_VERTICAL
        setPadding(sp(4f), 0, sp(4f), 0)   // the end keys stand clear of the screen's edge
        val gap = sp(3f)
        // A keycap: rounded, a step lighter than the row, on a darker edge a little below it, as a key sits on a keyboard.
        fun cap() = RippleDrawable(ColorStateList.valueOf(getColor(R.color.key_pressed)), LayerDrawable(arrayOf(
            GradientDrawable().apply { cornerRadius = sp(7f).toFloat(); setColor(getColor(R.color.key_edge)) },
            GradientDrawable().apply { cornerRadius = sp(7f).toFloat(); setColor(getColor(R.color.key)) },
        )).apply { setLayerInset(1, 0, 0, 0, sp(2f)) }, null)
        // A key you type with. [spoken]: what TalkBack says for a key whose label is a symbol or a short form.
        fun key(label: String, spoken: String, onClick: (View) -> Unit) = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            contentDescription = spoken
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, sp(7f), 0, sp(9f))   // ten keys share a phone's width; keep the row short (the edge takes 2 at the foot)
            maxLines = 1
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.key_label))
            gravity = Gravity.CENTER
            stateListAnimator = null   // flat, like the rest of the app
            background = cap()
            setOnClickListener { Terminals.autocorrect?.forget(); onClick(it) }   // the word being typed is unknown after any of these
        }.also { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(gap, sp(6f), gap, sp(6f)) }) }

        // A button that isn't a key (the mic, the menu): a line glyph, as Settings' are, with no keycap.
        fun glyph(icon: Int, spoken: String, onClick: (View) -> Unit) = ImageButton(context).apply {
            setImageResource(icon)
            setColorFilter(getColor(R.color.label))
            contentDescription = spoken
            scaleType = ImageView.ScaleType.CENTER
            setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId)
            setOnClickListener { Terminals.autocorrect?.forget(); onClick(it) }
        }.also { addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }

        fun send(keyCode: Int, mod: Int = 0) = { _: View ->
            // handleKeyCode dereferences the emulator, which exists only once a session is attached
            // and laid out — not during setup.
            if (terminal.currentSession?.emulator != null) terminal.handleKeyCode(keyCode, mod)
        }
        val esc = key("esc", "Escape", send(KeyEvent.KEYCODE_ESCAPE))
        typingKeys = listOf(
            key("tab", "Tab", send(KeyEvent.KEYCODE_TAB)),
            key("⇧tab", "Shift Tab", send(KeyEvent.KEYCODE_TAB, KeyHandler.KEYMOD_SHIFT)),   // Claude Code's mode switch
            key("ctrl", "Control") { setCtrl(!ctrl) }.also { ctrlKey = it },
            key("←", "Left arrow", send(KeyEvent.KEYCODE_DPAD_LEFT)),
            key("↑", "Up arrow", send(KeyEvent.KEYCODE_DPAD_UP)),
            key("↓", "Down arrow", send(KeyEvent.KEYCODE_DPAD_DOWN)),
            key("→", "Right arrow", send(KeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        terminalKeys = listOf(esc, glyph(R.drawable.ic_mic, "Voice typing") { listen() })
        glyph(R.drawable.ic_more, "Menu") { menu(it) }
    }

    /**
     * The add-ons tip: a card over the key row (a bulb, a title, where to go, and ✕). It takes its own room, so nothing
     * of the terminal is hidden under it. A tap opens Settings at Add-ons; ✕ puts it
     * away for good, as opening Settings does.
     */
    private fun tipCard(): View {
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sp(12f), sp(10f), sp(4f), sp(10f))
            background = GradientDrawable().apply {
                cornerRadius = sp(12f).toFloat(); setColor(getColor(R.color.tip)); setStroke(sp(1f), getColor(R.color.tip_edge))
            }
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_tip); setColorFilter(getColor(R.color.accent)) },
                LinearLayout.LayoutParams(sp(24f), sp(24f)).apply { marginEnd = sp(12f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = AddOnsTip.TITLE; textSize = 14f; setTextColor(getColor(R.color.accent))
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(context).apply { text = withGlyph(AddOnsTip.BODY, "⋮", R.drawable.ic_more); textSize = 13f; setTextColor(getColor(R.color.key_label)) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageButton(context).apply {
                setImageResource(R.drawable.ic_close); setColorFilter(getColor(R.color.muted)); contentDescription = "Close tip"
                setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId)
                setOnClickListener { prefs(this@MainActivity).edit().putBoolean(AddOnsTip.SEEN, true).apply(); showTip(false) }
            }, LinearLayout.LayoutParams(sp(40f), sp(40f)))
            isClickable = true
            setOnClickListener { openSettings(addOns = true) }
            contentDescription = "${AddOnsTip.TITLE}. ${AddOnsTip.BODY}"
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, "Open Settings"))
                }
            }
        }
        return LinearLayout(this).apply {
            visibility = View.GONE
            setPadding(sp(8f), sp(8f), sp(8f), sp(8f))
            addView(card, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Claude Code's first run is over ([AddOnsTip.onboarded]): once it is, it stays so. Read off the main thread, every few seconds while it matters. */
    @Volatile private var claudeOnboarded = false
    private var onboardedAsked = 0L
    private fun checkOnboarded() {
        val now = SystemClock.elapsedRealtime()
        if (now - onboardedAsked < ONBOARDED_POLL_MS) return
        onboardedAsked = now
        val config = sandbox.hostFile("/root/.claude.json")
        thread { if (AddOnsTip.onboarded(readSandboxFile(config, limit = 16 shl 20))) claudeOnboarded = true }
    }

    /** The tip, shown or put away. */
    private fun showTip(due: Boolean) {
        tip.visibility = if (due) View.VISIBLE else View.GONE
    }

    private fun setCtrl(on: Boolean) {
        ctrl = on
        ctrlKey.setTextColor(getColor(if (on) R.color.accent else R.color.key_label))
        ctrlKey.stateDescription = if (on) "On" else null   // sticky: TalkBack says it's waiting for the next key
    }

    private fun menu(anchor: View) = PopupMenu(this, anchor).apply {
        // While setup's checklist shows, only what can't get in its way: Quit, and starting over (once no step runs).
        if (settingUp) {
            menu.add("Quit").setOnMenuItemClickListener { stop(applicationContext); true }
            if (!working) menu.add("Clean reinstall").setOnMenuItemClickListener { confirmReinstall(); true }
            return@apply
        }
        // The other terminal. Not Remote Control's, which has nothing to show: Settings opens it when there's something wrong.
        val shown = Terminals.shown
        val other = if (shown == Tab.Claude) Tab.Shell else Tab.Claude
        menu.add(other.title).setOnMenuItemClickListener { show(other); true }
        menu.add("Restart ${shown.title}").setOnMenuItemClickListener { restart(shown); true }
        recentSessions(menu)
        menu.add("Settings").setOnMenuItemClickListener { openSettings(); true }
        menu.add(if (RemoteSupervisor.on(this@MainActivity)) "Quit (stops Remote Control)" else "Quit").setOnMenuItemClickListener { stop(applicationContext); true }
    }.show()

    /** ⋮ → Recent sessions: Claude's past conversations, newest first, one tap to pick one up in the Claude tab. */
    private fun recentSessions(menu: Menu) {
        val on = Modules.enabled(this)
        val sub by lazy { menu.addSubMenu("Recent sessions") }
        for (session in recent) {
            val owner = on.find { it.sessions == session.dir }
            // A module's own only while it's on to pick them up; none whose file has gone since.
            if ((owner == null && session.dir != Sessions.CLAUDE) || !session.file.exists()) continue
            sub.add(owner?.let { marked(session.title, it.icon) } ?: session.title)
                .setOnMenuItemClickListener { restart(Tab.Claude, session); true }
        }
    }

    /** [text] with [symbol] drawn as the app's own [glyph], the size of the text around it: ⋮ as the key row shows it. */
    private fun withGlyph(text: String, symbol: String, glyph: Int): CharSequence = SpannableString(text).apply {
        val at = text.indexOf(symbol).takeIf { it >= 0 } ?: return@apply
        val size = sp(15f)
        val mark = getDrawable(glyph)!!.mutate().apply { setTint(getColor(R.color.key_label)); setBounds(0, 0, size, size) }
        setSpan(ImageSpan(mark, ImageSpan.ALIGN_CENTER), at, at + symbol.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** [title] with a small glyph ahead of it: in the list of sessions, the module's that kept it. */
    private fun marked(title: String, glyph: Int): CharSequence = SpannableString("  $title").apply {
        val size = sp(14f)
        val mark = getDrawable(glyph)!!.mutate().apply { setTint(getColor(R.color.label)); setBounds(0, 0, size, size) }
        setSpan(ImageSpan(mark, ImageSpan.ALIGN_CENTER), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** ⋮ → Settings; with [addOns], scrolled to them (the tip). The first time ever, the tip goes for good. */
    private fun openSettings(addOns: Boolean = false) {
        prefs(this).edit().putBoolean(AddOnsTip.SEEN, true).apply()
        showTip(false)
        settings?.let { if (addOns) it.showAddOns(); return }
        // Logged in since, in the Claude tab (which never leaves the app, so onResume says nothing): Remote Control tries now.
        RemoteSupervisor.ensure(this, again = true)
        settings = Settings(this, sandbox).also { root.addView(it.view); if (addOns) it.showAddOns() }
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
    private fun covered(yes: Boolean) = content.run {
        importantForAccessibility = if (yes) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        descendantFocusability = if (yes) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        if (yes) findFocus()?.clearFocus()   // the terminal's: it can only go to Settings now
    }

    /** Settings → Clean reinstall, once the user agrees: it deletes a lot, and one mis-tap shouldn't. */
    internal fun confirmReinstall() {
        if (working) return
        AlertDialog.Builder(this)
            .setTitle("Clean reinstall?")
            .setMessage("This ends every session. It deletes Alpine Linux, everything installed in it, and Claude Code, " +
                "which downloads again. All add-ons turn off.\n\nYour login, your settings and your files in /root and /workspace stay.")
            .setPositiveButton("Reinstall") { _, _ -> reinstall() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Back to a fresh sandbox (see [Sandbox.reset]) as the first row of setup's checklist, which then runs as on a first start. */
    private fun reinstall() {
        if (working) return
        Terminals.finishAll()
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
    /**
     * Settings, a module's switch from off: what it means said first, if it has something to say ([Module.warning]),
     * then [turnOn]. Not on a phone it can't work on ([Module.available]).
     */
    internal fun switchOn(module: Module) {
        if (working || settingUp || !module.available(this)) return
        val warning = module.warning ?: return turnOn(module)
        AlertDialog.Builder(this)
            .setTitle("Turn on ${module.title}?")
            .setMessage(warning)
            .setPositiveButton("Turn on") { _, _ -> turnOn(module) }
            .setNegativeButton("Cancel", null)
            .show()
    }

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
            .setMessage("Claude sees the change only after a restart. This conversation stays in ⋮ → Recent sessions." +
                (if (RemoteSupervisor.on(this)) " Remote Control restarts too. This ends sessions started from the Claude app." else ""))
            .setPositiveButton("Restart") { _, _ -> restartClaude() }
            .setNegativeButton("Later", null)
            .setOnDismissListener { then() }
            .show()
    }

    /** Claude, and Remote Control if it's on, started again: to read a change in their brief. */
    private fun restartClaude() {
        restart(Tab.Claude)
        RemoteSupervisor.ensure(this, restart = true)
    }

    /** Back from a checklist to the terminal that was showing. */
    private fun back() {
        checklist = null
        Terminals.current?.let(::attach) ?: show(Terminals.shown)
    }

    /**
     * Later, or Back, on a module's checklist: back to Settings, where it was turned on. Finished, back to the terminal,
     * as its Later button does: its other button was Restart Claude, so nothing more is asked.
     */
    private fun later() {
        if (checklist?.complete == true) return back()
        openSettings()   // first, so the terminal coming back under it doesn't raise the keyboard
        back()
    }

    /** Settings, a module's switch on, or its checklist's Turn off: off, and if the user says so, its downloads deleted too. */
    internal fun turnOff(module: Module) {
        if (working || settingUp) return
        val downloads = module.downloads(sandbox)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Turn off ${module.title}?")
            .setMessage("Claude can't use it after Claude restarts." +
                (downloads?.let { "\n\nAlso delete $it? If you turn it on again, it downloads them again." } ?: ""))
            .setNegativeButton("Cancel", null)
        if (downloads == null) dialog.setPositiveButton("Turn off") { _, _ -> switchOff(module, delete = false) }
        else dialog.setPositiveButton("Turn off, keep files") { _, _ -> switchOff(module, delete = false) }
            .setNeutralButton("Turn off, delete files") { _, _ -> switchOff(module, delete = true) }
        dialog.show()
    }

    /** Off; and with [delete], a checklist of one row that deletes its downloads, then the restart question. */
    private fun switchOff(module: Module, delete: Boolean) {
        if (working) return
        val sandbox = sandbox
        val app = applicationContext
        Modules.set(app, module, false)
        if (checklist?.module === module) later()
        if (!delete) return offerRestart()
        val deleted = AtomicBoolean(false)
        val step = Step.work("Delete its files", done = { deleted.get() }) {
            module.deleteDownloads(app, sandbox, it)
            deleted.set(true)
        }
        // Ticked, under the restart question; then the terminal.
        open(checklist("Turning off ${module.title}", listOf(step), footer = listOf("Later" to { ui?.later() })) {
            ui?.offerRestart { ui?.back() } ?: run { checklist = null }
        })
    }

    /**
     * Voice typing through the phone's own speech recognizer (no microphone permission here; the
     * recognizer app handles that). What it hears is pasted into the terminal that's showing; with a
     * checklist in its place, nowhere.
     */
    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        runCatching { startActivityForResult(intent, VOICE) }
            .onFailure { Toast.makeText(this, "This phone has no app for voice typing", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != VOICE || resultCode != RESULT_OK) return
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        if (checklist != null) return
        Terminals.autocorrect?.forget()
        Terminals.current?.emulator?.paste(text)
    }

    /** The phone screen is small again, or gone: the terminal's keyboard back, if the terminal has the screen ([onWindowFocusChanged] skipped it). */
    internal fun phoneScreenSmall() {
        if (hasWindowFocus() && wantsKeyboard()) showKeyboard()
    }

    /** The terminal shows, with nothing over it: the keyboard is its. */
    private fun wantsKeyboard() = terminal.visibility == View.VISIBLE && settings == null

    private fun showKeyboard() {
        // Not while the user holds the phone screen over the terminal: Android hands the request to its window, whose
        // keyboard then counts as up without showing, and the phone screen shrinks for it.
        if (PhoneScreenActivity.current?.let { it.held && !it.isFinishing } == true) return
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
            restart(Terminals.tabOf(session) ?: return false)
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
            Terminals.autocorrect?.forget()
            prefs(this).edit().putBoolean(AUTOCORRECT, on).apply()
        }

    /**
     * Remote Control's switch. It has nothing to show, so turning it on stays in Settings. The one exception is the first
     * time ever: Claude Code asks once whether to enable Remote Control, and that's the user's to answer, in its own
     * terminal. The app never types into Claude Code; it only reads whether the question was answered.
     */
    internal fun turnRemote(on: Boolean) {
        val app = applicationContext
        RemoteSupervisor.turned(app, on)
        if (!on) {
            if (Terminals.shown == Tab.Remote) show(Tab.Claude)
            return RemoteSupervisor.end(app)
        }
        thread {
            val answered = RemoteSupervisor.consented(app)
            main.post {
                if (!RemoteSupervisor.on(app)) return@post   // turned off again meanwhile
                if (answered) { RemoteSupervisor.ensure(app); settings?.refresh(); return@post }
                if (isDestroyed) return@post
                Toast.makeText(this, "Claude Code asks this one time. Type y to allow Remote Control.", Toast.LENGTH_LONG).show()
                val from = Terminals.shown
                showRemote()
                awaitAnswer(from, SystemClock.elapsedRealtime())
            }
        }
    }

    /**
     * The first time, while its tab shows for Claude Code's question: once it's answered, back to Settings over [from], where
     * the user turned it on. Yes (Claude Code's config says so): after a moment to see it start. No, or it couldn't start:
     * at once, and Settings says which. Looked at each second, only until then, or until the user leaves the tab.
     */
    private fun awaitAnswer(from: Tab, since: Long) {
        val app = applicationContext
        main.postDelayed(object : Runnable {
            override fun run() {
                val poll = this
                if (isDestroyed) return
                // The session this start made: not there yet while proot gets ready (a second or two), and its tab with it.
                val s = Terminals.sessions[Tab.Remote]?.takeIf { RemoteSupervisor.since >= since }
                    ?: return run { if (SystemClock.elapsedRealtime() - since < START_WAIT_MS) main.postDelayed(poll, POLL_MS) }
                if (!answering()) return   // left it already
                thread {
                    val yes = RemoteSupervisor.consented(app)
                    main.post {
                        when {
                            yes -> main.postDelayed({ backFromAnswer(from) }, ANSWERED_MS)
                            !s.isRunning -> backFromAnswer(from)
                            else -> main.postDelayed(poll, POLL_MS)
                        }
                    }
                }
            }
        }, POLL_MS)
    }

    /** Still in Remote Control's tab, for its question: not gone, nor back in Settings. */
    private fun answering() = !isDestroyed && Terminals.shown == Tab.Remote && settings == null

    private fun backFromAnswer(from: Tab) {
        if (!answering()) return
        show(from)
        openSettings()
    }

    /** Remote Control's tab, from Settings: started if it isn't running. To answer its question, or see why it stopped. */
    internal fun showRemote() {
        closeSettings()
        if (Terminals.sessions[Tab.Remote]?.isRunning == true) show(Tab.Remote) else restart(Tab.Remote)
    }

    private fun corrector(session: TerminalSession): Autocorrect? {
        if (session !== Terminals.sessions[Tab.Claude] || !autocorrects) return null
        return Terminals.autocorrect ?: Autocorrect(applicationContext) { Terminals.sessions[Tab.Claude]?.write(it) }.also { Terminals.autocorrect = it }
    }
    override fun onEmulatorSet() {}

    // ---------------- TerminalSessionClient ----------------

    override fun onTextChanged(changedSession: TerminalSession) {
        if (changedSession === Terminals.current) terminal.onScreenUpdated()
    }

    override fun onSessionFinished(finishedSession: TerminalSession) {
        Terminals.sessionEnded(finishedSession, applicationContext)
        if (finishedSession === Terminals.current) terminal.onScreenUpdated()   // its notice
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession) {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return
        val text = clip.getItemAt(0).coerceToText(this).toString()
        if (text.isNotEmpty()) { Terminals.autocorrect?.forget(); session.emulator?.paste(text) }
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
        @SuppressLint("InlinedApi") private const val NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS   // asked from Android 13 (notifies)
        private const val ASK_NOTIFICATIONS = 1
        private const val ASK_LOCAL_NETWORK = 2
        /** Quicker than anyone answers Android's prompt: it wasn't shown. */
        private const val UNASKED_MS = 500L
        private const val VOICE = 2   // startActivityForResult codes; modules use 100 and up
        private const val AUTOCORRECT = "autocorrect"
        /** How often Remote Control's tab is looked at for the answer to its question ([awaitAnswer]). */
        private const val POLL_MS = 1_000L
        /** How often the add-ons tip asks whether Claude Code's first run is over. */
        private const val ONBOARDED_POLL_MS = 3_000L
        /** How long its session may take to be in place, before the answer is no longer waited for. */
        private const val START_WAIT_MS = 30_000L
        /** After yes to Claude Code's question, how long its tab stays to show it starting, before Settings comes back. */
        private const val ANSWERED_MS = 1_500L
        /**
         * Shown before Claude Code is downloaded, as the iOS app's longer notice is. Claude Code isn't this
         * app's to hand out: it's Anthropic's (© Anthropic PBC), under its own license. So its download, the
         * latest from npm, is the user's call, made by a tap, never automatic.
         */
        private const val CLAUDE_NOTICE = "Made by Anthropic, not part of this app. About 200 MB. " +
            "If you download it, you accept [Anthropic's terms](https://code.claude.com/docs/en/legal-and-compliance)."
        /** What setup's last row installs, in its words. */
        private const val BASE_TOOLS = "bash, Python, Node.js, git and more"

        private val main = Handler(Looper.getMainLooper())
        /** Claude starting ([launchClaude]). */
        private val busy = AtomicBoolean(false)
        private val setupLog = StringBuilder()
        /** The checklist on screen in place of the terminal, if any; touched on main only. */
        private var checklist: Checklist? = null
        private var showDetails = false
        /** Claude starting, or a checklist's step running, shown or not: nothing else may start meanwhile. */
        internal val working get() = busy.get() || Checklist.anyRunning
        /** Setup's checklist, as [boot] last made it. */
        private var setup: Checklist? = null
        /** Setup's checklist is showing: until it's done, the rest of the app waits. */
        internal val settingUp get() = checklist.let { it != null && it === setup }

        private var ui: MainActivity? = null
        /** The activity, if there is one: the terminals' client, and where the phone screen hands the keyboard back ([phoneScreenSmall]). */
        internal val terminalActivity get() = ui

        /** Settings drawn again from what's set, if it's open. */
        fun refreshSettings() { ui?.settings?.refresh() }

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

        private fun log(line: String) {
            main.post {
                setupLog.append(line).append('\n')
                ui?.showLog()
            }
        }

        /** Something a checklist waits on has happened elsewhere (a Shizuku prompt's answer): look again. */
        fun recheck() = main.post { checklist?.advance() }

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
                val start = Step.work("Start ${tab.title}", help = "Make sure the phone has free space, then tap Retry.", done = { started.get() }) {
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
            Terminals.quit = true
            main.post {
                RemoteSupervisor.quit(ctx.applicationContext)
                Terminals.finishAll()
                // Forgotten, not just ended: the app opened again starts Claude afresh, not at "Press Enter to start it again".
                Terminals.sessions.clear()
                Modules.all.forEach { runCatching { it.stop(ctx) } }
                SessionService.stop(ctx)
                ui?.finishAndRemoveTask()
            }
        }
    }
}
