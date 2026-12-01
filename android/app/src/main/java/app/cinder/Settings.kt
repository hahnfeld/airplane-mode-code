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
import app.cinder.module.Modules

/**
 * ⋮ → Settings, over the whole screen until Back, laid out like Android's own: a glyph that says what
 * each row is without the words, its title, and a switch or radio button. Every row goes through
 * [MainActivity]'s own flows, and the list is drawn again from what's set whenever the window gets
 * focus back ([refresh]): a dialog of theirs closed, or the user came back from elsewhere.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")   // the platform's Switch: no AppCompat here
internal class Settings(private val activity: MainActivity, private val sandbox: Sandbox) {
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    /** Until when taps are ignored: a second one before the dialog the first opened is up would open another. */
    private var quiet = 0L

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(activity.getColor(R.color.ground))
        isClickable = true   // touches stop here, not at the terminal under it
        accessibilityPaneTitle = "Settings"
        addView(bar(), LinearLayout.LayoutParams(-1, dp(56)))
        addView(ScrollView(activity).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    init { refresh() }

    fun refresh() {
        list.removeAllViews()
        header("General")
        row(R.drawable.ic_autocorrect, "Autocorrect", end = Switch(activity).apply { isChecked = activity.autocorrects }) {
            activity.autocorrects = !activity.autocorrects
            refresh()
        }
        header("Modules")
        val enabled = Modules.enabled(activity)
        for (module in Modules.all) {
            val on = module in enabled
            // On, with its checklist unfinished: the row brings the checklist back, the switch turns it off.
            val unfinished = on && !module.isReady(activity, sandbox)
            val toggle = { if (on) activity.turnOff(module) else activity.turnOn(module) }
            row(module.icon, module.title, if (unfinished) "Finish setup" else module.about, Switch(activity).apply { isChecked = on },
                onEnd = toggle.takeIf { unfinished }) { if (unfinished) activity.turnOn(module) else toggle() }
            // Its own entries, under it: alternatives, one of them chosen, and actions (Get…), which have no button.
            if (on) for (choice in module.choices(activity)) {
                val radio = if (choice.restart) RadioButton(activity).apply { isChecked = choice.chosen } else null
                row(null, choice.title, end = radio) {
                    if (choice.chosen) return@row
                    choice.choose()
                    refresh()
                    if (choice.restart) activity.offerRestart()
                }
            }
        }
        header("Sandbox")
        row(R.drawable.ic_reinstall, "Reinstall sandbox", "Keeps your login and /workspace") { activity.confirmReinstall() }
        row(R.drawable.ic_about, "Cinder Lite", "Version " + activity.packageManager.getPackageInfo(activity.packageName, 0).versionName)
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
            setOnClickListener { activity.closeSettings() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(4); marginEnd = dp(20) })
        addView(text("Settings", 20f, Color.WHITE).apply { isAccessibilityHeading = true })
    }

    private fun header(title: String) = list.addView(text(title, 14f, Checklist.ORANGE).apply {
        typeface = Typeface.DEFAULT_BOLD
        isAccessibilityHeading = true
        setPadding(dp(16), dp(20), dp(16), dp(4))   // at the screen's edge, over the glyphs: a level above the rows
    })

    /**
     * Glyph, title, [summary] and [end]: a switch or radio button, which only shows, as the whole row is what's
     * tapped; unless [onEnd], which makes it a target of its own. A row with no glyph is one under a module: set in
     * from the module's name, and quieter.
     */
    private fun row(icon: Int?, title: String, summary: String? = null, end: CompoundButton? = null,
                    onEnd: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (icon == null) 48 else 56)
            setPadding(dp(if (icon == null) 96 else 16), dp(10), dp(16), dp(10))
            if (onClick != null) {
                setBackgroundResource(attr(android.R.attr.selectableItemBackground))
                setOnClickListener { tap(onClick) }
            }
            // The switch or radio button isn't focusable itself: the row says its state.
            if (end != null) stateDescription = when {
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
        row.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(if (icon == null) text(title, 15f, Color.LTGRAY) else text(title, 16f, Color.WHITE))
            // A row with a switch of its own is a module waiting on its setup: its summary asks for that.
            if (summary != null) addView(text(summary, 14f, if (onEnd != null) Checklist.ORANGE else Color.LTGRAY))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) row.addView(end.apply {
            isFocusable = onEnd != null
            if (onEnd == null) isClickable = false
            else { contentDescription = title; setOnClickListener { tap(onEnd) } }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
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
