package app.airplanemodecode

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.airplanemodecode.module.Module
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * One row of a [Checklist]. [done] says whether it's done, from the state it leaves on disk or in the
 * system, so it's asked again whenever the list is looked at: a list that was interrupted, failed or
 * is opened again starts at its first row that isn't. A row is either work the app does by itself,
 * off the main thread ([work]; a [download] waits for the list's one Download tap first), or something
 * only the user can do ([button], which [act]s: opens Settings, a prompt, a page). [optional] rows can
 * be skipped. Words are few: a short [title], at most one short line on it ([detail]), and what to do
 * if it's stuck ([help]), shown only once it has failed, or its button was tapped and it still isn't
 * done. The iOS app's Step is the same. A user's row can also have a [blocker]: something to do first, read
 * afresh each time the list is drawn, which then speaks in place of [detail]. A work row's [progress] turns the
 * lines its work prints into the words its row shows (all of them stay under Details).
 */
class Step private constructor(
    val title: String,
    val detail: String?,
    val help: String?,
    val done: () -> Boolean,
    val work: ((log: (String) -> Unit) -> Unit)?,
    val download: Boolean,
    val button: String?,
    val act: ((Activity) -> Unit)?,
    val optional: Boolean,
    val blocker: () -> Blocker?,
    val progress: ((String) -> String?)?,
) {
    companion object {
        /** [progress]: what the row shows for a line of output, or null to keep what it shows; none, the line itself. */
        fun work(title: String, detail: String? = null, help: String? = null, download: Boolean = false, progress: ((String) -> String?)? = null,
                 done: () -> Boolean, work: (log: (String) -> Unit) -> Unit) =
            Step(title, detail, help, done, work, download, null, null, false, { null }, progress)

        fun ask(title: String, button: String, detail: String? = null, help: String? = null, optional: Boolean = false,
                blocker: () -> Blocker? = { null }, done: () -> Boolean, act: (Activity) -> Unit) =
            Step(title, detail, help, done, null, false, button, act, optional, blocker, null)
    }
}

/** What has to happen before a row's own step can work ([Step.blocker]): a [line] that says so, and a [button] that helps, if any. */
class Blocker(val line: String, val button: String? = null, val act: ((Activity) -> Unit)? = null)

/**
 * What a module connects, drawn over its checklist: [nodes] (glyphs) in a row, each joined to the next
 * by a line, dim and broken until step `links[i]` is done, then whole and lit, with the node after it.
 */
class Diagram(val nodes: List<Int>, val links: List<Int>) {
    fun view(activity: Activity, done: List<Boolean>) = LinearLayout(activity).apply {
        // In dp, not sp, like a picture: a large font doesn't push it off the screen.
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        gravity = Gravity.CENTER
        setPadding(0, dp(8), 0, dp(20))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS   // the rows say it in words
        nodes.forEachIndexed { i, glyph ->
            val lit = i == 0 || done[links[i - 1]]
            val ink = activity.getColor(if (lit) R.color.accent else R.color.dim)
            if (i > 0) addView(View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.LINE
                    // The glyphs' own stroke: 2 of their 24 units, drawn at 32dp.
                    setStroke((GLYPH * density * 2 / 24).toInt(), ink, if (lit) 0f else dp(4).toFloat(), dp(4).toFloat())
                }
            }, LinearLayout.LayoutParams(dp(32), dp(GLYPH)).apply { marginStart = dp(6); marginEnd = dp(6) })
            addView(ImageView(activity).apply { setImageResource(glyph); setColorFilter(ink) }, LinearLayout.LayoutParams(dp(GLYPH), dp(GLYPH)))
        }
    }

    private companion object {
        const val GLYPH = 32
    }
}

/**
 * Every setup-type screen, as a list of [Step]s ticked off in order: setup (first run, or after Clean
 * reinstall), a module being turned on ([module]) or off, a start that failed. Nothing here remembers
 * where it got to: each look ([advance], on return to the app, after a prompt, when work ends) asks
 * every row whether it's done, and the first that isn't either runs (work) or waits with its button
 * (the user's). Lives as long as the process; [MainActivity] shows the current one.
 * The iOS app's Checklist works the same way.
 */
