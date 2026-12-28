package app.airplanemodecode.module.phone

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import app.airplanemodecode.MainActivity
import org.json.JSONArray
import java.io.FileOutputStream

/**
 * The sandbox's `phone` command, which [ShizukuBridge] hands over from rish's socket: `phone start|stop|shot|setup|ui|
 * apps|info`, or an action, which then prints the screen it leads to: `click|type|scroll|hold|doubletap|find|read`
 * through [PhoneAccessibility], `tap|swipe|key|text` as input events, `open|close|link` through the shell. The checks
 * that keep it to the phone screen and safe in a shell command are plain functions at the end, tested on the build
 * machine (PhoneCommandsTest), then those [ShizukuBridge]'s own shell commands use ([withService], [ran]). The file
 * also has [until], the phone package's polling helper.
 */
internal object PhoneCommands {
    private const val NO_FOCUS = "(no text field had focus, so the text may have gone nowhere: click the field first)\n"
    private const val NO_ACCESSIBILITY = "Claude can't read the phone screen: phone screen access is off. phone setup " +
        "turns it on, or opens its page in Android's settings for the user. Until then use phone shot and phone tap."

    /** How long an action waits for the user to hand the phone screen back. */
    private const val HAND_BACK_MS = 90_000L
    /** How long the old phone screen gets to close when the other shape opens. */
    private const val CLOSE_WAIT_MS = 5_000L
    /** How long Android gets to open the phone screen. */
    private const val OPEN_WAIT_MS = 10_000L
    /** An action's screen has settled after this long without a change, or this long at most ([PhoneAccessibility.after]). */
    private const val QUIET_MS = 300L
    private const val LONGEST_MS = 2_000L
    /** The same for an app or a link opening, which takes longer. */
    private const val OPENING_QUIET_MS = 600L
    private const val OPENING_LONGEST_MS = 5_000L
    /** A swipe's length unless Claude gives one, and the longest it may give. */
    private const val SWIPE_MS = 300L
    private const val MAX_SWIPE_MS = 5_000L
    /** A long press with no long-click action: a touch held this long. */
    private const val HOLD_MS = 800L
    /** Between a double tap's two taps. */
    private const val DOUBLE_TAP_GAP_MS = 80L

