package app.airplanemodecode.module.dev

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** What App Development's rows show for its scripts' lines: plain words for the steps, nothing new for the rest. */
class DevProgressTest {
    @Test fun `each step of the scripts has plain words`() {
        assertEquals("Installing Java…", Progress.of("==> JDK 17 (Alpine)"))
        assertEquals("Installing Java…", Progress.of("==> installing Alpine's JDK (musl-native HotSpot; real apk pulls the full dep tree)"))
        assertEquals("Getting aapt2…", Progress.of("==> aapt2 (Termux aarch64 build)"))
        assertEquals("Getting d8 and apksigner…", Progress.of("==> d8 and apksigner (jars only)"))
        assertEquals("Getting android.jar from Google…", Progress.of("==> android.jar for API 35 (from Google)"))
        assertEquals("Getting apktool…", Progress.of("==> apktool"))
        assertEquals("Getting jadx…", Progress.of("==> jadx"))
        assertEquals("Getting the Termux package list…", Progress.of("fetching package index..."))
        assertEquals("Installing Termux packages…", Progress.of("installing 3 package(s) with all dependencies..."))
    }

    @Test fun `counts and percentages come through`() {
        assertEquals("Installing packages: 14 of 52", Progress.of("(14/52) Installing openjdk17-jre-headless (17.0.15_p6-r0)"))
        assertEquals("Downloading android.jar from Google: 45%", Progress.of("platform.zip         45% |*************              | 27.0M  0:00:05 ETA"))
        assertEquals("Downloading apktool.jar…", Progress.of("fetching apktool.jar"))
        assertEquals("Installed aapt2", Progress.of("+ aapt2"))
    }

    @Test fun `anything else keeps what the row shows`() {
        for (line in listOf("have jadx", "ANDROID_HOME=/root/android-sdk", "javac      /usr/bin/javac", "! download failed", "Connecting to dl.google.com"))
            assertNull(Progress.of(line), line)
    }

    /** The scripts' section lines, as they are today: a new one without words here shows nothing new, so it's caught. */
    @Test fun `every section line of the scripts is known`() {
        val bin = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/main/assets/modules/dev/bin") }.first { it.isDirectory }
        val sections = listOf("android-sdk-install", "apk-tools-install", "termux-install").flatMap { File(bin, it).readLines() }
            .mapNotNull { Regex("""echo "(==> [^"$]+)""").find(it)?.groupValues?.get(1) }
        assertTrue(sections.size >= 8, sections.toString())
        for (s in sections) assertTrue(Progress.of(s) != null, "no words for: $s")
    }
}
