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
        tx.write(out, WifiProtocol.keys(byteArrayOf(2, 0, 4, 0, 0, 0, 0, 0)))
        tx.write(out, WifiProtocol.text("é").single())
        assertEquals(
            "19cb96812ed331e5dcb716894d77564912cf593cf38108bc2798" +
                "13f7eb338fc7208ca36918e0b9fd860eb3849bbc",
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

    @Test fun mouseMessageIsBigEndian() {
        val message = WifiProtocol.mouse(MouseReport(1, dx = 5, dy = -300, wheel = -120, hwheel = 40))
        assertEquals("02010005fed4ff880028", message.joinToString("") { "%02x".format(it) })
    }

    @Test fun mediaMessageIsBigEndian() =
        assertEquals(listOf<Byte>(3, 0, 0xE9.toByte()), WifiProtocol.media(0xE9).toList())

    @Test fun longTextIsSplitWithoutBreakingCharacters() {
        val text = "aé😀".repeat(200)
        val messages = WifiProtocol.text(text)
        assertTrue(messages.size > 1)
        messages.forEach { assertTrue("frame too long: ${it.size}", it.size + 16 <= 255) }
        assertEquals(text, messages.joinToString("") { String(it, 1, it.size - 1) })
        messages.forEach { assertFalse("\uFFFD" in String(it, 1, it.size - 1)) }
    }

    @Test fun emptyTextSendsNothing() = assertTrue(WifiProtocol.text("").isEmpty())

    /** The receiver's touchMessage in touch_test.go has the same layout. */
    @Test fun touchMessageIsBigEndian() {
        fun hex(report: TouchReport) = WifiProtocol.touch(report).joinToString("") { "%02x".format(it) }
        val spot = TouchSpot(x = 1f, y = 0.5f, size = 0.25f)
        assertEquals("0501ffff800040007fff8001", hex(TouchReport(spot, held = true, dx = 1f, dy = -1f)))
        assertEquals("0500ffff8000400000000000", hex(TouchReport(spot, held = false, dx = 0f, dy = 0f)))
    }

    /** The receiver's ringMessage in ring_test.go has the same layout. */
    @Test fun ringMessageShowsOrHides() {
        fun hex(spot: TouchSpot?) = WifiProtocol.ring(spot).joinToString("") { "%02x".format(it) }
        assertEquals("0601ffff80004000", hex(TouchSpot(x = 1f, y = 0.5f, size = 0.25f)))
        assertEquals("0600000000000000", hex(null))
    }

    /** The receiver's tapMessage in touch_test.go has the same layout. */
    @Test fun tapMessageNamesTheButton() {
        fun hex(held: Boolean) = WifiProtocol.tap(11, held, TouchSpot(x = 1f, y = 0.5f, size = 0.1f)).joinToString("") { "%02x".format(it) }
        assertEquals("070b01ffff8000", hex(true))
        assertEquals("070b00ffff8000", hex(false))
    }

    @Test fun cameraMessageDiffersFromTouchOnlyInItsType() {
        val report = TouchReport(TouchSpot(0.3f, 0.4f, 0.2f), held = true, dx = 0.5f, dy = -0.5f)
        val camera = WifiProtocol.camera(report)
        assertEquals(8, camera[0].toInt())
        assertEquals(WifiProtocol.touch(report).drop(1), camera.drop(1))
    }
}