    /** Does [op] (the command's words), printing what it has to say to [out], the client's stdout. Arguments are checked before anything waits. */
    fun run(ctx: Context, op: JSONArray, out: FileOutputStream) {
        fun arg(i: Int) = op.optString(i).ifEmpty { error("missing an argument; see: phone help") }
        fun number(i: Int) = arg(i).toFloatOrNull() ?: error("'${arg(i)}' isn't a number; see: phone help")
        fun live() = PhoneScreenActivity.current?.takeIf { it.displayId >= 0 }
        fun screen() = (live() ?: error("the phone screen isn't open. Run: phone start"))
            .also { check(!it.stopped) { "the phone is asleep; the phone screen resumes when its screen is back on" } }
        fun a11y() = PhoneAccessibility.instance ?: run { remind(ctx); error(NO_ACCESSIBILITY) }
        fun print(text: String) { out.write(text.toByteArray()); out.flush() }
        /** A point given in display pixels, refused off the phone screen, where a touch would go nowhere. */
        fun point(i: Int): Pair<Float, Float> {
            val x = number(i); val y = number(i + 1)
            val spec = screen().spec
            check(x >= 0 && y >= 0 && x < spec.width && y < spec.height) { "$x,$y is off the phone screen (${spec.width}x${spec.height})" }
            return x to y
        }
        /** Does [action] on the phone screen, then prints the screen it leads to, if Claude can read it. */
        fun act(quiet: Long = QUIET_MS, longest: Long = LONGEST_MS, action: (PhoneScreenActivity) -> Unit) {
            val screen = screen()
            val a11y = PhoneAccessibility.instance
            try {
                if (screen.held) {
                    // The user has taken the phone screen over: wait for it back, then let Claude decide again.
                    awaitHandBack(screen)
                    error("the user used the phone screen and has given it back; nothing was done. It may have changed")
                }
                if (a11y == null) action(screen) else print(a11y.after(screen.displayId, quiet, longest) { action(screen) })
            } catch (e: Exception) {
                // Refused, failed or held: show the screen as it is now, to pick again from.
                if (a11y != null) live()?.let { runCatching { print(a11y.ui(it.displayId)) } }
                throw e
            }
        }
        when (op.optString(0)) {
            "start" -> {
                val landscape = when (op.optString(1)) {
                    "", "portrait" -> false
                    "landscape" -> true
                    else -> error("phone start [portrait|landscape]")
                }
                // A different shape is a new display: the old one closes, with its apps.
                PhoneScreenActivity.current?.takeIf { it.spec.landscape != landscape }?.let { old ->
                    awaitHandBack(old)
                    val id = old.displayId
                    old.runOnUiThread(old::close)
                    // Its apps are gone before the new display opens, so none moves across.
                    if (id >= 0) runCatching { ShizukuBridge.connect(ctx).releaseDisplay(id) }
                    until(CLOSE_WAIT_MS) { PhoneScreenActivity.current == null }
                    print("closed the ${if (landscape) "portrait" else "landscape"} phone screen and its apps\n")
                }
                val screen = live() ?: run {
                    ShizukuBridge.connect(ctx)
                    PhoneScreenActivity.failure = null
                    ctx.startActivity(Intent(ctx, PhoneScreenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(PhoneScreenActivity.EXTRA_FROM_TERMINAL, MainActivity.visible)
                        .putExtra(PhoneScreenActivity.EXTRA_LANDSCAPE, landscape))
                    until(OPEN_WAIT_MS) { PhoneScreenActivity.failure?.let { error(it) }; live() != null }
                    live() ?: error("Android didn't open the phone screen. Come back to the app and try again.")
                }
                print("phone screen open: display ${screen.displayId}, ${screen.spec.width}x${screen.spec.height}\n")
                if (PhoneAccessibility.instance == null) { remind(ctx); print("Note: $NO_ACCESSIBILITY\n") }
            }
            "stop" -> {
                val screen = PhoneScreenActivity.current
                if (screen == null) print("the phone screen wasn't open\n")
                else {
                    awaitHandBack(screen)
                    screen.runOnUiThread(screen::close)
                    print("closed the phone screen and its apps\n")
                }
            }
            "shot" -> out.write(screen().shot())
            "setup" -> print(setup(ctx))
            "ui" -> { val id = screen().displayId; print(a11y().ui(id)) }
            "apps" -> print(apps(ctx, op.optString(1)).joinToString("") { (label, pkg) -> "$label ($pkg)\n" }.ifEmpty { "(none found)\n" })
            "info" -> {
                val screen = live()
                print("${Build.MANUFACTURER} ${Build.MODEL}: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                    (screen?.spec?.let { "phone screen: ${it.width}x${it.height} pixels, ${it.dpi} dpi${if (it.landscape) ", landscape" else ""}\n" }
                        ?: "phone screen: not open (phone start opens it)\n") +
                    (screen?.let { if (it.stopped) "asleep: phone control stops working until the phone's screen is back on\n"
                        else "awake: phone control works\n" } ?: "") +
                    "phone screen access: ${if (PhoneAccessibility.instance != null) "on" else "off (phone setup)"}\n")
            }
            "click" -> { val n = number(1).toInt(); val named = op.optString(2); act { s -> a11y().click(n, named) { x, y -> s.tap(x, y) } } }
            "type" -> {
                val n = number(1).toInt(); val named = op.optString(2)
                val text = if (op.length() > 3) op.optString(3) else error("missing the text to put in it ('' empties it); see: phone help")
                act { a11y().type(n, named, text) }
            }
            "scroll" -> { val n = number(1).toInt(); val direction = arg(2); act { a11y().scroll(n, direction) } }
            "hold" -> {
                val n = number(1).toInt(); val named = op.optString(2)
                act { s -> a11y().hold(n, named) { x, y -> s.swipe(x, y, x, y, HOLD_MS) } }
            }
            "doubletap" -> {
                val n = number(1).toInt(); val named = op.optString(2)
                act { s -> val (x, y) = a11y().center(n, named); s.tap(x, y); Thread.sleep(DOUBLE_TAP_GAP_MS); s.tap(x, y) }
            }
            "read" -> {
                val words = (1 until op.length()).map(op::optString)
                val fresh = "fresh" in words
                val pages = words.firstOrNull { it != "fresh" }?.let { (it.toIntOrNull() ?: error("'$it' isn't a number; see: phone help")).coerceIn(1, 9) } ?: 4
                act { print(a11y().read(it.displayId, pages, fresh)) }
            }
            "find" -> {
                val text = arg(1)
                act { a11y().find(it.displayId, text) }
                a11y().match(text)?.let { print("found: element $it\n") }
            }
            "tap" -> { val (x, y) = point(1); act { it.tap(x, y) } }
            "swipe" -> {
                val (x1, y1) = point(1); val (x2, y2) = point(3)
                val ms = if (op.length() > 5) number(5).toLong().coerceIn(0, MAX_SWIPE_MS) else SWIPE_MS
                act { it.swipe(x1, y1, x2, y2, ms) }
            }
            "key" -> { val code = keyCode(arg(1)); act { it.key(code) } }
            "text" -> {
                val text = arg(1)
                var unfocused = false
                act { s ->
                    val a11y = PhoneAccessibility.instance
                    unfocused = a11y != null && a11y.focusedField(s.displayId) == null
                    // Characters no key types (emoji, other scripts) go straight into the focused field.
                    if (!s.text(text)) (a11y ?: error("phone text types keyboard characters only, without phone screen access " +
                        "(phone setup); use phone type N 'name' 'text'")).insert(s.displayId, text)
                }
                if (unfocused) print(NO_FOCUS)
            }
            "open" -> {
                val pkg = packageFor(ctx, arg(1))
                check(pkg != ctx.packageName) { "that's Airplane Mode Code itself, which stays on the user's screen" }
                act(OPENING_QUIET_MS, OPENING_LONGEST_MS) { launch(ctx, it.displayId, pkg) }
            }
            "close" -> { val pkg = packageFor(ctx, arg(1)); act { close(ctx, it.displayId, pkg) } }
            "link" -> {
                val url = link(arg(1))
                act(OPENING_QUIET_MS, OPENING_LONGEST_MS) { s -> amStart(ctx, "am start --display ${s.displayId} -a android.intent.action.VIEW -d '$url'") }
            }
            else -> error("unknown phone command '${op.optString(0)}'; see: phone help")
        }
    }

