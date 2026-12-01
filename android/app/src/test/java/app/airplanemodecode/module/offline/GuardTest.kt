package app.airplanemodecode.module.offline

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The offline guard (a shell script in the module's assets) against its own table of commands: what it refuses
 * with the phone offline, and what it lets through. The table is a script too (offline-guard-test), since the
 * phone runs it as well (offline check); here it's run by whatever sh, jq, awk and grep the build machine has,
 * and skipped where one of them is missing.
 */
class GuardTest {
    private val assets = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main/assets/modules/offline/libexec") }.firstOrNull { it.isDirectory }

    private fun has(tool: String) = runCatching { ProcessBuilder("sh", "-c", "command -v $tool").start().waitFor() == 0 }.getOrDefault(false)

    @Test fun `the guard refuses what needs the internet and nothing else`() {
        assumeTrue(assets != null && listOf("sh", "jq", "awk", "grep").all(::has), "needs sh, jq, awk and grep")
        val run = ProcessBuilder("sh", File(assets, "offline-guard-test").path, File(assets, "offline-guard").path).redirectErrorStream(true).start()
        val said = run.inputStream.bufferedReader().readText()
        check(run.waitFor(120, TimeUnit.SECONDS)) { "the table didn't finish" }
        assertEquals(0, run.exitValue(), said)
    }
}
