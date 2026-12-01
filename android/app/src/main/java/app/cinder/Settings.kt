package app.cinder

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.cinder.module.Choice
import app.cinder.module.Module
import app.cinder.module.Modules

/**
 * ⋮ → Settings, over the whole screen until Back, laid out like Android's own: a glyph that says what
 * each row is without the words, its title, and a switch. An add-on with options of its own opens a
 * second screen for them, in the same pane ([page]). Every row goes through [MainActivity]'s own flows,
 * and the screen is drawn again from what's set whenever the window gets focus back ([refresh]): a
 * dialog of theirs closed, or the user came back from elsewhere.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")   // the platform's Switch: no AppCompat here
internal class Settings(private val activity: MainActivity, private val sandbox: Sandbox) {
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(activity).apply { addView(list) }
    private val title = text("Settings", 20f, Color.WHITE).apply { isAccessibilityHeading = true }
    /** The add-on whose own screen is showing; null for the list. */
    private var page: Module? = null
    /** Until when taps are ignored: a second one before the dialog the first opened is up would open another. */
    private var quiet = 0L

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(activity.getColor(R.color.ground))
        isClickable = true   // touches stop here, not at the terminal under it
        addView(bar(), LinearLayout.LayoutParams(-1, dp(56)))
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    init { refresh() }

    fun refresh() {
        list.removeAllViews()
        // An add-on's screen only while it's on and ready: turned off, or its checklist back, meanwhile, it's the list.
        val choices = page?.takeIf { Modules.isOn(activity, it) && it.isReady(activity, sandbox) }?.choices(activity).orEmpty()
        if (choices.isEmpty()) page = null
        title.text = page?.title ?: "Settings"
        view.accessibilityPaneTitle = title.text
        if (page != null) options(choices) else main()
    }

    /** Back, or the bar's arrow: from an add-on's screen to the list; from the list, out of Settings. */
    fun back() = if (page == null) activity.closeSettings() else open(null)

    private fun open(module: Module?) {
        page = module
        refresh()
        scroll.scrollTo(0, 0)
    }

    private fun main() {
        header("General")
        row(R.drawable.ic_autocorrect, "Autocorrect", end = Switch(activity).apply { isChecked = activity.autocorrects }) {
            activity.autocorrects = !activity.autocorrects
            refresh()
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
                    on && options -> open(module)
                    else -> toggle()
                }
            }
        }
        header("Reset")
        row(R.drawable.ic_reinstall, "Clean reinstall", "Keeps your login and files") { activity.confirmReinstall() }
        // The app and its version: last, set apart as a group with no heading (the space an untitled category takes,
        // 16dp + 8dp + 8dp), as Android's Settings sets apart "About phone".
        list.addView(View(activity), LinearLayout.LayoutParams(-1, dp(32)))
        row(R.drawable.ic_about, "Cinder Lite", "Version " + activity.packageManager.getPackageInfo(activity.packageName, 0).versionName)
    }

    /** An add-on's own screen: its alternatives, one of them chosen, as a list of radio buttons; its actions (Get…) under its glyph. */
    private fun options(choices: List<Choice>) {
        for (choice in choices) {
            val radio = if (choice.restart) RadioButton(activity).apply { isChecked = choice.chosen } else null
            row(choice.icon.takeIf { radio == null }, choice.title, end = radio) {
                if (choice.chosen) return@row
                choice.choose()
                refresh()
                if (choice.restart) activity.offerRestart()
            }
        }
    }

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
                    onEnd: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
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

    /** Layout sizes in dp, so they keep to the glyphs' scale; text sizes stay sp (TextView's own unit). */
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
}
