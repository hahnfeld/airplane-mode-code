package app.airplanemodecode

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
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
import android.widget.Toast
import app.airplanemodecode.module.Module
import app.airplanemodecode.module.Modules
import app.airplanemodecode.module.phone.ShizukuBridge
import kotlin.concurrent.thread

/**
 * ⋮ → Settings, over the whole screen until Back, laid out like Android's own: a glyph that says what
 * each row is without the words, its title, and a switch. An add-on with options of its own opens a
 * second screen for them, in the same pane ([page]), as the app's own row opens Credits. Rows go through [MainActivity]'s own flows,
 * all but the process limit's ([processLimit]), and the screen is drawn again from what's set whenever the window gets focus back ([refresh]): a
 * dialog of theirs closed, or the user came back from elsewhere.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")   // the platform's Switch: no AppCompat here
internal class Settings(private val activity: MainActivity, private val sandbox: Sandbox) {
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(activity).apply { addView(list) }
    private val title = text("Settings", 20f, Color.WHITE).apply { isAccessibilityHeading = true }
    /** The screen showing over the list (an add-on's options, Credits, the notices); null for the list. */
    private var page: Page? = null
    /** What Claude could reach when the user went to change it ([watch]), until it's changed; null otherwise. */
    private var accessWas: Pair<Boolean, Boolean>? = null
    private fun access() = Access.files() to Access.localNetwork(activity)
    private fun watch() { accessWas = access() }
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
        // Back from Android's page or prompt with what Claude may reach changed: it takes effect when Claude restarts.
        accessWas?.let { was -> if (was != access()) { accessWas = null; activity.offerRestart() } }
        list.removeAllViews()
        if (page?.draw?.invoke() == false) page = null
        title.text = page?.title ?: "Settings"
        view.accessibilityPaneTitle = title.text
        if (page == null) main()
    }

    /** The list, scrolled to its Add-ons heading: the add-ons tip's tap ([AddOnsTip]). After layout, to know where it is. */
    fun showAddOns() {
        if (page != null) open(null)
        scroll.post {
            val heading = (0 until list.childCount).map(list::getChildAt).firstOrNull { (it as? TextView)?.text == ADD_ONS }
            heading?.let { scroll.scrollTo(0, it.top) }
        }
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
        row(R.drawable.ic_autocorrect, "Autocorrect", "Fix spelling as you type to Claude", Switch(activity).apply { isChecked = activity.autocorrects }) {
            activity.autocorrects = !activity.autocorrects
            refresh()
        }
        // A switch like Autocorrect's: the row turns it on and off. Only when something's wrong does the row open its terminal,
        // to see why (or answer it), with the switch a target of its own. Running, the name the Claude app knows this phone by.
        val remote = RemoteSupervisor.on(activity)
        val problem = RemoteSupervisor.problem(activity)
        val summary = problem ?: when {
            remote && RemoteSupervisor.up -> "On: shows as ${RemoteSupervisor.host} in the Claude app"
            remote && (RemoteSupervisor.running || RemoteSupervisor.starting) -> "Starting…"
            else -> "Use this phone from the Claude app"
        }
        val toggle = { activity.turnRemote(!remote); refresh() }
        row(R.drawable.ic_remote_control, "Remote Control", summary, Switch(activity).apply { isChecked = remote }, alert = problem != null,
            onEnd = toggle.takeIf { problem != null }, click = "see why".takeIf { problem != null }) {
            if (problem != null) activity.showRemote() else toggle()
        }
        // What Claude may reach outside the sandbox. Android's to allow: each switch opens Android's prompt or page, and
        // shows what Android says, read afresh. Claude learns of a change when it restarts ([watch]).
        // Turning one off ends the app (Android does), so that's asked first (confirmAccessOff).
        val files = Access.files()
        row(R.drawable.ic_folder, Access.FILES_TITLE, Access.FILES_SUMMARY, Switch(activity).apply { isChecked = files },
            click = "open Android's setting") {
            watch()
            if (files) activity.confirmAccessOff(Access.FILES_TITLE, Access.filesPage(activity)) else activity.openPage(Access.filesPage(activity))
        }
        if (Access.asksLocalNetwork) {
            val lan = Access.localNetwork(activity)
            row(R.drawable.ic_network, Access.LOCAL_NETWORK_TITLE, Access.LOCAL_NETWORK_SUMMARY, Switch(activity).apply { isChecked = lan },
                click = if (lan) "open Android's setting" else "allow") {
                watch()
                if (lan) activity.confirmAccessOff(Access.LOCAL_NETWORK_TITLE, Access.appPage(activity), Access.LOCAL_NETWORK_OFF_HINT)
                else activity.askLocalNetwork()
            }
        }
        // Android's limit on the processes apps start, where it has one: any session can set it off, and it ends them all.
        // Its switch is on when the limit is lifted. Once the app has had to end a command for it, the row says so.
        if (ProcessGuard.Limit.applies) {
            val limit = ProcessGuard.Limit
            val limited = limit.on(activity)
            val warn = limited && ProcessGuard.ended
            val summary = when {
                warn -> "The app ended a command to stay under Android's limit. Turn this on to stop that."
                limited -> "Android may stop Claude when it runs many commands. This turns off that limit for all apps."
                limit.setByShell(activity) -> "On: Android's limit is off for all apps"
                else -> "On while Developer options stay on"
            }
            row(R.drawable.ic_phone, "Keep Android from stopping Claude", summary, Switch(activity).apply { isChecked = !limited },
                alert = warn, click = processLimitLeaves()) { processLimit(off = limited) }
        }
        header(ADD_ONS)
        val enabled = Modules.enabled(activity)
        for (module in Modules.all) {
            val on = module in enabled
            // One this phone can't run, and isn't on: said, with a switch that stays off. A tap says why.
            val why = if (on) null else module.unavailable(activity)
            if (why != null) {
                row(module.icon, module.title, NOT_AVAILABLE, Switch(activity).apply { isChecked = false; isEnabled = false }) {
                    Toast.makeText(activity, why, Toast.LENGTH_LONG).show()
                }
                continue
            }
            val unfinished = on && !module.isReady(activity, sandbox)
            val options = module.choices(activity).isNotEmpty()
            val toggle = { if (on) activity.turnOff(module) else activity.switchOn(module) }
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
            choice.heading?.let(::header)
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
        link("Cinder", "By SmallAICreator. Cinder showed how to run Claude Code on Alpine Linux on a phone. " +
            "This app is built on it.", "https://huggingface.co/SmallAICreator/cinder")
        row(null, "Claude Code", "Made by Anthropic, not part of this app. You download it during setup. " +
            "This app is not affiliated with Anthropic.")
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
            list.addView(text(plain(body), 14f, activity.getColor(R.color.label)).apply {
                setTextIsSelectable(true)
                setPadding(dp(16), 0, dp(16), dp(8))
            })
        }
    }

    /** A row that opens [url] in the browser, and tells TalkBack so. */
    private fun link(title: String, summary: String, url: String) =
        row(null, title, summary, click = "open in browser") { SessionService.openUrl(activity, url) }

    /**
     * Android's phantom-process limit turned [off], or back on (Keep Android from stopping Claude): in one tap through Shizuku if
     * it's running and allowed; else Developer options, at its switch, for the user to flip (Android 14 and later); else
     * how to, from a computer. Settings shows what's set once the app's back in view, or at once after Shizuku's done.
     */
    private fun processLimit(off: Boolean) {
        val limit = ProcessGuard.Limit
        if (!ShizukuBridge.hasPermission()) return processLimitByHand(off)
        thread {
            val failed = runCatching { ShizukuBridge.shell(activity, limit.command(off)) }.isFailure
            activity.runOnUiThread {
                when {
                    failed -> processLimitByHand(off, "Shizuku couldn't change it. ")
                    // Back on, but still off: Developer options' switch has it off too, and only it can undo that.
                    !off && !limit.on(activity) -> limit.developerOptions(activity)?.let {
                        Toast.makeText(activity, "Also turn off \"Disable child process restrictions\", then come back", Toast.LENGTH_LONG).show()
                        runCatching { activity.startActivity(it) }
                    }
                }
                MainActivity.refreshSettings()
            }
        }
    }

    /**
     * Without Shizuku: Developer options, at the switch, for the user to flip, then come back (Android 14 and later),
     * unless the shell set it, which the switch can't undo; else the way to do it from a computer, to copy.
     */
    private fun processLimitByHand(off: Boolean, before: String = "") {
        val limit = ProcessGuard.Limit
        val developer = limit.developerOptions(activity)
        val shellSet = limit.setByShell(activity)
        when {
            developer != null && !shellSet -> {
                Toast.makeText(activity, "${before}Turn ${if (off) "on" else "off"} \"Disable child process restrictions\" (under Apps), then come back", Toast.LENGTH_LONG).show()
                runCatching { activity.startActivity(developer) }
            }
            Build.VERSION.SDK_INT >= 34 && !shellSet -> {
                Toast.makeText(activity, "${before}First turn on Developer options. Tap Build number 7 times, then come back.", Toast.LENGTH_LONG).show()
                runCatching { activity.startActivity(limit.aboutPhone()) }
            }
            else -> {
                val shizuku = if (ShizukuBridge.isRunning()) "Allow this app in Shizuku. Phone Use's checklist does this."
                    else "Start Shizuku. Turning on Phone Use sets it up."
                val why = if (shellSet) "It was set through Shizuku or adb, so only they can change it. " else ""
                AlertDialog.Builder(activity)
                    .setTitle("Shizuku needed")
                    .setMessage("$before$why$shizuku Then tap this switch again.\n\nOr run this from a computer:\n\nadb shell ${limit.command(off)}")
                    .setPositiveButton("OK", null)
                    .show()
                    .findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)   // the command, to copy
            }
        }
    }

    /** What tapping the limit's row does, for TalkBack, when it leaves the app ([processLimitByHand]'s first two ways); null when it's done here. */
    private fun processLimitLeaves() = "open Android's settings"
        .takeIf { !ShizukuBridge.hasPermission() && !ProcessGuard.Limit.setByShell(activity) && Build.VERSION.SDK_INT >= 34 }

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
    private fun header(title: String) = list.addView(text(title, 14f, activity.getColor(R.color.accent)).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isAccessibilityHeading = true
        setPadding(dp(16), dp(24), dp(16), dp(8))
    })

    /**
     * Glyph, title, [summary] (in the accent if [alert]) and [end]: a switch, or a radio button, which leads, where a
     * glyph would be. It only shows, as the whole row is what's tapped; unless [onEnd]: then the switch is a target of
     * its own, after a thin line, as SettingsLib's TwoTargetPreference has it (preference_two_target.xml): the line 1dp
     * by 32dp, 16dp after the text; the switch at the end of a frame at least 72dp wide. [click] tells TalkBack what
     * tapping the row does, where its title alone doesn't say ("double-tap to [click]").
     */
    private fun row(icon: Int?, title: String, summary: String? = null, end: CompoundButton? = null, alert: Boolean = false,
                    onEnd: (() -> Unit)? = null, click: String? = null, onClick: (() -> Unit)? = null): View {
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
            if (click != null) accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, click))
                }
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
            setColorFilter(activity.getColor(R.color.label))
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
            if (summary != null) addView(text(summary, 14f, activity.getColor(if (alert) R.color.accent else R.color.label)))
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
        // Ignored, the switch it flipped flips back: it shows what's set.
        if (SystemClock.uptimeMillis() < quiet) return refresh()
        quiet = SystemClock.uptimeMillis() + QUIET_MS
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
        const val ADD_ONS = "Add-ons"
        const val NOT_AVAILABLE = "Not available on this phone"
        /** How long after a tap the next is ignored ([quiet]). */
        const val QUIET_MS = 600L

        /** Text to read on a phone: Markdown's marks gone, a table's rows a paragraph each, each paragraph one line, to wrap. */
        fun plain(s: String) = s.lines().filterNot { it.startsWith("|-") }
            .joinToString("\n") { if (it.startsWith("|")) it.trim('|', ' ').replace(" | ", " · ") + "\n" else it.trim() }
            .replace(Regex("(?<!\n)\n(?!\n)"), " ").replace(Regex("\n{3,}"), "\n\n").trim()
            .replace(Regex("\\[(.+?)]\\((.+?)\\)"), "$1 ($2)").replace("**", "").replace("`", "")
    }

    /** Layout sizes in dp, so they keep to the glyphs' scale; text sizes stay sp (TextView's own unit). */
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
}
