package app.airplanemodecode.module.phone

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Rational
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.airplanemodecode.Fitted
import app.airplanemodecode.MainActivity
import app.airplanemodecode.R
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The phone screen: a virtual display that Claude drives (`phone` in the sandbox), shown in a
 * picture-in-picture window. [ShellService] creates the display with adb-shell privileges and it
 * renders straight into this window's SurfaceView; the display lives exactly as long as the window.
 * Expanded to full size, it's the user's: their touches go to the display, and Claude waits.
 */
class PhoneScreenActivity : Activity(), SurfaceHolder.Callback {

    /** The display's size: the phone's own, scaled down so its long edge is [LONG_EDGE]. */
    class Spec(val width: Int, val height: Int, val dpi: Int) {
        val landscape get() = width > height
    }

    val spec by lazy { spec(this, intent.getBooleanExtra(EXTRA_LANDSCAPE, false)) }
    private lateinit var frame: Letterbox
    private lateinit var input: KeyboardInput
    private lateinit var keyboardButton: ImageView
    /** Typing goes to the phone screen in order, off the main thread: Shizuku's binder, and accessibility's. */
    private val typing = Executors.newSingleThreadExecutor()
    @Volatile private var shell: IShellService? = null
    private lateinit var view: SurfaceView
    /** Shown above the display while the user has it full size: how to hand it back. */
    private lateinit var bar: View
    @Volatile var displayId = -1
        private set
    /** The user has the window full size, to use the phone screen themselves. */
    @Volatile var held = false
        private set
    /** Stopped while open: the phone is asleep, and the display's apps are paused with it. */
    @Volatile var stopped = false
        private set
    private var entered = false
    private var returned = false
    private val died = IBinder.DeathRecipient { runOnUiThread { close() } }

