package app.airplanemodecode

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Window
import android.view.WindowInsets
import android.widget.FrameLayout

/**
 * A screen's root, kept clear of the status and navigation bars, a camera cutout and the keyboard. Android draws an app
 * behind all of them (edge to edge: always from targetSdk 36) and no longer shrinks its window for the keyboard
 * (adjustResize), so this pads itself by what they cover, on every Android version alike ([edgeToEdge]). The bars show
 * [top] under the status bar and [bottom] under the navigation bar; the sides, a cutout's, the view's own background.
 * [ownKeyboard] says whether a keyboard that's up is typing here: Android reports another window's too.
 */
@SuppressLint("ViewConstructor")   // made in code only, with its colours
internal class Fitted(
    ctx: Context, private val top: Int, private val bottom: Int,
    private val ownKeyboard: () -> Boolean = { true },
    /** How far above the foot [bottom] also runs under the sides: a key row's height, beside a landscape cutout. */
    private val bottomBand: () -> Int = { 0 },
) : FrameLayout(ctx) {
    private val paint = Paint()
    /** Told whenever the keyboard comes or goes: true while one is up, typing here. */
    var onKeyboard: ((Boolean) -> Unit)? = null

    init { setWillNotDraw(false) }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        // From the screen's foot, the navigation bar in it; not another window's keyboard, up behind this one ([ownKeyboard]).
        val keyboard = if (ownKeyboard()) insets.getInsets(WindowInsets.Type.ime()).bottom else 0
        // Up, docked or not: a floating keyboard covers nothing, so it pads nothing, but it's still up.
        onKeyboard?.invoke(ownKeyboard() && insets.isVisible(WindowInsets.Type.ime()))
        setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard))
        return WindowInsets.CONSUMED
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        paint.color = top
        canvas.drawRect(0f, 0f, w, paddingTop.toFloat(), paint)
        paint.color = bottom
        canvas.drawRect(0f, (height - paddingBottom).toFloat(), w, height.toFloat(), paint)
        val band = (height - paddingBottom - bottomBand()).toFloat()
        canvas.drawRect(0f, band, paddingLeft.toFloat(), height.toFloat(), paint)
        canvas.drawRect(w - paddingRight, band, w, height.toFloat(), paint)
    }

    companion object {
        /** Edge to edge on older Androids too, so a [Fitted] root sees the same thing everywhere; the bars clear, over its colours. */
        fun edgeToEdge(window: Window) {
            window.setDecorFitsSystemWindows(false)
            window.isNavigationBarContrastEnforced = false
        }
    }
}
