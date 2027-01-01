package dev.btkb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException

class WifiProtocolTest {
    private val key = WifiProtocol.codeKey("0123-4567-89AB-CDEF")
    private fun nonce(start: Int) = ByteArray(16) { (start + it).toByte() }
    private fun cipher(direction: String = "c2s") = FrameCipher(key, direction, nonce(0), nonce(100))

    @Test fun codeIsReadLeniently() {
        listOf("0123456789abcdef", " o123 4567 89ab cdef ", "0I23-4567-89AB-CDEF", "0l23-4567-89AB-CDEF").forEach {
            assertArrayEquals(it, key, WifiProtocol.codeKey(it))
        }
    }

    @Test fun incompleteCodesAreNotAccepted() {
        assertTrue(WifiProtocol.isCode("0123-4567-89ab-cdef"))
        assertFalse(WifiProtocol.isCode("0123-4567"))
        assertFalse(WifiProtocol.isCode(""))
    }

    /** The receiver's TestWireFormatMatchesAndroid checks the same bytes. */
    @Test fun wireFormatMatchesTheReceiver() {
        val out = ByteArrayOutputStream()
        val tx = cipher()
        tx.write(out, byteArrayOf(2, 0, 4, 0, 0, 0, 0, 0))
        tx.write(out, ByteArray(8))
        assertEquals(
            "18c894852ad331e5dca4217ed340a167b2e2fa76c55ed3dcef" +
                "18f3289a4b1d2f1efbcb30e7fb2dbf791c8a627636808fe760",
            out.toByteArray().joinToString("") { "%02x".format(it) },
        )
    }

    @Test fun framesRoundTrip() {
        val out = ByteArrayOutputStream()
        val tx = cipher()
        repeat(3) { tx.write(out, byteArrayOf(it.toByte())) }
        val input = ByteArrayInputStream(out.toByteArray())
        val rx = cipher()
        repeat(3) { assertArrayEquals(byteArrayOf(it.toByte()), rx.read(input)) }
    }

    @Test fun framesFromTheOtherDirectionAreRejected() {
        val out = ByteArrayOutputStream()
        cipher("s2c").write(out, byteArrayOf(1))
        assertThrows(GeneralSecurityException::class.java) { cipher().read(ByteArrayInputStream(out.toByteArray())) }
    }
}
