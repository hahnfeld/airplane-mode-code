package app.airplanemodecode

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class AccessTest {
    private val main = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main") }.first { it.isDirectory }

    @Test fun `all on, the brief says nothing of it`() = assertEquals("", Access.brief(files = true, localNetwork = true))

    @Test fun `each that's off, the brief says so, and where the user turns it on`() {
        val files = Access.brief(files = false, localNetwork = true)
        assertTrue("/sdcard" in files && "⋮ → Settings → ${Access.FILES_TITLE}" in files, files)
        assertFalse("local network" in files.lowercase(), files)
        val lan = Access.brief(files = true, localNetwork = false)
        assertTrue("time out" in lan && "⋮ → Settings → ${Access.LOCAL_NETWORK_TITLE}" in lan && "internet works" in lan, lan)
        assertFalse("/sdcard" in lan, lan)
        assertEquals(2, Access.brief(files = false, localNetwork = false).lines().count { it.isNotEmpty() })
    }

    @Test fun `the base brief doesn't promise the phone's files`() {
        val brief = File(main, "assets/brief.md").readText()
        assertTrue("/sdcard" in brief, "where files for the user go")
        assertFalse("once the user allows it" in brief, "whether it's there is Access.brief's to say")
    }
}
