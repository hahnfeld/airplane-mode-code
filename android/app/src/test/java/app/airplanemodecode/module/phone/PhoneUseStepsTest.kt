package app.airplanemodecode.module.phone

import app.airplanemodecode.Step
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Phone Use's checklist on the phones it meets: no Shizuku yet (it gets Shizuku-Next), Shizuku-Next already there,
 * another Shizuku (RikkaApps', a fork), or Sui (root, no app). What each row says, when it's ticked, and what may be
 * skipped. The rows read the phone each time they look, so the tests change the phone and look again.
 */
class PhoneUseStepsTest {
    /** A phone, as the checklist reads it. [next] and [name] are read as the list is made; the rest at each look. */
    private class Phone(
        var installed: Boolean = false, var downloaded: Boolean = false, val next: Boolean = !installed, val name: String = ShizukuNext.NAME,
        var running: Boolean = false, var permitted: Boolean = false, var onBoot: Boolean = false, var phoneScreen: Boolean = false,
        val downloadFails: String? = null, var developerOptions: Boolean = true, var wifi: Boolean = true,
    ) {
        var downloads = 0
        val rows: List<Step> = PhoneUse.rows(
            ShizukuState({ installed }, { downloaded }, next, name, { running }, { permitted }, { onBoot }),
            download = { downloads++; downloadFails?.let { error(it) }; downloaded = true },
            install = { installed = true },
            phoneScreen = { phoneScreen },
            turnOnPhoneScreen = { phoneScreen = true },
            developerOptions = { developerOptions }, wifi = { wifi },
        )
    }

    private fun List<Step>.titles() = map { it.title }
    private fun List<Step>.row(title: String) = first { it.title == title }
    /** As Module.isReady: nothing left but rows that may be skipped. */
    private fun List<Step>.ready() = all { it.optional || it.done() }
    /** As the checklist: the first row that isn't done. */
    private fun List<Step>.current() = firstOrNull { !it.done() }

    @Test fun `with no Shizuku, it downloads Shizuku-Next, the user installs it, and Start on boot comes last`() {
        val rows = Phone().rows
        assertEquals(listOf("Download Shizuku-Next", "Install Shizuku-Next", "Start Shizuku-Next", "Allow this app in Shizuku-Next",
            "Turn on phone screen access", "Keep working after a phone restart"), rows.titles())
        assertTrue(rows[0].download, "waits for the list's one Download tap")
        assertNotNull(rows[0].work, "the app downloads it")
        assertNull(rows[1].work, "installing is the user's tap")
        assertEquals("Install", rows[1].button)
        assertTrue("allow installs from this app" in rows[1].detail!!, "says up front what Android will ask")
    }

    @Test fun `the way to get it yourself is a link the user can tap, where a failed download shows it`() {
        val rows = Phone().rows
        // A failed row shows its error and its help, not its line: the link is in the help, which the checklist links too.
        assertTrue("[its GitHub page](${ShizukuNext.RELEASES})" in rows[0].help!!, rows[0].help)
        assertFalse("](" in rows[0].detail!!, "before Download is tapped, nothing invites leaving the app")
    }

    @Test fun `the diagram's rows stay where it looks for them, on every phone`() {
        // PhoneUse.diagram lights Claude to Shizuku at row 2 and on to the phone at row 4.
        for (phone in listOf(Phone(), Phone(installed = true, next = false, name = "Shizuku"), Phone(installed = true, next = false, name = "Sui"))) {
            assertTrue(phone.rows[2].title.startsWith("Start "), phone.rows.titles().toString())
            assertEquals("Turn on phone screen access", phone.rows[4].title)
        }
    }

    @Test fun `download, then install, each ticked from the phone and not from having run`() {
        val phone = Phone()
        assertEquals("Download Shizuku-Next", phone.rows.current()!!.title)
        phone.rows[0].work!!.invoke { }
        assertEquals(1, phone.downloads)
        assertTrue(phone.rows[0].done())
        assertFalse(phone.rows[1].done(), "downloaded isn't installed")
        assertEquals("Install Shizuku-Next", phone.rows.current()!!.title)
    }

    @Test fun `a download that fails leaves its row to do again`() {
        val phone = Phone(downloadFails = "Couldn't reach GitHub. Check the internet, then tap Retry.")
        val e = assertThrows(IllegalStateException::class.java) { phone.rows[0].work!!.invoke { } }
        assertTrue("Retry" in e.message!!)
        assertFalse(phone.rows[0].done())
        assertEquals("Download Shizuku-Next", phone.rows.current()!!.title)
    }

    @Test fun `once installed, the download row stays ticked though its file is gone`() {
        val phone = Phone(downloaded = true)
        phone.installed = true; phone.downloaded = false   // ShizukuInstall tidies the file away once it's installed
        assertTrue(phone.rows[0].done())
        assertTrue(phone.rows[1].done())
    }

    @Test fun `each row is ticked by the phone's state, as it changes`() {
        val phone = Phone(installed = true, next = true)
        val rows = phone.rows
        assertEquals("Start Shizuku-Next", rows.current()!!.title)
        phone.running = true
        assertEquals("Allow this app in Shizuku-Next", rows.current()!!.title)
        phone.permitted = true
        assertEquals("Turn on phone screen access", rows.current()!!.title)
        phone.phoneScreen = true
        assertEquals("Keep working after a phone restart", rows.current()!!.title)
        phone.onBoot = true
        assertNull(rows.current())
    }

    @Test fun `a server left running without its app doesn't count as started`() {
        val phone = Phone(installed = false, running = true)
        assertFalse(phone.rows.row("Start Shizuku-Next").done())
    }

    @Test fun `phone screen access is a button the app does itself, with Android's page to fall back on`() {
        val row = Phone().rows.row("Turn on phone screen access")
        assertEquals("Turn on", row.button)
        assertTrue("Accessibility" in row.help!! && "Restricted setting" in row.help!!, row.help)
    }

    @Test fun `Start on boot may be skipped, and Phone Use is ready without it`() {
        val phone = Phone(installed = true, next = true, running = true, permitted = true, phoneScreen = true)
        val boot = phone.rows.row("Keep working after a phone restart")
        assertTrue(boot.optional)
        assertFalse(boot.done())
        assertTrue(phone.rows.ready())
        assertEquals(listOf("Keep working after a phone restart"), phone.rows.filter { it.optional }.titles(), "nothing else may be skipped")
    }

    @Test fun `another Shizuku is used as it is, under its own name, and not replaced`() {
        val rows = Phone(installed = true, next = false, name = "Shizuku").rows
        assertEquals(listOf("Download Shizuku", "Install Shizuku", "Start Shizuku", "Allow this app in Shizuku", "Turn on phone screen access"), rows.titles())
        assertTrue(rows[0].done() && rows[1].done(), "already has a Shizuku: nothing to get")
        assertNull(rows.firstOrNull { it.title == "Keep working after a phone restart" }, "Start on boot is Shizuku-Next's")
        assertFalse("Wireless debugging" in rows[2].detail!!, "its own app's steps, whatever they are")
        assertFalse("notification" in rows[2].help!!, "Shizuku-Next's pairing notification isn't every Shizuku's")
        assertEquals("Open Shizuku", rows[2].button)
    }

    @Test fun `the Allow row names the button each Shizuku has`() {
        assertTrue("Always allow" in Phone().rows.row("Allow this app in Shizuku-Next").detail!!, "Shizuku-Next's")
        val other = Phone(installed = true, next = false, name = "Shizuku").rows.row("Allow this app in Shizuku").detail!!
        assertTrue("always allow" in other && "Always allow" !in other, "another Shizuku's button may be named otherwise: $other")
    }

    @Test fun `Sui, with no app, is called Sui`() {
        val rows = Phone(installed = true, next = false, name = "Sui", running = true).rows
        assertEquals("Allow this app in Sui", rows.current()!!.title, "installed and running: straight to its permission")
    }

    @Test fun `the Start row says what usually stands in the way`() {
        val help = Phone().rows.row("Start Shizuku-Next").help!!
        for (blocker in listOf("Wi-Fi", "Build number", "notification", "running")) assertTrue(blocker in help, "$blocker: $help")
    }

    @Test fun `nothing done, nothing ready`() {
        assertFalse(Phone().rows.ready())
        assertFalse(Phone(installed = true, next = true, running = true, permitted = true).rows.ready(), "phone screen access is still needed")
    }

    @Test fun `before Shizuku-Next is opened, Start says what's missing, read afresh at each look`() {
        val phone = Phone(installed = true, next = true, developerOptions = false, wifi = false)
        val start = phone.rows.row("Start Shizuku-Next")
        assertEquals(PhoneUse.DEVELOPER_OPTIONS_OFF, start.blocker()!!.line, "Developer options first: Wireless debugging is in them")
        assertTrue("Build number" in start.blocker()!!.line)
        assertEquals("Open About phone", start.blocker()!!.button)
        phone.developerOptions = true
        assertEquals(PhoneUse.NO_WIFI, start.blocker()!!.line)
        assertEquals("Open Wi-Fi", start.blocker()!!.button)
        phone.wifi = true
        assertNull(start.blocker(), "nothing missing: the row's own words")
    }

    @Test fun `another Shizuku has its own ways to start, so no blocker`() {
        val rows = Phone(installed = true, next = false, name = "Sui", developerOptions = false, wifi = false).rows
        assertNull(rows.row("Start Sui").blocker(), "Sui runs on root, with neither")
        assertTrue(rows.filter { it.title != "Start Sui" }.all { it.blocker() == null }, "only Start has one")
    }
}