    @SuppressLint("ClickableViewAccessibility")   // the touches are the phone screen's, not a click here
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shell = ShizukuBridge.connected() ?: run { failure = "lost the Shizuku service"; finish(); return }
        shell.asBinder().linkToDeath(died, 0)
        this.shell = shell
        view = SurfaceView(this)
        // A buffer the display's size, whatever size the window is, so screenshots are full size
        // and the display never has to change resolution as the window is resized.
        view.holder.setFixedSize(spec.width, spec.height)
        view.holder.addCallback(this)
        view.setOnTouchListener { v, event -> held && forward(v, event) }
        bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(getColor(R.color.phone_bar))
            val pad = (8 * resources.displayMetrics.density).toInt()
            setPadding(pad * 2, pad, pad, pad)
            addView(TextView(context).apply {
                text = "Claude is waiting for you"
                setTextColor(getColor(R.color.label))
                maxLines = 2
            }, LinearLayout.LayoutParams(0, -2, 1f))
            // The keyboard, for the phone screen's text fields: it opens by itself when the user taps into one (with phone
            // screen access on), and the glyph opens and closes it too. Lit while it's up.
            input = KeyboardInput(context, ::typed, ::pressed)
            addView(input, LinearLayout.LayoutParams(1, 1))
            keyboardButton = ImageView(context).apply {
                setImageResource(R.drawable.ic_keyboard)
                setColorFilter(getColor(R.color.label))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Show keyboard"
                isFocusable = false   // the keyboard's focus stays with the input, under it
                setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId)
                setOnClickListener { toggleKeyboard() }
            }
            val size = (48 * resources.displayMetrics.density).toInt()
            addView(keyboardButton, LinearLayout.LayoutParams(size, size).apply { marginEnd = pad })
            addView(Button(context).apply {
                text = "Hand back to Claude"
                isAllCaps = false
                setOnClickListener { runCatching { enterPictureInPictureMode(params()) } }
            })
            visibility = View.GONE
        }
        // The display sits in a frame that takes what's left under the bar, letterboxed at its own shape (Letterbox).
        frame = Letterbox(this, spec).apply {
            setBackgroundColor(Color.BLACK)
            addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        // Clear of the bars and the keyboard while it's full size (in PiP there are none): the bar's colour under the status
        // bar, the letterbox's under the navigation bar.
        Fitted.edgeToEdge(window)
        setContentView(Fitted(this, getColor(R.color.phone_bar), Color.BLACK, ::keyboardOurs).apply {
            setBackgroundColor(Color.BLACK)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(bar, LinearLayout.LayoutParams(-1, -2))
                addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
            })
        })
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        // The keyboard coming and going, however it does (the glyph, a field, Back): the glyph follows. The terminal's, up
        // behind this window (it takes focus back for a moment as this one expands), is closed: it isn't the user's here.
        window.decorView.setOnApplyWindowInsetsListener { v, insets ->
            val up = insets.isVisible(WindowInsets.Type.ime())
            if (up && held && !keyboardOurs()) window.insetsController?.hide(WindowInsets.Type.ime())
            keyboardLit(up && keyboardOurs())
            v.onApplyWindowInsets(insets)
        }
        current = this
    }

    /**
     * The keyboard's service for the phone's own screen, where this window is. Android ties this activity's own to the
     * phone screen's display, which it shows (the keyboard there is hidden, ShellService), so the window's keyboard
     * requests went there: the keyboard never came up for [input], and the terminal's stayed up unseen behind it.
     */
    override fun getSystemService(name: String): Any? =
        if (name == INPUT_METHOD_SERVICE) applicationContext.getSystemService(name) else super.getSystemService(name)

    override fun onResume() {
        super.onResume()
        // Into the PiP window once; after that the user may expand it (taking it over) and leave to
        // shrink it again. Android refuses (or, without PiP support, throws) when PiP is unavailable.
        if (entered) return
        entered = true
        if (!isInPictureInPictureMode && !runCatching { enterPictureInPictureMode(params()) }.getOrDefault(false)) {
            failure = "Android won't show the phone screen in picture-in-picture: this phone doesn't support it, or " +
                "it's off for Airplane Mode Code (Settings → Apps → Special app access → Picture-in-picture)"
            close()
        }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        held = !inPip && !stopped
        if (::bar.isInitialized) bar.visibility = if (inPip) View.GONE else View.VISIBLE
        if (::input.isInitialized) {
            if (held) {
                input.requestFocus()   // a hardware keyboard types at once; the on-screen one waits for a field or the glyph
                PhoneAccessibility.instance?.watchFields(displayId) { runOnUiThread { showKeyboard() } }
            } else {
                hideKeyboard()   // small again: the keyboard is the user's screen's
                MainActivity.terminalActivity?.phoneScreenSmall()
                PhoneAccessibility.instance?.watchFields(displayId, null)
            }
        }
        // Held, the window keeps the phone screen's own shape, as large as it can be, however the phone is turned; back in
        // PiP, as the phone is.
        requestedOrientation = when {
            !held -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            spec.landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        if (!inPip && stopped) close()   // dismissed: see onStop
        // The PiP window can't take keyboard focus, but Android leaves focus on it; hand it back to
        // the terminal the first time, so the user (and the keyboard) carry on where they were. Not
        // when they were in another app: that would pull them out of it.
        if (inPip && !returned) {
            returned = true
            if (intent.getBooleanExtra(EXTRA_FROM_TERMINAL, false)) {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /** Back on Android 11 and 12; from 13 it comes to [back] by itself (registered in onCreate), and this isn't called. */
    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")   // only Android 11 and 12 call it, with no callbacks to register there
    override fun onBackPressed() = back()

    /** Full size, Back is the phone screen's own; the bar's button, or leaving (Home, switching apps), shrinks it. */
    private fun back() {
        runCatching { key(KeyEvent.KEYCODE_BACK) }
    }

    private fun keyboardShown() = window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true && keyboardOurs()

    /** A keyboard that's up types here: into [input], not the terminal behind this window. */
    private fun keyboardOurs() = ::input.isInitialized && getSystemService(InputMethodManager::class.java).isActive(input)

    /** The keyboard, shown for the phone screen, or hidden if it's up: the bar's glyph. Shown with no field to type into, it says so. */
    private fun toggleKeyboard() {
        if (keyboardShown()) return hideKeyboard()
        showKeyboard()
        later(::noField)   // off the main thread: finding the focused field can take a call for each element
    }

    /** The user's keyboard, for the phone screen, while they hold it: from the glyph, or a tap into a text field there. */
    private fun showKeyboard() {
        if (!held || isFinishing) return
        warned = false
        input.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(input, 0)
    }

    /** Once each time the keyboard opens, if nothing on the phone screen would take what's typed: where to tap first. */
    @Volatile private var warned = false
    private fun noField() {
        val a11y = PhoneAccessibility.instance ?: return   // without phone screen access there's no knowing: say nothing
        if (warned || a11y.focusedField(displayId) != null) return
        warned = true
        runOnUiThread { Toast.makeText(this, NO_FIELD, Toast.LENGTH_SHORT).show() }
    }

    /** The glyph lit (and named for TalkBack) while the keyboard is up. */
    private fun keyboardLit(up: Boolean) {
        keyboardButton.setColorFilter(if (up) Color.WHITE else getColor(R.color.label))
        keyboardButton.contentDescription = if (up) "Hide keyboard" else "Show keyboard"
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }

    /** Runs [work] on [typing], in order; not once the window has closed. */
    private fun later(work: () -> Unit) {
        if (!typing.isShutdown) runCatching { typing.execute(work) }
    }

    /**
     * What the user typed, into the phone screen's focused field: as keys, as a keyboard there would; what no key types
     * (emoji, other scripts) straight into the field, through phone screen access. Said, briefly, when it can't be.
     */
    private fun typed(text: String) = later {
        noField()
        val failed = runCatching {
            if (!text(text)) (PhoneAccessibility.instance ?: error(NO_SYMBOLS)).insert(displayId, text)
        }.exceptionOrNull() ?: return@later
        val why = when {
            failed.message == NO_SYMBOLS -> NO_SYMBOLS
            failed.message == PhoneAccessibility.NOT_IN_PASSWORD -> "Only keyboard characters can go into a password"
            else -> NO_FIELD
        }
        runOnUiThread { Toast.makeText(this, why, Toast.LENGTH_SHORT).show() }
    }

    /** A key the keyboard sent (Delete, Enter, an arrow), to the phone screen. */
    private fun pressed(event: KeyEvent) = later {
        runCatching { inject(KeyEvent(event).apply { source = InputDevice.SOURCE_KEYBOARD }) }
    }

    /** The user's touch on the full-size window, scaled to the display and sent to it. */
    private fun forward(v: View, event: MotionEvent): Boolean {
        val copy = MotionEvent.obtain(event)
        copy.transform(Matrix().apply { setScale(spec.width.toFloat() / v.width, spec.height.toFloat() / v.height) })
        runCatching { inject(copy) }
        copy.recycle()
        return true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val shell = shell ?: return
        runCatching {
            if (displayId < 0) displayId = shell.createDisplay(spec.width, spec.height, spec.dpi, holder.surface)
            else shell.setSurface(displayId, holder.surface)
        }.onFailure { failure = "couldn't create the phone screen: ${it.message}"; finish() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (displayId >= 0) runCatching { shell?.setSurface(displayId, null) }
    }

    override fun onUserLeaveHint() {
        // Leaving the expanded phone screen (Home, switching apps) shrinks it back into PiP. Android 12+
        // does that itself (auto-enter, below): asking here comes too late with gesture navigation, and
        // the window would be stopped, and so closed (onStop), instead.
        if (Build.VERSION.SDK_INT < 31 && !isInPictureInPictureMode) runCatching { enterPictureInPictureMode(params()) }
    }

    override fun onStart() {
        super.onStart()
        stopped = false
    }

    /**
     * The user dismissed the window (its ✕ or a swipe away): Android stops it and takes it out of
     * PiP, in either order, so close the phone screen too. It also stops when the screen turns off,
     * in PiP or full size, and expanding it leaves PiP while started; neither closes it.
     */
    override fun onStop() {
        super.onStop()
        stopped = true
        if (entered && !isInPictureInPictureMode && getSystemService(PowerManager::class.java).isInteractive) close()
    }

    /** Closes the window, the display and the apps on it; the terminal's keyboard back, if it was held. */
    fun close() {
        val wasHeld = held
        release()
        finish()
        if (wasHeld) MainActivity.terminalActivity?.phoneScreenSmall()
    }

    override fun onDestroy() {
        typing.shutdown()
        release()
        super.onDestroy()
    }

    /** Closes the display (and the apps on it), and stops watching its text fields. Safe to call twice. */
    private fun release() {
        if (current === this) current = null
        PhoneAccessibility.instance?.watchFields(displayId, null)
        held = false   // nothing left to wait for
        val shell = shell ?: return
        this.shell = null
        runCatching { shell.asBinder().unlinkToDeath(died, 0) }
        // Closing the display's apps takes a moment; not on the main thread.
        val id = displayId
        if (id >= 0) thread { runCatching { shell.releaseDisplay(id) } }
    }

    fun tap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        touch(now, now, MotionEvent.ACTION_DOWN, x, y)
        touch(now, now, MotionEvent.ACTION_UP, x, y)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val down = SystemClock.uptimeMillis()
        var x = x1
        var y = y1
        touch(down, down, MotionEvent.ACTION_DOWN, x, y)
        try {
            val steps = maxOf(1, (ms / 16).toInt())   // a move per frame
            for (i in 1..steps) {
                Thread.sleep(ms / steps)
                x = x1 + (x2 - x1) * i / steps
                y = y1 + (y2 - y1) * i / steps
                touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x, y)
            }
        } catch (e: Exception) {
            // Never leave a finger down on the display.
            runCatching { touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y) }
            throw e
        }
        touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x2, y2)
    }

    /** Presses a key, a KeyEvent code ([PhoneCommands.keyCode] finds one by name). */
    fun key(code: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            inject(KeyEvent(now, now, action, code, 0).apply { source = InputDevice.SOURCE_KEYBOARD })
        }
    }

    /** Types [text] into the focused field, key by key; false, typing nothing, if some character has no key. */
    fun text(text: String): Boolean {
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray()) ?: return false
        events.forEach { inject(it.apply { source = InputDevice.SOURCE_KEYBOARD }) }
        return true
    }

    private fun touch(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        try { inject(event) } finally { event.recycle() }
    }

    private fun inject(event: InputEvent) {
        val shell = shell ?: error("the phone screen is closing")
        check(shell.inject(displayId, event)) { "Android refused input to the phone screen" }
    }

    /** A PNG of the phone screen, at the display's own size. */
    fun shot(): ByteArray {
        val bitmap = Bitmap.createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)
        val done = CountDownLatch(1)
        var result = -1
        PixelCopy.request(view, bitmap, { result = it; done.countDown() }, Handler(Looper.getMainLooper()))
        done.await(5, TimeUnit.SECONDS)
        check(result == PixelCopy.SUCCESS) { "couldn't capture the phone screen (PixelCopy $result)" }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun params() = PictureInPictureParams.Builder().setAspectRatio(Rational(spec.width, spec.height)).apply {
        if (Build.VERSION.SDK_INT >= 31) setSeamlessResizeEnabled(false).setAutoEnterEnabled(true)
    }.build()

    /**
     * The frame the display is shown in: the display at its own shape, as large as fits, centred, black around it, never
     * squeezed. In the PiP window, which takes its shape, that's all of it. Held full size, the space is the screen less
     * Android's bars and the app's, shorter than the phone, so it's a little smaller, with black at its sides. Sized as
     * the frame is measured, so it's right from the first frame of a change, not a frame late. The display itself never
     * changes: Claude's screenshots, element bounds and taps stay the same numbers.
     */
    private class Letterbox(ctx: Context, private val spec: Spec) : FrameLayout(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val across = MeasureSpec.getSize(widthMeasureSpec)
            val down = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(across, down)
            if (across <= 0 || down <= 0) return
            val (w, h) = within(spec.width to spec.height, across, down)
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
    }

    companion object {
        private const val LONG_EDGE = 1400
        private const val MAX_ASPECT = 2.35   // PiP windows can't be narrower than 1 : 2.39

        @Volatile var current: PhoneScreenActivity? = null
            private set
        /** Why the last start failed, for the bridge to report. */
        @Volatile var failure: String? = null
        private const val NO_SYMBOLS = "To type emoji and symbols, turn on phone screen access in ⋮ → Settings → Phone Use"
        private const val NO_FIELD = "Tap a text field on the phone screen first"
        /** Set when `phone start` comes from the terminal on screen, to give it the focus back. */
        const val EXTRA_FROM_TERMINAL = "from-terminal"
        /** Set for a landscape phone screen (`phone start landscape`), for apps that only run that way. */
        const val EXTRA_LANDSCAPE = "landscape"

        /** A [size] scaled to fit [across] by [down], keeping its shape: as large as fits. */
        fun within(size: Pair<Int, Int>, across: Int, down: Int): Pair<Int, Int> {
            val (w, h) = size
            return if (across.toLong() * h > down.toLong() * w) (down.toLong() * w / h).toInt() to down
            else across to (across.toLong() * h / w).toInt()
        }

        /**
         * The phone's own aspect ratio and dp size (so apps lay out as they do on the phone), portrait
         * or [landscape], at a resolution small enough that Claude sees screenshots unscaled: then
         * screenshot pixels, element bounds and tap coordinates are all the same numbers. A virtual
         * display doesn't turn for apps that only run in landscape, so it's made that shape instead.
         */
        @Suppress("DEPRECATION")
        fun spec(ctx: Context, landscape: Boolean): Spec {
            val metrics = DisplayMetrics()
            ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
            val short = minOf(metrics.widthPixels, metrics.heightPixels).toDouble()
            val long = minOf(maxOf(metrics.widthPixels, metrics.heightPixels).toDouble(), short * MAX_ASPECT)
            val scale = LONG_EDGE / long
            val across = (short * scale).toInt() / 2 * 2
            val dpi = (metrics.densityDpi * scale).toInt()
            return if (landscape) Spec(LONG_EDGE, across, dpi) else Spec(across, LONG_EDGE, dpi)
        }
    }
}