    /** Waits while the user holds [screen] full size; fails if they keep it longer than [HAND_BACK_MS]. */
    private fun awaitHandBack(screen: PhoneScreenActivity) =
        check(until(HAND_BACK_MS) { !screen.held }) { "the user is using the phone screen (it's full size); try again later" }

    /** Phone screen access, turned on by the app itself through the shell when it can ([ShizukuBridge.enablePhoneScreen]); otherwise its page in Android's settings, for the user. */
    private fun setup(ctx: Context): String {
        if (PhoneAccessibility.instance != null) return "phone screen access is already on\n"
        val failed = runCatching { ShizukuBridge.enablePhoneScreen(ctx) }.exceptionOrNull()
            ?: return "turned on phone screen access: phone ui and the element actions work now\n"
        PhoneAccessibility.openSettings(ctx)
        return "couldn't turn on phone screen access (${ShizukuBridge.why(failed)}), so its page in Android's Accessibility " +
            "settings is open on the phone: ask the user to turn on \"Airplane Mode Code phone screen\" there. If Android " +
            "says it's a restricted setting: App info → ⋮ → Allow restricted settings, then turn it on.\n"
    }

    /** Tells the user, on the phone, where to turn on what Claude needs to read the phone screen. */
    private fun remind(ctx: Context) = ShizukuBridge.say(ctx, "Claude needs phone screen access. Turn it on in ⋮ → Settings → Phone Use.")

