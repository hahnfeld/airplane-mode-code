package app.airplanemodecode.module.phone

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * The `phone` command's checks: what keeps it to the phone screen, to keys and links an app handles, and safe in the
 * shell commands it runs with adb-shell rights.
 */
class PhoneCommandsTest {

    // ---- phone link ----

    @Test fun `a web link or an app's own scheme opens`() {
        assertEquals("https://example.com/a?b=c%20d", PhoneCommands.link("https://example.com/a?b=c%20d"))
        assertEquals("spotify:track:123", PhoneCommands.link("spotify:track:123"))
    }

    @Test fun `calls and texts don't, whatever the case`() {
        for (url in listOf("tel:123", "TEL:123", "sms:123", "smsto:123", "mms:123", "mmsto:123", "voicemail:1")) {
            val e = assertThrows(IllegalStateException::class.java, { PhoneCommands.link(url) }, url)
            assertTrue("ask the user" in e.message!!, e.message)
        }
    }

    @Test fun `without a scheme it isn't a URL`() {
        for (url in listOf("example.com", "/sdcard/a.html", "1http://x")) {
            assertThrows(IllegalStateException::class.java, { PhoneCommands.link(url) }, url)
        }
    }

    @Test fun `nothing that could leave the shell's single quotes gets through`() {
        for (url in listOf("https://x/'; reboot; '", "https://x/a b", "https://x/a\\'", "https://x/\nreboot", "https://x/\ta")) {
            val e = assertThrows(IllegalStateException::class.java, { PhoneCommands.link(url) }, url)
            assertTrue("encode" in e.message!!, e.message)
        }
    }

    // ---- phone open ----

    @Test fun `an activity's name goes into the shell only if it's a plain one`() {
        assertEquals("com.android.settings/.Settings", PhoneCommands.component("com.android.settings/.Settings"))
        assertEquals("com.x/com.x.Outer\$Inner", PhoneCommands.component("com.x/com.x.Outer\$Inner"))
        assertNull(PhoneCommands.component(null))
        for (bad in listOf("com.x/.A'; reboot", "com.x/.A B", "com.x/.A;id", "com.x", "com.x/.A`id`", "com.x/\$(id)/x")) {
            assertNull(PhoneCommands.component(bad), bad)
        }
    }

    private val apps = listOf(
        "Calculator" to "com.android.calculator2", "Calendar" to "com.google.android.calendar",
        "Camera" to "com.android.camera2", "Chrome" to "com.android.chrome", "Chrome Beta" to "com.chrome.beta",
    )

    @Test fun `an app by its name, exactly or by a part only it has`() {
        assertEquals("com.android.chrome", PhoneCommands.pick(apps, "chrome"), "exactly, though another's name has it too")
        assertEquals("com.android.camera2", PhoneCommands.pick(apps, " Camera "))
        assertEquals("com.android.calculator2", PhoneCommands.pick(apps, "calcu"))
        assertEquals("com.chrome.beta", PhoneCommands.pick(apps, "beta"))
    }

    @Test fun `a part several apps have, or none, is refused, saying which`() {
        val several = assertThrows(IllegalStateException::class.java) { PhoneCommands.pick(apps, "Ca") }
        assertTrue("Calculator" in several.message!! && "Camera" in several.message!!, several.message)
        val none = assertThrows(IllegalStateException::class.java) { PhoneCommands.pick(apps, "Maps") }
        assertTrue("phone apps" in none.message!!, none.message)
    }

    // ---- phone close ----

    private val stacks = """
        RootTask id=1 bounds=[0,0][1080,2400] displayId=0 userId=0
         configuration={1.0 ?mcc0mnc}
          taskId=1: com.google.android.apps.nexuslauncher/.NexusLauncherActivity bounds=[0,0][1080,2400] userId=0 visible=true
        RootTask id=30 bounds=[0,0][1080,2400] displayId=0 userId=0
          taskId=30: com.android.settings/.Settings bounds=[0,0][1080,2400] userId=0 visible=false
        RootTask id=41 bounds=[0,0][626,1400] displayId=7 userId=0
          taskId=41: com.android.settings/.SubSettings bounds=[0,0][626,1400] userId=0 visible=true
          taskId=42: com.android.settings/.Settings bounds=[0,0][626,1400] userId=0 visible=false
        RootTask id=45 bounds=[0,0][626,1400] displayId=7 userId=0
          taskId=45: com.android.chrome/com.google.android.apps.chrome.Main bounds=[0,0][626,1400] userId=0 visible=false
    """.trimIndent()

    @Test fun `an app's tasks on the phone screen, by their root task, once each`() {
        assertEquals(listOf("41"), PhoneCommands.tasks(stacks, 7, "com.android.settings"))
        assertEquals(listOf("45"), PhoneCommands.tasks(stacks, 7, "com.android.chrome"))
    }

    @Test fun `never one on the user's own screen, nor another app's`() {
        assertEquals(emptyList<String>(), PhoneCommands.tasks(stacks, 7, "com.google.android.apps.nexuslauncher"))
        assertEquals(emptyList<String>(), PhoneCommands.tasks(stacks, 7, "com.android"), "a package is matched whole")
        assertEquals(emptyList<String>(), PhoneCommands.tasks(stacks, 17, "com.android.settings"), "display 17 isn't display 7")
        assertEquals(emptyList<String>(), PhoneCommands.tasks("", 7, "com.android.settings"))
    }

