package app.airplanemodecode.module.phone

import android.app.Activity
import android.content.Context
import android.widget.Toast
import app.airplanemodecode.Diagram
import app.airplanemodecode.MainActivity
import app.airplanemodecode.R
import app.airplanemodecode.Sandbox
import app.airplanemodecode.Step
import app.airplanemodecode.module.Module
import kotlin.concurrent.thread

/**
 * Phone Use: adb-shell access for the sandbox (`rish`, `adb shell`) through a Shizuku app, and the
 * phone screen Claude operates apps on (`phone`). Its helpers run on the base Python. The Shizuku app is
 * the user's own: Shizuku-Next, which its checklist gets for them, or a Shizuku they already have. Its
 * switch in Settings is the only one: on, the sandbox has Shizuku's adb-shell power and the phone
 * screen; off, neither.
 */
object PhoneUse : Module {
    override val id = "phone"
    override val title = "Phone Use"
    override val blurb = "use apps on the phone, and adb-shell commands through a Shizuku app"
    override val about = "Let Claude use apps for you"
    override val icon = R.drawable.ic_phone_use
    // Claude to Shizuku once it's running (row 2), and on to the phone once its screen is on (row 4): rows that
    // may follow, as the optional Start on boot, come after these.
    override val diagram = Diagram(listOf(R.drawable.ic_terminal, R.drawable.ic_key, R.drawable.ic_phone), listOf(2, 4))
    override val components = listOf(PhoneScreenActivity::class.java, PhoneAccessibility::class.java)

    override val summary = "Claude can now use apps on a screen of its own, in a small window, while you use yours."

    override fun steps(ctx: Context, sandbox: Sandbox): List<Step> {
        val app = ctx.applicationContext
        return rows(ShizukuBridge.state(app), download = { ShizukuInstall.download(app, it) }, install = ShizukuInstall::install,
            phoneScreen = { PhoneAccessibility.instance != null }, turnOnPhoneScreen = { ShizukuBridge.enablePhoneScreen(app) })
    }

    /**
     * A Shizuku app (Shizuku-Next, which the app downloads and the user installs, unless there's a Shizuku already),
     * started, its permission, then phone screen access: the things only the user can do, or say yes to. Each row says
     * the Shizuku app's own name. With Shizuku-Next, a last row for its Start on boot, which can be skipped. Apart from
     * [steps] so it's tested (PhoneUseStepsTest) with a [ShizukuState] of its own.
     */
    internal fun rows(
        shizuku: ShizukuState, download: (log: (String) -> Unit) -> Unit, install: (Activity) -> Unit,
        phoneScreen: () -> Boolean, turnOnPhoneScreen: () -> Unit,
    ): List<Step> {
        val name = shizuku.name
        return listOfNotNull(
            Step.work("Download $name", "A free app Phone Use works through: about 8 MB, from GitHub.",
                help = "Couldn't? Tap Retry, or get it from [its GitHub page](${ShizukuNext.RELEASES}) and install it yourself.",
                download = true, done = { shizuku.installed() || shizuku.downloaded() }, work = download),
            Step.ask("Install $name", "Install", "Android asks you to allow installs from this app, then to install it.",
                help = "Closed it? Tap Install again.\nPlay Protect asks? Tap More details, then Install anyway.",
                done = shizuku.installed, act = install),
            // Starting it again also replaces a Shizuku left running from before a reinstall.
            Step.ask("Start $name", "Open $name",
                if (shizuku.next) "Tap Start via Wireless debugging and do what it says: you type a code into its notification. Then come back."
                else "Its app walks you through it. Then come back.",
                help = "It needs Wi-Fi.\nNo Developer options? Settings → About phone → tap Build number 7 times." +
                    (if (shizuku.next) "\nNo notification? Allow $name's notifications." else "") + "\nSays it's running? Start it again anyway.",
                done = { shizuku.installed() && shizuku.running() }) { ShizukuBridge.open(it) },
            Step.ask("Allow this app in $name", "Allow",
                // Shizuku-Next's button, or RikkaApps' Shizuku's and Sui's: a one-time yes lasts only until this app restarts.
                if (shizuku.next) "Tap Always allow: Allow once lasts only until this app restarts."
                else "Choose to always allow it: a one-time yes lasts only until this app restarts.",
                help = "$name closed without asking? Tap Allow again.\nTold it not to ask? In $name's list of apps, turn on Airplane Mode Code.",
                done = shizuku.permitted) {
                if (ShizukuBridge.unanswered()) {
                    ShizukuBridge.open(it)
                    error("$name didn't ask. Start it again in $name, then come back.")
                }
                if (ShizukuBridge.askable()) ShizukuBridge.requestPermission { MainActivity.recheck() } else ShizukuBridge.open(it)
            },
            // With adb-shell rights by now, the app turns its accessibility service on itself; if that fails, Android's page.
            Step.ask("Turn on phone screen access", "Turn on", "Lets Claude read and use the phone screen.",
                help = "Still off? In Settings → Accessibility, turn on \"Airplane Mode Code phone screen\".\n" +
                    "\"Restricted setting\"? Settings → Apps → Airplane Mode Code → ⋮ → Allow restricted settings.",
                done = phoneScreen) { activity ->
                Toast.makeText(activity, "Turning on phone screen access…", Toast.LENGTH_SHORT).show()
                thread(name = "phone-screen-on") {
                    val on = runCatching { turnOnPhoneScreen() }.isSuccess
                    activity.runOnUiThread { if (!on) PhoneAccessibility.openSettings(activity) }
                    MainActivity.recheck()
                }
            },
            // Otherwise Shizuku stops with every restart of the phone, and Phone Use with it till it's started again.
            if (shizuku.next) Step.ask("Keep working after a restart", "Open $name", "In $name's Settings, turn on Start on boot. Then come back.",
                help = "It starts once the phone is on Wi-Fi.\nNot there? Skip. After a restart, start $name again.",
                optional = true, done = shizuku.startsOnBoot) { ShizukuBridge.open(it) } else null,
        )
    }

    override fun start(ctx: Context) = ShizukuBridge.start(ctx)

    override fun stop(ctx: Context) { PhoneScreenActivity.current?.close() }

    override fun turnedOff(ctx: Context) {
        ShizukuBridge.stop(ctx)
        ShizukuInstall.tidy(ctx)   // a download that was never installed
    }
}
