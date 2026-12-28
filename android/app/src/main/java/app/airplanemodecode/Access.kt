package app.airplanemodecode

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/**
 * What Claude may reach outside the sandbox, which only the user can allow, each in Android's own way: the phone's files
 * (All files access, a page in Android's Settings), and devices on the local network (a permission Android asks about,
 * from Android 17). Both are in ⋮ → Settings, and setup asks for the files ([MainActivity]); read afresh each time, never stored.
 */
internal object Access {
    /** Android 17's permission for the local network: Wi-Fi addresses (192.168.x, 10.x); Android calls it Nearby devices. */
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** Android 17 (API 37), which first keeps apps off the local network until the user allows it. */
    private const val LOCAL_NETWORK_SDK = 37

    /** Whether there's a local network permission to ask for: on older Androids apps have the network as they always did. */
    val asksLocalNetwork get() = Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK

    /** The phone's files, at /sdcard in the sandbox. */
    fun files() = Environment.isExternalStorageManager()

    /** Devices on the local network; the internet doesn't need it. */
    fun localNetwork(ctx: Context) = !asksLocalNetwork || ctx.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Android's page with this app's All files access switch. */
    fun filesPage(ctx: Context) = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", ctx.packageName, null))

    /** This app's notifications page in Android's Settings. */
    fun notificationsPage(ctx: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)

    /** This app's page in Android's Settings, with its permissions: where one Android no longer asks about is turned on. */
    fun appPage(ctx: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))

    /** The brief's lines on what's off, so Claude knows why it can't, and that the user can change it. Nothing when all is on. */
    fun brief(files: Boolean, localNetwork: Boolean) = buildString {
        if (!files) append(FILES_OFF).append('\n')
        if (!localNetwork) append(LOCAL_NETWORK_OFF).append('\n')
    }

    /** Their rows in ⋮ → Settings, which the brief names, and what each row says. */
    const val FILES_TITLE = "Phone files"
    const val LOCAL_NETWORK_TITLE = "Local network"
    const val FILES_SUMMARY = "Let Claude use this phone's files"
    const val LOCAL_NETWORK_SUMMARY = "Let Claude reach devices on your Wi-Fi. Android calls this Nearby devices."
    /** Where the local network's switch is on the app's page, once Android no longer asks; and where it's turned off. */
    const val LOCAL_NETWORK_ON_HINT = "Permissions → Nearby devices → Allow"
    const val LOCAL_NETWORK_OFF_HINT = "Permissions → Nearby devices → Don't allow"

    private const val FILES_OFF = "- /sdcard is off for now: the user allows it in ⋮ → Settings → $FILES_TITLE."
    private const val LOCAL_NETWORK_OFF = "- The local network (Wi-Fi addresses like 192.168.x and 10.x) is off for now: " +
        "connections there time out until the user allows it in ⋮ → Settings → $LOCAL_NETWORK_TITLE. The internet works."
}