    /** Launches [pkg]'s app on the phone screen. Only the shell may start activities there. */
    private fun launch(ctx: Context, displayId: Int, pkg: String) {
        // The component goes into a shell command, and an app's manifest names its own activities.
        val component = component(ctx.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString())
            ?: error("no app to open for '$pkg' (phone apps lists them)")
        amStart(ctx, "am start --display $displayId -n '$component'")
    }

    /** Runs an `am start` [command]; fails, saying what it printed, if Android refused. */
    private fun amStart(ctx: Context, command: String) {
        val output = ShizukuBridge.sh(ctx, command)
        check(output.lines().none { it.startsWith("Error") }) { output.trim() }
    }

    /**
     * The apps with a launcher icon, as (name, package), sorted by name; those whose either contains [name]. Any
     * package is visible to this app: it holds QUERY_ALL_PACKAGES (the manifest).
     */
    private fun apps(ctx: Context, name: String = ""): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString().filterNot(Char::isISOControl) to it.activityInfo.packageName }
            .filter { (label, pkg) -> label.contains(name, true) || pkg.contains(name, true) }
            .distinct()
            .sortedBy { it.first.lowercase() }
    }

    /** An app's package, from the package itself or the app's name ([pick]). */
    private fun packageFor(ctx: Context, target: String) =
        if (ctx.packageManager.getLaunchIntentForPackage(target) != null) target else pick(apps(ctx), target)

    /** Closes [pkg] on the phone screen: removes its tasks there, as swiping it away in Recents does. */
    private fun close(ctx: Context, displayId: Int, pkg: String) {
        val ids = tasks(ShizukuBridge.sh(ctx, "am stack list"), displayId, pkg)
        check(ids.isNotEmpty()) { "$pkg isn't open on the phone screen" }
        ids.forEach { ShizukuBridge.sh(ctx, "am stack remove $it") }
    }

    // ---- plain logic, apart from Android (PhoneCommandsTest) ----

    /**
     * Why element [n] isn't the one Claude meant, or null if it is. A named element: [wanted] is part of its [name] as
     * phone ui listed it (the whole name when that's shorter than 3 characters). An element with no name: [wanted] is
     * '' and it's still where it was [listed] ([now], left top right bottom), so a changed screen is refused all the same.
     */
    fun mismatch(n: Int, name: String, wanted: String, listed: List<Int>?, now: List<Int>): String? = when {
        name.isEmpty() && wanted.isNotEmpty() -> "element $n has no name: name it '' (it's then acted on only where it was listed)"
        name.isEmpty() -> "element $n has moved: the screen has changed (it's listed above)".takeIf { listed != now }
        wanted.isEmpty() -> "element $n is \"$name\": name it as phone ui lists it"
        !name.contains(wanted, ignoreCase = true) || (wanted.length < 3 && !wanted.equals(name, ignoreCase = true)) ->
            "element $n is \"$name\", not \"$wanted\": the screen has changed (it's listed above)"
        else -> null
    }

    private val COMPONENT = Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")
    private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")
    private val BLOCKED_SCHEMES = setOf("tel", "sms", "smsto", "mms", "mmsto", "voicemail")
    private val ROOT_TASK = Regex("^[A-Za-z]* id=([0-9]+) .* displayId=([0-9]+) ")
    private val TASK = Regex("taskId=[0-9]+: ([A-Za-z0-9_.]+)/")

    /** [url], if `phone link` may open it: it has a scheme, isn't a call or a text, and is safe in single quotes in a shell command. */
    fun link(url: String): String {
        val scheme = SCHEME.find(url)?.groupValues?.get(1)?.lowercase() ?: error("'$url' isn't a URL (it needs a scheme, like https:)")
        check(scheme !in BLOCKED_SCHEMES) { "phone link doesn't open $scheme: links (calls, texts); ask the user to do that, or go through the app" }
        check(url.none { it == '\'' || it == '\\' || it.isWhitespace() || it.isISOControl() }) { "encode spaces and quotes in the URL (%20, %27)" }
        return url
    }

    /** An activity, as pkg/.Class, if it's safe in a shell command: nothing but the characters Java names use; else null. */
    fun component(name: String?) = name?.takeIf(COMPONENT::matches)

    /**
     * The root tasks on display [displayId] that hold [pkg]'s tasks, by id, from `am stack list` ([stacks]): a line for
     * each root task (its id and display), then a line for each task in it.
     */
    fun tasks(stacks: String, displayId: Int, pkg: String): List<String> {
        var root: String? = null   // the root task being listed, if it's on that display
        return stacks.lines().mapNotNull { line ->
            val task = ROOT_TASK.find(line)
            if (task != null) { root = task.groupValues[1].takeIf { task.groupValues[2] == "$displayId" }; null }
            else root?.takeIf { TASK.find(line)?.groupValues?.get(1) == pkg }
        }.distinct()
    }

    /** The package of the app named [target] among [apps] (name, package): exactly, else a part only one app's name has. */
    fun pick(apps: List<Pair<String, String>>, target: String): String {
        val wanted = target.trim()
        val near = apps.filter { it.first.contains(wanted, true) }
        return (apps.firstOrNull { it.first.equals(wanted, true) } ?: near.singleOrNull())?.second
            ?: error(if (near.isEmpty()) "no app is named '$target' (phone apps lists them)"
                else "several apps' names have '$target' in them: ${near.take(5).joinToString { "${it.first} (${it.second})" }}; name one exactly")
    }

    /**
     * A key by name: `back`, `enter`, `KEYCODE_TAB` (the prefix and case are optional), or a number, as [lookup]
     * (Android's) reads it. Only keys an app handles: Android acts on power, volume, media and the like phone-wide,
     * whichever display they're sent to.
     */
    fun keyCode(name: String, lookup: (String) -> Int = KeyEvent::keyCodeFromString): Int {
        // A digit is that key, not the key code it would parse as.
        val code = name.singleOrNull()?.digitToIntOrNull()?.let { KeyEvent.KEYCODE_0 + it } ?: lookup(name.uppercase())
        require(code != KeyEvent.KEYCODE_UNKNOWN) {
            "phone key takes back, enter, tab, del, space, a letter or digit, or another key by its KEYCODE_ name; see: phone help"
        }
        require(code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 || code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ||
            code in APP_KEYS) { "phone key only sends keys an app handles, not '$name'" }
        return code
    }

    private val APP_KEYS = setOf(
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_TAB,
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
        KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH,
        KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS,
        KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_AT,
    )

    // ---- for ShizukuBridge's own shell commands, plain logic too (PhoneCommandsTest) ----

    /**
     * The secure setting enabled_accessibility_services ([existing]: colon-separated components, or "null" or empty when
     * there are none) with [component] added, every service the user has on staying on. Null if it's there already.
     */
    fun withService(existing: String?, component: String): String? {
        val on = existing.orEmpty().trim().takeIf { it != "null" }.orEmpty().split(':').filter { it.isNotBlank() }
        if (on.any { full(it).equals(full(component), ignoreCase = true) }) return null
        val list = (on + component).joinToString(":")
        // It goes into a shell command in single quotes: component names and colons only, nothing a shell reads otherwise.
        check(list.all { it.isLetterOrDigit() || it in "._/:\$" }) { "the accessibility list has something unexpected in it" }
        return list
    }

    /** A component name in full: Android also writes pkg/.Class for pkg/pkg.Class. */
    private fun full(component: String): String {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "")
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else component
    }

    /** A shell command's end: fine if it exited 0, otherwise a failure saying what it printed. */
    fun ran(code: Int, output: String) = check(code == 0) { "the command failed (exit $code): ${output.trim().take(200)}" }
}

/** Polls [done] until it's true or [ms] pass; returns whether it came true. */
internal fun until(ms: Long, done: () -> Boolean): Boolean {
    val end = SystemClock.uptimeMillis() + ms
    while (!done()) {
        if (SystemClock.uptimeMillis() > end) return false
        Thread.sleep(100)
    }
    return true
}
