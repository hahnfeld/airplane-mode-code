package app.cinder

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ContextThemeWrapper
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
 * each row is without the words, its title and a line on it, and a switch or radio button. Every row
 * goes through [MainActivity]'s own flows, and the list is drawn again from what's set whenever the
 * window gets focus back ([refresh]): a dialog of theirs closed, or the user came back from elsewhere.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")   // the platform's Switch: no AppCompat here
internal class Settings(private val activity: MainActivity, private val sandbox: Sandbox) {
    private val ctx = ContextThemeWrapper(activity, R.style.Theme_Cinder_Settings)
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.rgb(0x15, 0x13, 0x0F))
        isClickable = true   // touches stop here, not at the terminal under it
        addView(bar(), LinearLayout.LayoutParams(-1, sp(56f)))
        addView(ScrollView(ctx).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    init { refresh() }

    fun refresh() {
        list.removeAllViews()
        header("General")
        val autocorrect = Switch(ctx).apply { isChecked = activity.autocorrects }
        row(R.drawable.ic_autocorrect, "Autocorrect", "For what you type to Claude", autocorrect) {
            activity.autocorrects = !autocorrect.isChecked
            autocorrect.isChecked = activity.autocorrects
        }
        header("Modules")
        val on = Modules.enabled(activity)
        for (module in Modules.all) {
            // On once its checklist is done; until then a tap brings the checklist back.
            val ready = module in on && module.isReady(activity, sandbox)
            row(module.icon, module.title, module.blurb.replaceFirstChar(Char::uppercase), Switch(ctx).apply { isChecked = ready }) {
                if (ready) activity.turnOff(module) else activity.turnOn(module)
            }
            // Its own entries, under it: alternatives, one of them chosen, and actions (Get…), which have no button.
            if (module in on) for (choice in module.choices(activity)) {
                val radio = if (choice.restart) RadioButton(ctx).apply { isChecked = choice.chosen } else null
                row(choice.icon, choice.title, null, radio, indent = true) {
                    if (choice.chosen) return@row
                    choice.choose()
                    refresh()
                    if (choice.restart) activity.offerRestart(module, choice.title)
                }
            }
        }
        header("Sandbox")
        row(R.drawable.ic_reinstall, "Reinstall sandbox", "A clean start that keeps your login and /workspace") { activity.confirmReinstall() }
        header("About")
        row(R.drawable.ic_about, "Cinder Lite", "Version " + activity.packageManager.getPackageInfo(activity.packageName, 0).versionName)
    }

    private fun bar() = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.rgb(0x1D, 0x1A, 0x15))
        addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Back"
            isFocusable = true
            setBackgroundResource(attr(android.R.attr.selectableItemBackgroundBorderless))
            setOnClickListener { activity.closeSettings() }
        }, LinearLayout.LayoutParams(sp(48f), sp(48f)).apply { marginStart = sp(4f); marginEnd = sp(20f) })
        addView(text("Settings", 20f, Color.WHITE).apply { isAccessibilityHeading = true })
    }

    private fun header(title: String) = list.addView(text(title, 14f, Checklist.ORANGE).apply {
        typeface = Typeface.DEFAULT_BOLD
        isAccessibilityHeading = true
        setPadding(sp(72f), sp(20f), sp(16f), sp(4f))
    })

    /** Glyph, title, [summary] and [end] (a switch or radio button, which only shows: the whole row is what's tapped). */
    private fun row(icon: Int, title: String, summary: String?, end: CompoundButton? = null, indent: Boolean = false, onClick: (() -> Unit)? = null) {
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = sp(56f)
            setPadding(sp(if (indent) 56f else 16f), sp(10f), sp(16f), sp(10f))
            if (onClick != null) {
                setBackgroundResource(attr(android.R.attr.selectableItemBackground))
                setOnClickListener { onClick() }
            }
        }
        row.addView(ImageView(ctx).apply {
            setImageResource(icon)
            setColorFilter(Color.LTGRAY)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = sp(32f) })
        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16f, Color.WHITE))
            if (summary != null) addView(text(summary, 14f, Color.LTGRAY))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) row.addView(end.apply { isClickable = false; isFocusable = false },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = sp(16f) })
        list.addView(row)
    }

    private fun text(s: String, size: Float, color: Int) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
    }

    private fun attr(id: Int) = TypedValue().also { ctx.theme.resolveAttribute(id, it, true) }.resourceId

    private fun sp(v: Float) = activity.sp(v)
}
