package app.airplanemodecode.module.phone

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * What the user's keyboard types into while they hold the phone screen full size: an editor of the app's own, out of
 * sight, since the phone screen's own fields never get the keyboard (it's hidden there, so Claude's taps don't raise it
 * on the user's screen). Nothing is kept here: each character goes to the phone screen as it's typed ([typed]), and
 * each key the keyboard sends, Delete and Enter among them, as that key ([pressed]). A hardware keyboard's keys go the
 * same way, all but Back, which is the phone screen's own already, and the phone's own keys (volume, power).
 *
 * Plain text, as Termux's terminal asks for: no suggestions and no composing, so nothing waits on a word to finish.
 */
@SuppressLint("ViewConstructor")   // made in code only, with what it reports to
internal class KeyboardInput(ctx: Context, private val typed: (String) -> Unit, private val pressed: (KeyEvent) -> Unit) : View(ctx) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(out: EditorInfo): InputConnection {
        out.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        out.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, true) {
            /** What the keyboard has put here so far, sent on, and gone. */
            private fun send() {
                val text = editable ?: return
                if (text.isEmpty()) return
                typed(text.toString())
                text.clear()
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                super.commitText(text, newCursorPosition)
                send()
                return true
            }

            override fun finishComposingText(): Boolean {
                super.finishComposingText()
                send()
                return true
            }

            // What there is to delete is on the phone screen: as keys, unless a keyboard that composes anyway has some here.
            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                if (editable?.isNotEmpty() == true) return super.deleteSurroundingText(before, after)
                repeat(before) { tap(KeyEvent.KEYCODE_DEL) }
                repeat(after) { tap(KeyEvent.KEYCODE_FORWARD_DEL) }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                pressed(event)
                return true
            }

            // Enter, on a keyboard that shows an action key in its place.
            override fun performEditorAction(action: Int): Boolean {
                tap(KeyEvent.KEYCODE_ENTER)
                return true
            }
        }
    }

    private fun tap(code: Int) {
        pressed(KeyEvent(KeyEvent.ACTION_DOWN, code))
        pressed(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent) = forward(event) || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent) = forward(event) || super.onKeyUp(keyCode, event)

    /** A hardware keyboard's key, to the phone screen: not Back (the activity's), nor the phone's own keys. */
    private fun forward(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.isSystem) return false
        pressed(event)
        return true
    }
}
