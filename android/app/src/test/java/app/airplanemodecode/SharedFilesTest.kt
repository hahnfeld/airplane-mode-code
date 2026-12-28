package app.airplanemodecode

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** What xdg-open may hand another app: a file in the sandbox or the phone's storage, but not a hidden one or an APK. */
class SharedFilesTest {
    private val roots = listOf(File("/data/user/0/app/files"), File("/storage/emulated/0"))

    private fun shareable(path: String) = SharedFiles.shareable(File(path), roots)

    @Test fun `files in the sandbox and the phone's storage`() {
        assertTrue(shareable("/data/user/0/app/files/workspace/report.pdf"))
        assertTrue(shareable("/storage/emulated/0/Download/notes.md"))
    }

    @Test fun `nothing outside them`() {
        assertFalse(shareable("/data/user/0/other/files/secret.txt"))
        assertFalse(shareable("/data/user/0/app/filesystem.txt"), "a sibling with the same start isn't inside")
        assertFalse(shareable("/system/etc/hosts"))
    }

    @Test fun `no hidden file, nor one in a hidden folder, nor an APK`() {
        assertFalse(shareable("/data/user/0/app/files/home/.claude/.credentials.json"))
        assertFalse(shareable("/data/user/0/app/files/home/.ssh/id_ed25519"))
        assertFalse(shareable("/storage/emulated/0/Download/app.APK"))
        assertTrue(shareable("/data/user/0/app/files/workspace/a.b/c.txt"), "a dot inside a name hides nothing")
    }
}
