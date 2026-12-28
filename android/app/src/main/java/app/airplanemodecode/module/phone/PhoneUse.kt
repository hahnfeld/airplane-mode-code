package app.airplanemodecode.module.phone

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.widget.Toast
import app.airplanemodecode.Blocker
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
    // Claude to Shizuku once it's running (rows[2], Start), and on to the phone once its screen is on (rows[4], phone screen
    // access): rows that may follow, as the optional Start on boot, come after these.
    override val diagram = Diagram(listOf(R.drawable.ic_terminal, R.drawable.ic_key, R.drawable.ic_phone), listOf(2, 4))
    override val components = listOf(PhoneScreenActivity::class.java, PhoneAccessibility::class.java)

    override val summary = "Claude can now use apps on its own phone screen, in a small window. You can keep using your phone.\n" +
        "To use that screen yourself, tap the small window and make it full size. Claude waits until you hand it back.\n" +
        "To try it, tap Restart Claude, then ask Claude to open Settings on the phone screen."

    override val warning = "Claude can then use apps on its own phone screen, including apps you are signed in to. " +
        "It can also change settings, install and remove apps, and read notifications. Turn Phone Use off when you don't need it.\n\n" +
        "Setup takes about 5 minutes. You install the free app Shizuku-Next and start it with Wireless debugging, on Wi-Fi."

    override fun steps(ctx: Context, sandbox: Sandbox): List<Step> {
        val app = ctx.applicationContext
        return rows(ShizukuBridge.state(app), download = { ShizukuInstall.download(app, it) }, install = ShizukuInstall::install,
            phoneScreen = { PhoneAccessibility.instance != null }, turnOnPhoneScreen = { ShizukuBridge.enablePhoneScreen(app) },
            developerOptions = { Settings.Global.getInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 },
            wifi = { onWifi(app) })
    }

    /** Whether the phone is connected to a Wi-Fi network, which Wireless debugging needs (with internet or not). */
    @Suppress("DEPRECATION")   // allNetworks: the active network may be mobile data while Wi-Fi is connected without internet
    private fun onWifi(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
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
        developerOptions: () -> Boolean = { true }, wifi: () -> Boolean = { true },
    ): List<Step> {
        val name = shizuku.name
        // Shizuku-Next starts through Wireless debugging, which needs both: what's missing is said before it's opened.
        val first = {
            when {
                !shizuku.next -> null
                !developerOptions() -> Blocker(DEVELOPER_OPTIONS_OFF, "Open About phone") { open(it, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
                !wifi() -> Blocker(NO_WIFI, "Open Wi-Fi") { open(it, Intent(Settings.Panel.ACTION_WIFI)) }
                else -> null
            }
        }
        return listOfNotNull(
            Step.work("Download $name", "Phone Use needs this free app. About 8 MB, from GitHub.",
                help = "Didn't work? Tap Retry. Or get it from [its GitHub page](${ShizukuNext.RELEASES}) and install it yourself.",
                download = true, done = { shizuku.installed() || shizuku.downloaded() }, work = download),
            Step.ask("Install $name", "Install", "Android asks you to allow installs from this app. Allow it, go back, then tap Install.",
                help = "Closed Android's screen? Tap Install again.\nPlay Protect asks? Tap More details, then Install anyway.",
                done = shizuku.installed, act = install),
            // Starting it again also replaces a Shizuku left running from before a reinstall.
            Step.ask("Start $name", "Open $name",
                if (shizuku.next) "Tap Start via Wireless debugging and follow its steps. You type a pairing code into its notification. Then come back."
                else "Follow the steps in its app. Then come back.",
                help = "Wireless debugging needs Wi-Fi.\nNo Developer options? Go to Settings → About phone and tap Build number 7 times." +
                    (if (shizuku.next) "\nNo notification? Allow notifications for $name." else "") + "\nIt says it's running? Start it again anyway.",
                blocker = first, done = { shizuku.installed() && shizuku.running() }) { ShizukuBridge.open(it) },
            Step.ask("Allow this app in $name", "Allow",
                // Shizuku-Next's button, or RikkaApps' Shizuku's and Sui's: a one-time yes lasts only until this app restarts.
                if (shizuku.next) "Tap Always allow. Allow once ends when this app restarts."
                else "Choose to always allow it. A one-time yes ends when this app restarts.",
                help = "$name didn't ask? Tap Allow again.\nSaid no before? In $name's list of apps, turn on Airplane Mode Code.",
                done = shizuku.permitted) {
                if (ShizukuBridge.unanswered()) {
                    ShizukuBridge.open(it)
                    error("$name didn't ask. Start it again in $name, then come back.")
                }
                if (ShizukuBridge.askable()) ShizukuBridge.requestPermission { MainActivity.recheck() } else ShizukuBridge.open(it)
            },
            // With adb-shell rights by now, the app turns its accessibility service on itself; if that fails, Android's page.
            Step.ask("Turn on phone screen access", "Turn on", "Lets Claude read the buttons and text on its phone screen.",
                help = "Still off? In Settings → Accessibility, turn on \"Airplane Mode Code phone screen\".\n" +
                    "Android says \"Restricted setting\"? Go to Settings → Apps → Airplane Mode Code → ⋮ → Allow restricted settings. Then try again.",
                done = phoneScreen) { activity ->
                Toast.makeText(activity, "Turning on phone screen access…", Toast.LENGTH_SHORT).show()
                thread(name = "phone-screen-on") {
                    val on = runCatching { turnOnPhoneScreen() }.isSuccess
                    activity.runOnUiThread { if (!on) PhoneAccessibility.openSettings(activity) }
                    MainActivity.recheck()
                }
            },
            // Otherwise Shizuku stops with every restart of the phone, and Phone Use with it till it's started again.
            if (shizuku.next) Step.ask("Keep working after a phone restart", "Open $name", "In $name's Settings, turn on Start on boot. Then come back.",
                help = "After a restart, it starts when the phone is on Wi-Fi.\nNo Start on boot? Tap Skip. Then start $name again after each restart.",
                optional = true, done = shizuku.startsOnBoot) { ShizukuBridge.open(it) } else null,
        )
    }

    /** The Start row's line when Developer options are off, and when the phone isn't on Wi-Fi. */
    internal const val DEVELOPER_OPTIONS_OFF = "First turn on Developer options. In About phone, tap Build number 7 times. Then come back."
    internal const val NO_WIFI = "Connect to Wi-Fi first. Wireless debugging needs it."

    private fun open(activity: Activity, page: Intent) {
        runCatching { activity.startActivity(page) }.onFailure { runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    override fun start(ctx: Context) = ShizukuBridge.start(ctx)

    override fun stop(ctx: Context) { PhoneScreenActivity.current?.close() }

    override fun turnedOff(ctx: Context) {
        ShizukuBridge.stop(ctx)
        ShizukuInstall.tidy(ctx)   // a download that was never installed
    }
}
