package app.airplanemodecode.module.phone

import android.content.Context
import app.airplanemodecode.Diagram
import app.airplanemodecode.MainActivity
import app.airplanemodecode.R
import app.airplanemodecode.Sandbox
import app.airplanemodecode.Step
import app.airplanemodecode.module.Module

/**
 * Phone Use: adb-shell access for the sandbox (`rish`, `adb shell`) through the Shizuku app, and the
 * phone screen Claude operates apps on (`phone`). Nothing to download: its helpers run on the base
 * Python, and Shizuku is the user's own app. Its switch in Settings is the only one: on, the sandbox has
 * Shizuku's adb-shell power and the phone screen; off, neither.
 */
object PhoneUse : Module {
    override val id = "phone"
    override val title = "Phone Use"
    override val blurb = "use apps on the phone, and adb-shell commands through Shizuku"
    override val about = "Let Claude use apps for you"
    override val icon = R.drawable.ic_phone_use
    // Claude to Shizuku once it's running, and on to the phone once its screen is on.
    override val diagram = Diagram(listOf(R.drawable.ic_terminal, R.drawable.ic_key, R.drawable.ic_phone), listOf(1, 3))
    override val components = listOf(PhoneScreenActivity::class.java, PhoneAccessibility::class.java)

    override val summary = "Claude can now use apps on a screen of its own, in a small window, while you use yours."

    /** Shizuku, its permission, then the accessibility service: the things only the user can do. */
    override fun steps(ctx: Context, sandbox: Sandbox) = listOf(
        Step.ask("Install Shizuku", "Get Shizuku", "A free app Phone Use works through",
            done = { ShizukuBridge.isInstalled(ctx) }) { ShizukuBridge.open(it) },
        // Starting it again also replaces a Shizuku left running from before a reinstall.
        Step.ask("Start Shizuku", "Open Shizuku", "Its app walks you through it. Then come back.",
            help = "Says it's running already? Start it again anyway.",
            done = { ShizukuBridge.isInstalled(ctx) && ShizukuBridge.isRunning() }) { ShizukuBridge.open(it) },
        Step.ask("Allow Airplane Mode Code in Shizuku", "Allow",
            help = "Shizuku closed without asking? Tap Allow again.\nTold it not to ask? Allow Airplane Mode Code in Shizuku.",
            done = { ShizukuBridge.hasPermission() }) {
            if (ShizukuBridge.unanswered()) {
                ShizukuBridge.open(it)
                error("Shizuku didn't ask. Start it again in Shizuku, then come back.")
            }
            if (ShizukuBridge.askable()) ShizukuBridge.requestPermission { MainActivity.recheck() } else ShizukuBridge.open(it)
        },
        Step.ask("Turn on phone screen access", "Open Settings", "Turn on \"Airplane Mode Code phone screen\"",
            help = "\"Restricted setting\"? Settings → Apps → Airplane Mode Code → ⋮ → Allow restricted settings.",
            done = { PhoneAccessibility.instance != null }) { PhoneAccessibility.openSettings(it) },
    )

    override fun start(ctx: Context) = ShizukuBridge.start(ctx)

    override fun stop(ctx: Context) { PhoneScreenActivity.current?.close() }

    override fun turnedOff(ctx: Context) = ShizukuBridge.stop(ctx)
}
