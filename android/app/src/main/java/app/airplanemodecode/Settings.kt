package app.airplanemodecode

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.airplanemodecode.module.Module
import app.airplanemodecode.module.Modules

/**
 * ⋮ → Settings, over the whole screen until Back, laid out like Android's own: a glyph that says what
 * each row is without the words, its title, and a switch. An add-on with options of its own opens a
 * second screen for them, in the same pane ([page]), as the app's own row opens Credits. Every row goes through [MainActivity]'s own flows,
 * and the screen is drawn again from what's set whenever the window gets focus back ([refresh]): a
 * dialog of theirs closed, or the user came back from elsewhere.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")   // the platform's Switch: no AppCompat here
internal class Settings(private val activity: MainActivity, private val sandbox: Sandbox) {
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(activity).apply { addView(list) }
    private val title = text("Settings", 20f, Color.WHITE).apply { isAccessibilityHeading = true }
    /** The screen showing over the list (an add-on's options, Credits, the notices); null for the list. */
    private var page: Page? = null
    /** Until when taps are ignored: a second one before the dialog the first opened is up would open another. */
    private var quiet = 0L

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(activity.getColor(R.color.ground))
        isClickable = true   // touches stop here, not at the terminal under it
        addView(bar(), LinearLayout.LayoutParams(-1, dp(56)))
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private val name = activity.applicationInfo.loadLabel(activity.packageManager).toString()
    private val version = "Version " + activity.packageManager.getPackageInfo(activity.packageName, 0).versionName

    /** A screen in the pane: its bar title, the one Back returns to (null: the list), and its rows; false if it has none now. */
    private class Page(val title: String, val up: Page?, val draw: () -> Boolean)

    init { refresh() }

    fun refresh() {
        list.removeAllViews()
        if (page?.draw?.invoke() == false) page = null
        title.text = page?.title ?: "Settings"
        view.accessibilityPaneTitle = title.text
        if (page == null) main()
    }

    /** Back, or the bar's arrow: a screen back; from the list, out of Settings. */
    fun back() = page?.let { open(it.up) } ?: activity.closeSettings()

    private fun open(to: Page?) {
        page = to
        refresh()
        scroll.scrollTo(0, 0)
    }

    private fun main() {
        header("General")
        row(R.drawable.ic_autocorrect, "Autocorrect", end = Switch(activity).apply { isChecked = activity.autocorrects }) {
            activity.autocorrects = !activity.autocorrects
            refresh()
        }
        // A switch like Autocorrect's: the row turns it on and off. Only when something's wrong does the row open its terminal,
        // to see why (or answer it), with the switch a target of its own. Running, the name the Claude app knows this phone by.
        val remote = activity.remoteControl
        val problem = activity.remoteProblem
        val summary = problem ?: when {
            remote && MainActivity.remoteUp -> "On: shows as ${MainActivity.remoteHost} in the Claude app"
            remote && (MainActivity.remoteRunning || MainActivity.remoteStarting) -> "Starting…"
            else -> "Use this phone from the Claude app"
        }
        val toggle = { activity.remoteControl = !remote; refresh() }
        row(R.drawable.ic_remote_control, "Remote Control", summary, Switch(activity).apply { isChecked = remote }, alert = problem != null,
            onEnd = toggle.takeIf { problem != null }) {
            if (problem != null) activity.showRemote() else toggle()
        }.takeIf { problem != null }?.let { clickAction(it, "show Remote Control") }
        // Android's limit on the processes apps start, where it has one: any session can set it off, and it ends them all.
        // Its switch is on when the limit is lifted. Once the app has had to end a command for it, the row says so.
        if (ProcessGuard.Limit.applies) {
            val limit = ProcessGuard.Limit
            val limited = limit.on(activity)
            val warn = limited && ProcessGuard.ended
            val summary = when {
                warn -> "Ended a command to stay under Android's limit. Turn this on to stop that"
                limited -> "Android can end Claude when it runs many commands at once. Lifts that limit, for all apps"
                limit.setByShell(activity) -> "On: Android's process limit is lifted, for all apps"
                else -> "On: lifted while Developer options stay on"
            }
            val row = row(R.drawable.ic_phone, "Keep Android from stopping Claude", summary, Switch(activity).apply { isChecked = !limited },
                alert = warn) { activity.processLimit(off = limited) }
            activity.processLimitLeaves()?.let { clickAction(row, it) }
        }
        header("Add-ons")
        val enabled = Modules.enabled(activity)
        for (module in Modules.all) {
            val on = module in enabled
            val unfinished = on && !module.isReady(activity, sandbox)
            val options = module.choices(activity).isNotEmpty()
            val toggle = { if (on) activity.turnOff(module) else activity.turnOn(module) }
            // Its switch is a target of its own while the row opens something: its checklist, while that's unfinished,
            // or its options. Off, the row turns it on, as the switch does: its checklist, then its options.
            row(module.icon, module.title, if (unfinished) "Finish setup" else module.about, Switch(activity).apply { isChecked = on },
                alert = unfinished, onEnd = toggle.takeIf { unfinished || options }) {
                when {
                    unfinished -> activity.turnOn(module)
                    on && options -> open(Page(module.title, null) { options(module) })
                    else -> toggle()
                }
            }
        }
        header("Reset")
        row(R.drawable.ic_reinstall, "Clean reinstall", "Keeps your login and files") { activity.confirmReinstall() }
        // The app and its version: last, set apart as a group with no heading (the space an untitled category takes,
        // 16dp + 8dp + 8dp), as Android's Settings sets apart "About phone".
        list.addView(View(activity), LinearLayout.LayoutParams(-1, dp(32)))
        row(R.drawable.ic_about, name, version) { open(Page("Credits", null) { credits(); true }) }
    }

    /** An add-on's own screen: its alternatives, one of them chosen, as a list of radio buttons; its actions (Get…) under its glyph. */
    private fun options(module: Module): Boolean {
        // Only while it's on and ready: turned off, or its checklist back, meanwhile, it's the list.
        val choices = module.takeIf { Modules.isOn(activity, it) && it.isReady(activity, sandbox) }?.choices(activity).orEmpty()
        for (choice in choices) {
            val radio = if (choice.restart) RadioButton(activity).apply { isChecked = choice.chosen } else null
            row(choice.icon.takeIf { radio == null }, choice.title, end = radio) {
                if (choice.chosen) return@row
                choice.choose()
                refresh()
                if (choice.restart) activity.offerRestart()
            }
        }
        return choices.isNotEmpty()
    }

    /** Who this app owes: Cinder first, whose sandbox it's built on; then what it ships, from the notices. */
    private fun credits() {
        header("Built on")
        link("Cinder", "By SmallAICreator, who worked out how to run Claude Code on Alpine Linux on a phone. " +
            "This app is built on that work.", "https://huggingface.co/SmallAICreator/cinder")
        row(null, "Claude Code", "Anthropic's software, not part of this app: you download it at setup. " +
            "This app isn't affiliated with Anthropic.")
        header("Included")
        row(null, "proot", "Runs Linux on Android · GPL-2.0")
        row(null, "Alpine Linux", "The Linux system · GPL-2.0, MIT and others")
        row(null, "Termux terminal view", "The terminal · Apache-2.0")
        row(null, "Noto Sans Symbols 2", "The terminal's symbols · SIL OFL 1.1")
        row(null, "Shizuku API", "For Phone Use · MIT")
        row(null, "Google ML Kit", "For Offline Model · not open source")
        row(null, "All notices and licenses", "Versions, sources and full texts") { open(Page("Notices and licenses", page) { notices(); true }) }
        list.addView(View(activity), LinearLayout.LayoutParams(-1, dp(32)))
        row(null, name, "$version · MIT licensed\nBy Matt Hahnfeld")
    }

    /** The notices file that ships in the APK, under its own headings, then each license text it names: to read, and copy. */
    private fun notices() {
        val read = { file: String -> activity.assets.open("licenses/$file").bufferedReader().use { it.readText() } }
        val notices = read(NOTICES).split(Regex("^#+ ", RegexOption.MULTILINE)).filter { it.isNotBlank() }
            .map { it.substringBefore('\n') to it.substringAfter('\n') }
        val texts = (activity.assets.list("licenses").orEmpty().sorted() - NOTICES).map { it to read(it) }
        for ((heading, body) in notices + texts) {
            header(heading)
            list.addView(text(plain(body), 14f, Color.LTGRAY).apply {
                setTextIsSelectable(true)
                setPadding(dp(16), 0, dp(16), dp(8))
            })
        }
    }

    /** A row that opens [url] in the browser, and tells TalkBack so. */
    private fun link(title: String, summary: String, url: String) =
        clickAction(row(null, title, summary) { SessionService.openUrl(activity, url) }, "open in browser")

    /** Tells TalkBack what tapping [row] does, where its title alone doesn't say ("double-tap to [label]"). */
    private fun clickAction(row: View, label: String) = row.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, label))
        }
    })

    private fun bar() = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(activity.getColor(R.color.bar))
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_back)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Back"
            isFocusable = true
            setBackgroundResource(attr(android.R.attr.selectableItemBackgroundBorderless))
            setOnClickListener { back() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(4); marginEnd = dp(20) })
        addView(title)
    }

    /** A group's heading, as Android's Settings has them: 14sp medium in the accent, over the glyphs, 24dp above, 8dp below. */
    private fun header(title: String) = list.addView(text(title, 14f, Checklist.ORANGE).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isAccessibilityHeading = true
        setPadding(dp(16), dp(24), dp(16), dp(8))
    })

    /**
     * Glyph, title, [summary] (in the accent if [alert]) and [end]: a switch, or a radio button, which leads, where a
     * glyph would be. It only shows, as the whole row is what's tapped; unless [onEnd]: then the switch is a target of
     * its own, after a thin line, as SettingsLib's TwoTargetPreference has it (preference_two_target.xml): the line 1dp
     * by 32dp, 16dp after the text; the switch at the end of a frame at least 72dp wide.
     */
    private fun row(icon: Int?, title: String, summary: String? = null, end: CompoundButton? = null, alert: Boolean = false,
                    onEnd: (() -> Unit)? = null, onClick: (() -> Unit)? = null): View {
        val leading = icon == null && end is RadioButton
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)   // one line 56dp, two 72dp: the 16dp above and below the text makes the rest
            setPadding(dp(16), 0, dp(16), 0)
            clipToPadding = false   // a leading radio button's 32dp sits 4dp into the padding, centred where a glyph is
            if (onClick != null) {
                setBackgroundResource(attr(android.R.attr.selectableItemBackground))
                setOnClickListener { tap(onClick) }
            }
            // A switch or radio button that isn't a target of its own isn't focusable either: the row says its state.
            if (end != null && onEnd == null) stateDescription = when {
                end is RadioButton -> if (end.isChecked) "Selected" else "Not selected"
                end.isChecked -> "On"
                else -> "Off"
            }
        }
        if (icon != null) row.addView(ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(Color.LTGRAY)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(32) })
        end?.apply {
            isFocusable = onEnd != null
            if (onEnd == null) isClickable = false
            // On a change, not a click: dragging the thumb changes it too.
            else { contentDescription = title; setOnCheckedChangeListener { _, _ -> tap(onEnd) } }
        }
        if (leading) row.addView(end, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(-4); marginEnd = dp(28) })
        // Text from 72dp on every row, glyph or not.
        row.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(16))
            addView(text(title, 16f, Color.WHITE))
            if (summary != null) addView(text(summary, 14f, if (alert) Checklist.ORANGE else Color.LTGRAY))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (icon == null && !leading) marginStart = dp(56) })
        if (end != null && !leading) {
            if (onEnd == null) row.addView(end, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
            else {
                row.addView(View(activity).apply { setBackgroundResource(attr(android.R.attr.listDivider)) },
                    LinearLayout.LayoutParams(dp(1), dp(32)).apply { marginStart = dp(16) })
                // A Switch draws at its end: one 72dp wide is where every other switch is, with all of the frame to tap.
                row.addView(end.apply { minWidth = dp(72) }, LinearLayout.LayoutParams(-2, -1))
            }
        }
        list.addView(row)
        return row
    }

    private fun tap(action: () -> Unit) {
        if (SystemClock.uptimeMillis() < quiet) return
        quiet = SystemClock.uptimeMillis() + 600
        action()
    }

    private fun text(s: String, size: Float, color: Int) = TextView(activity).apply {
        text = s
        textSize = size
        setTextColor(color)
    }

    private fun attr(id: Int) = TypedValue().also { activity.theme.resolveAttribute(id, it, true) }.resourceId

    private companion object {
        const val NOTICES = "THIRD-PARTY-NOTICES.md"

        /** Text to read on a phone: Markdown's marks gone, a table's rows a paragraph each, each paragraph one line, to wrap. */
        fun plain(s: String) = s.lines().filterNot { it.startsWith("|-") }
            .joinToString("\n") { if (it.startsWith("|")) it.trim('|', ' ').replace(" | ", " · ") + "\n" else it.trim() }
            .replace(Regex("(?<!\n)\n(?!\n)"), " ").replace(Regex("\n{3,}"), "\n\n").trim()
            .replace(Regex("\\[(.+?)]\\((.+?)\\)"), "$1 ($2)").replace("**", "").replace("`", "")
    }

    /** Layout sizes in dp, so they keep to the glyphs' scale; text sizes stay sp (TextView's own unit). */
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
}