class Checklist(
    val title: String,
    val steps: List<Step>,
    val module: Module? = null,
    val summary: String? = null,
    /** Drawn over the rows: the module's, or the list's own. */
    private val diagram: Diagram? = module?.diagram,
    /** Its buttons at the foot, while nothing runs: label and action. (A module's own are [MainActivity]'s.) */
    val footer: List<Pair<String, () -> Unit>> = emptyList(),
    /** A row that failed before the list was shown (a start), and why: it opens crossed, with Retry. */
    private var failed: Pair<Step, String>? = null,
    private val log: (String) -> Unit,
    /** Whether something else (Claude starting, another list's step) is changing the sandbox: no work may start meanwhile. */
    private val paused: () -> Boolean,
    private val finished: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val skipped = mutableSetOf<Step>()
    /** Rows whose button the user has tapped: one still not done then shows its [Step.help]. */
    private val tapped = mutableSetOf<Step>()
    /** The user tapped Download: this list's downloads may run. */
    private var agreed = false
    @Volatile var running: Step? = null
        private set
    /** The last line the running step printed, shown under it. Only its own: never the step before's. */
    @Volatile private var lastLine: String? = null
    private var redrawing = false
    var complete = false
        private set
    /** Redraws whatever shows this list; set by [MainActivity]. */
    var changed: () -> Unit = {}

    private fun next(done: List<Boolean>) = steps.indices.firstOrNull { !done[it] && steps[it] !in skipped }?.let { steps[it] }

    /** Runs the first row that isn't done, if it's the app's to do; otherwise waits. On main. */
    fun advance() {
        if (running != null || paused()) return changed()
        val next = next(steps.map { it.done() })
        if (next == null) {
            // Shown all ticked, then on to what comes after.
            if (!complete) { complete = true; changed(); return finished() }
            return changed()
        }
        complete = false
        if (failed?.first !== next) failed = null
        val work = next.work
        if (work != null && failed == null && (!next.download || agreed)) {
            running = next
            runningSteps.incrementAndGet()
            lastLine = null
            val output = { line: String ->
                log(line)
                val shown = if (line.isBlank()) null else next.progress?.invoke(line.trim()) ?: line.trim().takeIf { next.progress == null }
                if (shown != null && shown != lastLine) { lastLine = shown; redraw() }
            }
            thread {
                val error = runCatching { work(output); check(next.done()) { "It didn't finish. Open Details to see why." } }.exceptionOrNull()
                if (error != null) {
                    Log.e("app", "${next.title} failed", error)
                    log("${next.title}: failed: ${error.message ?: error}")   // whole, under Details; the row shows the start of it
                }
                main.post {
                    running = null
                    runningSteps.decrementAndGet()
                    failed = error?.let { next to (it.message ?: it.toString()) }
                    advance()
                }
            }
        }
        changed()
    }

    /** Redraws for a new line of output, a few times a second at most. */
    private fun redraw() = main.post {
        if (redrawing) return@post
        redrawing = true
        main.postDelayed({ redrawing = false; changed() }, 300)
    }

    /**
     * Draws the list into [into]: the module's diagram, then a row per step, a mark and its title, and
     * under the current one only, its line and its one button. Once it's done, the module's [summary].
     */
    fun render(activity: Activity, into: LinearLayout, sp: (Float) -> Int) {
        into.removeAllViews()
        val accent = activity.getColor(R.color.accent)
        val soft = activity.getColor(R.color.soft)
        val muted = activity.getColor(R.color.muted)
        val red = activity.getColor(R.color.failed)
        val done = steps.map { it.done() }
        diagram?.let { into.addView(it.view(activity, done)) }
        val next = next(done)
        fun text(s: String, size: Float, color: Int, top: Float = 2f) = TextView(activity).apply {
            text = s
            textSize = size
            setTextColor(color)
            setPadding(0, sp(top), 0, 0)
        }
        steps.forEachIndexed { i, step ->
            val current = step === next
            val error = failed?.takeIf { it.first === step && current }?.second
            // Running, or about to run by itself (between one step and the next): a spinner.
            val working = step === running || (current && error == null && step.work != null && (!step.download || agreed))
            val row = LinearLayout(activity).apply { setPadding(0, sp(10f), 0, sp(10f)) }
            row.addView(if (working) ProgressBar(activity, null, android.R.attr.progressBarStyleSmall).apply {
                indeterminateTintList = ColorStateList.valueOf(accent)
                contentDescription = "Working"
            } else Mark(activity, when {
                done[i] -> Mark.DONE
                step in skipped -> Mark.SKIPPED
                error != null -> Mark.FAILED
                current -> Mark.NOW
                else -> Mark.LATER
            }), LinearLayout.LayoutParams(sp(20f), sp(20f)).apply { topMargin = sp(1f); marginEnd = sp(16f) })
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(text(step.title, 16f, if (current) Color.WHITE else muted, 0f))
            // Something to do first, said in place of its line: read now, as everything here is.
            val block = if (current && error == null && running == null && step.act != null) step.blocker() else null
            if (current) {
                val line = if (error != null) null else if (working) lastLine ?: step.detail else block?.line ?: step.detail
                if (line != null) column.addView(text(line, 14f, if (block != null) accent else soft).apply {
                    // A running step's output is one line, whatever it prints; a notice's address is a link.
                    if (working) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
                    else if (LINK in line) { text = linked(line); setLinkTextColor(soft); movementMethod = LinkMovementMethod.getInstance() }
                })
                if (error != null) column.addView(text(error, 14f, red).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
                if (step.help != null && (error != null || step in tapped)) column.addView(text(step.help, 14f, muted, 4f).apply {
                    // Help can link too (a page to get something from by hand), as a row's line does: it's what shows when a row fails.
                    if (LINK in step.help) { text = linked(step.help); setLinkTextColor(soft); movementMethod = LinkMovementMethod.getInstance() }
                })
            }
            if (current && running == null) {
                val buttons = LinearLayout(activity).apply { setPadding(0, sp(12f), 0, sp(4f)) }
                // A second line, for the row's own button when something to do first leads: side by side, two long labels
                // don't fit a phone's width.
                val then = LinearLayout(activity)
                fun button(label: String, main: Boolean, into: LinearLayout = buttons, onClick: () -> Unit) = into.addView(Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
                    text = label
                    isAllCaps = false
                    maxLines = 1
                    textSize = 15f
                    minHeight = 0
                    minimumHeight = 0
                    setPadding(sp(20f), 0, sp(20f), 0)
                    if (main) {
                        setTextColor(activity.getColor(R.color.ground))
                        background = RippleDrawable(ColorStateList.valueOf(Color.WHITE),
                            GradientDrawable().apply { setColor(accent); cornerRadius = sp(20f).toFloat() }, null)
                    } else setTextColor(muted)
                    setOnClickListener { onClick(); advance() }
                }, LinearLayout.LayoutParams(-2, sp(40f)).apply { marginEnd = sp(8f) })
                when {
                    error != null -> button("Retry", true) { failed = null }
                    step.download && !agreed -> button("Download", true) { agreed = true }
                    // The thing to do first leads; the row's own button stays, in case it's done some other way.
                    block?.act != null -> {
                        button(block.button!!, true) { runCatching { block.act.invoke(activity) } }
                        button(step.button!!, false, then) {
                            tapped += step
                            runCatching { step.act!!.invoke(activity) }.onFailure { failed = step to (it.message ?: it.toString()) }
                        }
                    }
                    step.act != null -> button(step.button!!, true) {
                        tapped += step
                        runCatching { step.act.invoke(activity) }.onFailure { failed = step to (it.message ?: it.toString()) }
                    }
                }
                if (step.optional) button("Skip", false) { skipped += step }
                if (buttons.childCount > 0) column.addView(buttons)
                if (then.childCount > 0) column.addView(then)
            }
            row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
            into.addView(row)
        }
        // What's on now, then a hint a line.
        if (complete && summary != null) summary.lines().forEachIndexed { i, line ->
            into.addView(if (i == 0) text(line, 16f, Color.WHITE, 20f) else text(line, 14f, soft, 8f))
        }
    }

    /** A step's state as a shape, so it doesn't rest on colour: a tick, a cross, a dash, a dot (the user's turn), a ring (to come). */
    private class Mark(activity: Activity, private val kind: Int) : View(activity) {
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = if (kind == NOW) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = 2 * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = activity.getColor(when (kind) { DONE -> R.color.muted; FAILED -> R.color.failed; NOW -> R.color.accent; else -> R.color.dim })
        }
        private val tick = Path()

        init { contentDescription = listOf("Done", "Failed", "Skipped", "Your turn", "Not started")[kind] }

        override fun onDraw(canvas: Canvas) {
            val s = 12 * density
            val x = (width - s) / 2
            val y = (height - s) / 2
            when (kind) {
                DONE -> canvas.drawPath(tick.apply { rewind(); moveTo(x, y + s * .55f); lineTo(x + s * .38f, y + s * .9f); lineTo(x + s, y + s * .12f) }, paint)
                FAILED -> { canvas.drawLine(x, y, x + s, y + s, paint); canvas.drawLine(x + s, y, x, y + s, paint) }
                SKIPPED -> canvas.drawLine(x, y + s / 2, x + s, y + s / 2, paint)
                NOW -> canvas.drawCircle(width / 2f, height / 2f, s / 2, paint)
                else -> canvas.drawCircle(width / 2f, height / 2f, s / 2 - density, paint)
            }
        }

        companion object {
            const val DONE = 0
            const val FAILED = 1
            const val SKIPPED = 2
            const val NOW = 3
            const val LATER = 4
        }
    }

    companion object {
        /** Steps running, of every list, shown or not ([anyRunning]). */
        private val runningSteps = AtomicInteger()

        /** A step of some checklist is running, even one no longer shown (left for the terminal): it's changing the sandbox. */
        val anyRunning get() = runningSteps.get() > 0

        /** A link in a step's line, written [words](https://…): the words show, and open the address. */
        private val LINK = Regex("\\[(.+?)]\\((https://\\S+?)\\)")

        private fun linked(s: String) = SpannableStringBuilder().also { out ->
            var at = 0
            for (m in LINK.findAll(s)) {
                out.append(s, at, m.range.first)
                val start = out.length
                out.append(m.groupValues[1]).setSpan(URLSpan(m.groupValues[2]), start, out.length, 0)
                at = m.range.last + 1
            }
            out.append(s, at, s.length)
        }
    }
}
