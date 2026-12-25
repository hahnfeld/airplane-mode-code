package app.airplanemodecode.module.phone

import app.airplanemodecode.module.phone.ShizukuNext.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64

/**
 * Shizuku-Next, as Phone Use gets it: what a download must be before it's kept, how it's copied, what Android's
 * installer means by its answers, and how the app's own accessibility service is added to those already on. Its real
 * signing certificate (exported from 14.0.47-next with apksigner) is in the test resources.
 */
class ShizukuNextTest {
    private val nextCert: ByteArray = javaClass.getResource("/shizuku-next-cert.pem")!!.readText()
        .lines().filterNot { it.startsWith("-----") }.joinToString("").let(Base64.getDecoder()::decode)
    private val otherCert = ByteArray(512) { (it * 31).toByte() }   // RikkaApps' Shizuku, say: any other key
    private val rotatedCert = ByteArray(512) { (it * 17).toByte() }   // a key Shizuku-Next might rotate to

    // ---- is it Shizuku-Next ----

    @Test fun `the pinned fingerprint is Shizuku-Next's real certificate`() {
        assertEquals(ShizukuNext.CERT_SHA256, ShizukuNext.sha256(nextCert))
        assertTrue(ShizukuNext.isNext(listOf(nextCert)))
    }

    @Test fun `any other signer is not Shizuku-Next, nor no signer, nor a second one beside it`() {
        assertFalse(ShizukuNext.isNext(listOf(otherCert)))
        assertFalse(ShizukuNext.isNext(emptyList()))
        assertFalse(ShizukuNext.isNext(listOf(nextCert, otherCert)), "signed by another key too")
    }

    @Test fun `a key Shizuku-Next rotated to still counts, by the history Android keeps`() {
        assertTrue(ShizukuNext.isNext(listOf(rotatedCert), history = listOf(nextCert, rotatedCert)))
        assertFalse(ShizukuNext.isNext(listOf(rotatedCert), history = listOf(otherCert, rotatedCert)), "rotated from someone else's")
        assertFalse(ShizukuNext.isNext(listOf(rotatedCert)), "no history: just another key")
        assertFalse(ShizukuNext.isNext(listOf(rotatedCert, otherCert), history = listOf(nextCert)), "several signers: no lineage")
    }

    @Test fun `only Shizuku-Next, under Shizuku's package, is kept`() {
        assertNull(ShizukuNext.refuse("moe.shizuku.privileged.api", listOf(nextCert)))
        assertNull(ShizukuNext.refuse("moe.shizuku.privileged.api", listOf(rotatedCert), listOf(nextCert, rotatedCert)))
        assertNotNull(ShizukuNext.refuse(null, listOf(nextCert)), "not an app: a download cut short")
        assertNotNull(ShizukuNext.refuse("com.example.evil", listOf(nextCert)), "another package, even with the key")
        assertNotNull(ShizukuNext.refuse("moe.shizuku.privileged.api", listOf(otherCert)), "Shizuku's package, another key")
        assertNotNull(ShizukuNext.refuse("moe.shizuku.privileged.api", emptyList()), "unsigned")
    }

    // ---- the download ----

    private fun bytes(n: Int) = ByteArray(n) { it.toByte() }

