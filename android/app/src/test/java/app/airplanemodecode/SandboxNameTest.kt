package app.airplanemodecode

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The sandbox's hostname, the phone's own name (Remote Control and the prompt show it): as a hostname, in proot's
 * fake uname, and in /etc/hosts.
 */
class SandboxNameTest {
    @Test fun `the phone's name, as a hostname`() {
        assertEquals("Matts-Pixel-9", Sandbox.hostname("Matt's Pixel 9", "Pixel 9"))
        assertEquals("Matts-Pixel-9", Sandbox.hostname("Matt’s Pixel 9", "Pixel 9"))
        assertEquals("Galaxy-S25-Ultra", Sandbox.hostname("  Galaxy S25 (Ultra)!  ", "SM-S938B"))
    }

    @Test fun `without a usable name, the model, then localhost`() {
        assertEquals("Pixel-9", Sandbox.hostname(null, "Pixel 9"))
        assertEquals("Pixel-9", Sandbox.hostname("", "Pixel 9"))
        assertEquals("Pixel-9", Sandbox.hostname("Мой телефон", "Pixel 9"))   // nothing left of a name in another script
        assertEquals("localhost", Sandbox.hostname("手机", "  "))
    }

    @Test fun `no longer than a hostname may be, and never ending in a dash`() {
        val name = Sandbox.hostname("a".repeat(62) + " b c", "x")
        assertTrue(name.length <= 63, name)
        assertFalse(name.endsWith("-"), name)
        assertTrue(Regex("[A-Za-z0-9]+(-[A-Za-z0-9]+)*").matches(name), name)
    }

    @Test fun `proot's full uname form, with only the hostname changed`() {
        val k = Sandbox.kernelRelease("Linux", "Pixel-9", "6.1.75-android14", "#1 SMP PREEMPT Mon Jan 1", "aarch64")
        assertEquals("\\Linux\\Pixel-9\\6.1.75-android14\\#1 SMP PREEMPT Mon Jan 1\\aarch64\\localdomain\\-1\\", k)
        // A backslash in a field would end it early and shift every field after it: there are none.
        val odd = Sandbox.kernelRelease("Linux", "h", "6.1", "#1 a\\b", "aarch64")
        assertEquals(listOf("", "Linux", "h", "6.1", "#1 ab", "aarch64", "localdomain", "-1", ""), odd.split('\\'))
    }

    @Test fun `hosts gives the name to 127_0_0_1's neighbour, once`() {
        val fresh = Sandbox.hosts(null, "Pixel-9")
        assertEquals("127.0.0.1 localhost\n::1 localhost ip6-localhost\n127.0.1.1 Pixel-9\n", fresh)
        assertEquals(fresh, Sandbox.hosts(fresh, "Pixel-9"), "the same each launch")
        // Renamed: the old name goes; what the user added stays.
        val renamed = Sandbox.hosts(fresh + "10.0.0.2 nas\n", "Work-Phone")
        assertFalse("Pixel-9" in renamed, renamed)
        assertTrue("10.0.0.2 nas" in renamed && renamed.endsWith("127.0.1.1 Work-Phone\n"), renamed)
        assertEquals(1, Regex("127\\.0\\.1\\.1").findAll(Sandbox.hosts(renamed, "Work-Phone")).count())
    }
}
