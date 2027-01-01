package dev.btkb

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingCodeTest {
    private val text = "BTKB:10JZBQRZFS676J62:192.168.1.20:ALLY" // app_test.go on the PC writes the same text

    @Test fun readsWhatTheReceiverShows() {
        assertEquals(PairingCode("10JZBQRZFS676J62", "192.168.1.20", "ALLY"), PairingCode.parse(text))
    }

    @Test fun nameMayHoldAnything() {
        assertEquals("Mein PC: ü", PairingCode.parse("BTKB:10JZBQRZFS676J62:192.168.1.20:Mein PC: ü")?.name)
        assertNull(PairingCode.parse("BTKB:10JZBQRZFS676J62:192.168.1.20:")!!.name)
    }

    @Test fun otherCodesAreRefused() {
        listOf(
            "", "https://example.com", "WIFI:S:home;T:WPA;P:secret;;",
            "BTKB:SHORT:192.168.1.20:ALLY", "BTKB:10JZBQRZFS676J62:example.com:ALLY",
            "BTKB:10JZBQRZFS676J62:192.168.1.999:ALLY", "BTKB:10JZBQRZFS676J62", "btkb$text",
        ).forEach { assertNull(it, PairingCode.parse(it)) }
    }

    /** A grey camera picture with the code somewhere in it, turned by quarter turns. */
    private fun picture(quarterTurns: Int): LumaFrame {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 300, 300)
        val stride = WIDTH + 32
        val pixels = ByteArray(stride * HEIGHT) { 90 }
        for (y in 0 until 300) for (x in 0 until 300) {
            val (sx, sy) = when (quarterTurns) { 0 -> x to y; 1 -> y to 299 - x; 2 -> 299 - x to 299 - y; else -> 299 - y to x }
            pixels[(y + 200) * stride + x + 700] = if (code[sx, sy]) 40 else 210.toByte()
        }
        return LumaFrame(pixels, stride, WIDTH, HEIGHT)
    }

    @Test fun findsTheCodeHoweverThePhoneIsHeld() {
        for (turns in 0..3) assertEquals("turned $turns", text, picture(turns).readQr())
    }

    @Test fun emptyPictureHoldsNothing() {
        assertNull(LumaFrame(ByteArray(WIDTH * HEIGHT) { 90 }, WIDTH, WIDTH, HEIGHT).readQr())
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
    }
}