    /** Hands out [data] a little at a time, as a network does. */
    private fun trickle(data: ByteArray): InputStream = object : InputStream() {
        private var at = 0
        override fun read() = if (at < data.size) data[at++].toInt() and 0xff else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= data.size) return -1
            val n = minOf(len, 7_777, data.size - at)
            System.arraycopy(data, at, b, off, n); at += n
            return n
        }
    }

    @Test fun `a download is copied whole, saying how far it is each megabyte`() {
        val data = bytes(3_200_000)
        val out = ByteArrayOutputStream()
        val said = mutableListOf<String>()
        ShizukuNext.copy(trickle(data), out, data.size.toLong(), said::add)
        assertTrue(data.contentEquals(out.toByteArray()))
        assertEquals(listOf("0 of 3 MB", "1 of 3 MB", "2 of 3 MB", "3 of 3 MB").map { "Downloading Shizuku-Next: $it" }, said)
    }

    @Test fun `a download of unknown size is copied too`() {
        val out = ByteArrayOutputStream()
        ShizukuNext.copy(trickle(bytes(10_000)), out, -1) {}
        assertEquals(10_000, out.size())
    }

    @Test fun `a download cut short fails, saying to retry`() {
        val e = assertThrows(IllegalStateException::class.java) { ShizukuNext.copy(trickle(bytes(1000)), ByteArrayOutputStream(), 5000) {} }
        assertTrue("Retry" in e.message!!, e.message)
    }

    @Test fun `a download too large to be Shizuku-Next is stopped, said or not`() {
        assertThrows(IllegalStateException::class.java) { ShizukuNext.copy(ByteArrayInputStream(bytes(10)), ByteArrayOutputStream(), ShizukuNext.MAX_BYTES + 1) {} }
        // Says nothing of its size, and runs on: stopped once past the limit, not after.
        val endless = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = len
        }
        val out = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) { ShizukuNext.copy(endless, out, -1) {} }
        assertTrue(out.size() <= ShizukuNext.MAX_BYTES)
    }

    @Test fun `progress in whole megabytes, as Android counts them`() {
        assertEquals("0 of 8 MB", ShizukuNext.progress(0, 7_770_026), "the checklist says about 8 MB: so does this")
        assertEquals("4 of 8 MB", ShizukuNext.progress(4_200_000, 7_770_026))
        assertEquals("8 of 8 MB", ShizukuNext.progress(7_770_026, 7_770_026))
        assertEquals("3 MB", ShizukuNext.progress(3_000_000, -1), "size unknown")
    }

    // ---- Android's installer ----

    @Test fun `what the installer's answers mean`() {
        assertSame(Outcome.Ask, ShizukuNext.outcome(-1, null), "STATUS_PENDING_USER_ACTION: show its screen")
        assertSame(Outcome.Installed, ShizukuNext.outcome(0, null), "STATUS_SUCCESS")
        assertSame(Outcome.Cancelled, ShizukuNext.outcome(3, "INSTALL_FAILED_ABORTED: User rejected"), "STATUS_FAILURE_ABORTED")
        val conflict = ShizukuNext.outcome(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match")
        assertInstanceOf(Outcome.Failed::class.java, conflict)
        assertEquals("INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match", (conflict as Outcome.Failed).why)
        assertEquals("status 6", (ShizukuNext.outcome(6, " ") as Outcome.Failed).why, "no message: its code")
    }

    @Test fun `the download stays only while Android may yet install it`() {
        assertTrue(ShizukuNext.keepsDownload(Outcome.Ask))
        assertTrue(ShizukuNext.keepsDownload(Outcome.Cancelled), "closed: Install again needs it")
        assertFalse(ShizukuNext.keepsDownload(Outcome.Installed), "done with")
        assertFalse(ShizukuNext.keepsDownload(ShizukuNext.outcome(4, "INSTALL_FAILED_INVALID_APK")), "broken: downloaded afresh")
        assertTrue(ShizukuNext.keepsDownload(ShizukuNext.outcome(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE")),
            "a conflict: a new download would meet it again, so no loop of downloads")
        assertTrue(ShizukuNext.keepsDownload(ShizukuNext.outcome(6, "INSTALL_FAILED_INSUFFICIENT_STORAGE")), "no room: free some, Install again")
    }

    @Test fun `a conflict tells the user what only they can clear, anything else what Android said`() {
        val conflict = ShizukuNext.failure(ShizukuNext.outcome(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE") as Outcome.Failed)
        assertTrue("Uninstall it" in conflict && "work profile" in conflict, conflict)
        val other = ShizukuNext.failure(ShizukuNext.outcome(6, "INSTALL_FAILED_INSUFFICIENT_STORAGE") as Outcome.Failed)
        assertTrue("INSUFFICIENT_STORAGE" in other && "Install again" in other, other)
    }

    @Test fun `Shizuku's package already there blocks the install, unless it's Shizuku-Next`() {
        assertFalse(ShizukuNext.blocks(present = false, isNext = false), "nothing there: install")
        assertTrue(ShizukuNext.blocks(present = true, isNext = false), "another Shizuku, or a stealth stub: Android would refuse")
        assertFalse(ShizukuNext.blocks(present = true, isNext = true), "Shizuku-Next in a work profile: Android installs it here too")
    }

    @Test fun `a shell command that fails is a failure, saying what it printed`() {
        ShizukuNext.ran(0, "")
        val e = assertThrows(IllegalStateException::class.java) { ShizukuNext.ran(255, "Security exception: Permission denial\n") }
        assertTrue("exit 255" in e.message!! && "Permission denial" in e.message!!, e.message)
    }

    // ---- phone screen access ----

    private val service = "app.airplanemodecode/app.airplanemodecode.module.phone.PhoneAccessibility"

    @Test fun `the app's accessibility service joins those already on, and none goes`() {
        assertEquals(service, ShizukuNext.withService("null", service), "settings get prints null when there are none")
        assertEquals(service, ShizukuNext.withService("", service))
        assertEquals(service, ShizukuNext.withService(null, service))
        assertEquals("com.x/.Reader:$service", ShizukuNext.withService("com.x/.Reader", service))
        assertEquals("com.x/.Reader:com.y/.Y:$service", ShizukuNext.withService("com.x/.Reader:com.y/.Y\n", service))
    }

    @Test fun `already on, nothing to change`() {
        assertNull(ShizukuNext.withService("com.x/.Reader:$service", service))
        assertNull(ShizukuNext.withService(service.uppercase(), service), "Android compares them ignoring case")
        assertNull(ShizukuNext.withService("app.airplanemodecode/.module.phone.PhoneAccessibility", service), "written short, it's the same one")
    }

    @Test fun `the list goes into a shell command, so nothing but component names gets through`() {
        assertEquals("com.x/com.x.Outer\$Inner:$service", ShizukuNext.withService("com.x/com.x.Outer\$Inner", service), "an inner class is fine")
        for (bad in listOf("com.x/.A'; reboot; '", "com.x/.A B", "com.x/.A;rm", "com.x/.A`id`")) {
            assertThrows(IllegalStateException::class.java, { ShizukuNext.withService(bad, service) }, bad)
        }
    }
}
