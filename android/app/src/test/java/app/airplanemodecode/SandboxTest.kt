package app.airplanemodecode

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * The sandbox: its hostname (the phone's own name, which Remote Control and the prompt show) in proot's fake uname
 * and /etc/hosts, its Alpine branch, the tar reader that unpacks it, and what ships in the APK for it.
 */
class SandboxTest {
    private val main = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main") }.first { it.isDirectory }

    // ---- the hostname ----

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

    // ---- Alpine ----

    @Test fun `the stable branch of the rootfs's release, else edge`() {
        assertEquals("v3.24", Sandbox.alpineBranch("3.24.1\n"))
        assertEquals("v3.9", Sandbox.alpineBranch("3.9.0"))
        assertEquals("edge", Sandbox.alpineBranch("edge"))
        assertEquals("edge", Sandbox.alpineBranch(""))
    }

    // ---- unpacking ----

    private fun header(name: String, mode: String, size: Long, type: Char, link: String = "") = ByteArray(512).also { b ->
        fun put(at: Int, s: String) = s.toByteArray().copyInto(b, at)
        put(0, name)
        put(100, mode.padStart(7, '0') + "\u0000")
        put(124, size.toString(8).padStart(11, '0') + " ")
        b[156] = type.code.toByte()
        put(157, link)
    }

    @Test fun `a tar header's name, size, mode and link`() {
        val file = TarHeader.parse(header("./usr/bin/tool", "755", 70_000, '0'))
        assertEquals("./usr/bin/tool", file.name)
        assertEquals(70_000L, file.size)
        assertEquals("755".toInt(8), file.mode)
        assertTrue(file.executable)
        assertFalse(TarHeader.parse(header("./etc/passwd", "644", 702, '0')).executable)
        assertTrue(TarHeader.parse(header("./x", "700", 1, '0')).executable, "the owner's x bit is enough")
        assertTrue(TarHeader.parse(header("./x", "4711", 1, '0')).executable, "setuid and all")
        val link = TarHeader.parse(header("./bin/sh", "777", 0, '2', link = "/bin/busybox"))
        assertEquals('2', link.type)
        assertEquals("/bin/busybox", link.link)
    }

    @Test fun `the rootfs's own headers read as tar reads them`() {
        val entries = HashMap<String, TarHeader>()
        GZIPInputStream(File(main, "assets/rootfs.tgz").inputStream().buffered()).use { input ->
            val block = ByteArray(512)
            while (input.readNBytes(block, 0, 512) == 512 && block.any { it != 0.toByte() }) {
                val entry = TarHeader.parse(block)
                entries[entry.name.removePrefix("./")] = entry
                input.skipNBytes((entry.size + 511) / 512 * 512)
            }
        }
        for (name in listOf("bin/busybox", "sbin/apk", "lib/ld-musl-aarch64.so.1")) assertTrue(entries.getValue(name).executable, name)
        assertFalse(entries.getValue("etc/passwd").executable)
        assertEquals('2', entries.getValue("bin/sh").type)
    }

    // ---- what ships in the APK ----

    @Test fun `proot and the rootfs are themselves, not Git LFS pointers checked out without LFS`() {
        for (name in listOf(Sandbox.PROOT, Sandbox.PROOT_LOADER)) {
            val start = File(main, "jniLibs/arm64-v8a/$name").readBytes().take(4)
            assertEquals(listOf<Byte>(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()), start, "$name isn't ELF")
        }
        assertEquals(listOf<Byte>(0x1f, 0x8b.toByte()), File(main, "assets/rootfs.tgz").readBytes().take(2), "rootfs.tgz isn't gzip")
    }

    @Test fun `the nested proot runs the APK's own proot, through the sandbox's bind of it`() {
        val shim = File(main, "assets/helpers/shims/proot").readText()
        assertTrue("${Sandbox.APPLIB}/${Sandbox.PROOT} " in shim, shim)
        assertTrue("PROOT_LOADER=${Sandbox.APPLIB}/${Sandbox.PROOT_LOADER} " in shim, shim)
    }

    // ---- the brief ----

    @Test fun `the brief says why Android's limit exists, and nothing on how to work around it`() {
        val line = Sandbox.LIMIT_BRIEF.lowercase()
        assertTrue("32" in line && "battery" in line && "killed (exit 137)" in line, line)
        for (advice in listOf("retry", "fewer", "parallel", "agents", "settings", "should", "only if")) assertFalse(advice in line, "$advice: $line")
        assertFalse("Android ends processes" in File(main, "assets/brief.md").readText(), "not in every brief: only while the limit is on")
    }
}