    // ---- phone key ----

    /** Android's KeyEvent.keyCodeFromString for a few keys (stubbed on the build machine). */
    private fun lookup(name: String) = mapOf(
        "BACK" to 4, "KEYCODE_BACK" to 4, "ENTER" to 66, "TAB" to 61, "A" to 29, "Z" to 54, "DPAD_UP" to 19,
        "POWER" to 26, "VOLUME_UP" to 24, "HOME" to 3, "MEDIA_PLAY" to 126, "66" to 66, "26" to 26,
    )[name] ?: 0

    @Test fun `keys an app handles, by name in any case, with or without the prefix, or by number`() {
        assertEquals(4, PhoneCommands.keyCode("back", ::lookup))
        assertEquals(4, PhoneCommands.keyCode("KEYCODE_BACK", ::lookup))
        assertEquals(66, PhoneCommands.keyCode("66", ::lookup))
        assertEquals(29, PhoneCommands.keyCode("a", ::lookup))
        assertEquals(19, PhoneCommands.keyCode("dpad_up", ::lookup))
    }

    @Test fun `a digit is that digit's key, not the key code it would parse as`() {
        assertEquals(7, PhoneCommands.keyCode("0", ::lookup))
        assertEquals(16, PhoneCommands.keyCode("9", ::lookup))
    }

    @Test fun `keys Android acts on phone-wide are refused, and unknown ones`() {
        for (name in listOf("power", "volume_up", "home", "media_play", "26")) {
            val e = assertThrows(IllegalArgumentException::class.java, { PhoneCommands.keyCode(name, ::lookup) }, name)
            assertTrue("keys an app handles" in e.message!!, e.message)
        }
        assertThrows(IllegalArgumentException::class.java) { PhoneCommands.keyCode("nosuchkey", ::lookup) }
    }

    // ---- phone screen access, and the shell ----

    private val service = "app.airplanemodecode/app.airplanemodecode.module.phone.PhoneAccessibility"

    @Test fun `the app's accessibility service joins those already on, and none goes`() {
        assertEquals(service, PhoneCommands.withService("null", service), "settings get prints null when there are none")
        assertEquals(service, PhoneCommands.withService("", service))
        assertEquals(service, PhoneCommands.withService(null, service))
        assertEquals("com.x/.Reader:$service", PhoneCommands.withService("com.x/.Reader", service))
        assertEquals("com.x/.Reader:com.y/.Y:$service", PhoneCommands.withService("com.x/.Reader:com.y/.Y\n", service))
    }

    @Test fun `already on, nothing to change`() {
        assertNull(PhoneCommands.withService("com.x/.Reader:$service", service))
        assertNull(PhoneCommands.withService(service.uppercase(), service), "Android compares them ignoring case")
        assertNull(PhoneCommands.withService("app.airplanemodecode/.module.phone.PhoneAccessibility", service), "written short, it's the same one")
    }

    @Test fun `the list goes into a shell command, so nothing but component names gets through`() {
        assertEquals("com.x/com.x.Outer\$Inner:$service", PhoneCommands.withService("com.x/com.x.Outer\$Inner", service), "an inner class is fine")
        for (bad in listOf("com.x/.A'; reboot; '", "com.x/.A B", "com.x/.A;rm", "com.x/.A`id`")) {
            assertThrows(IllegalStateException::class.java, { PhoneCommands.withService(bad, service) }, bad)
        }
    }

    @Test fun `a shell command that fails is a failure, saying what it printed`() {
        PhoneCommands.ran(0, "")
        val e = assertThrows(IllegalStateException::class.java) { PhoneCommands.ran(255, "Security exception: Permission denial\n") }
        assertTrue("exit 255" in e.message!! && "Permission denial" in e.message!!, e.message)
    }

    // ---- which element an action is on ----

    private val at = listOf(100, 1300, 230, 1414)

    @Test fun `a named element is taken by part of its name, a changed one refused`() {
        assertNull(PhoneCommands.mismatch(3, "Discard changes", "discard", null, at))
        assertNull(PhoneCommands.mismatch(3, "OK", "ok", null, at), "a short name, whole")
        assertNotNull(PhoneCommands.mismatch(3, "OK", "o", null, at), "too little of it")
        assertTrue(PhoneCommands.mismatch(3, "Save", "Discard", null, at)!!.contains("the screen has changed"))
        assertTrue(PhoneCommands.mismatch(3, "Save", "", null, at)!!.contains("name it"), "a name there is to give")
    }

    @Test fun `an element with no name is taken by '', while it's where it was listed`() {
        assertNull(PhoneCommands.mismatch(7, "", "", at, at))
        assertTrue(PhoneCommands.mismatch(7, "", "", at, listOf(100, 900, 230, 1014))!!.contains("moved"), "the screen has changed")
        assertTrue(PhoneCommands.mismatch(7, "", "", null, at)!!.contains("moved"), "not listed: nothing to hold it to")
        assertTrue(PhoneCommands.mismatch(7, "", "Discard", at, at)!!.contains("name it ''"), "a name it doesn't have")
    }
}
