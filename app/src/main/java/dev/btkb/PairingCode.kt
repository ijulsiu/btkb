package dev.btkb

import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** What the QR code in the receiver's window says: BTKB:code:address:name. */
data class PairingCode(val code: String, val address: String, val name: String?) {
    companion object {
        private val NUMBER = "(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)"
        private val FORMAT = Regex("BTKB:([^:]*):($NUMBER(?:\\.$NUMBER){3}):(.*)")

        /** Returns null for any other QR code. */
        fun parse(text: String): PairingCode? {
            val (code, address, name) = FORMAT.matchEntire(text)?.destructured ?: return null
            return if (WifiProtocol.isCode(code)) PairingCode(code, address, name.ifEmpty { null }) else null
        }
    }
}

/** The brightness of one camera picture, one byte per pixel. [stride] is the length of a row in memory. */
class LumaFrame(private val pixels: ByteArray, private val stride: Int, private val width: Int, private val height: Int) {
    fun readQr(): String? {
        val source = PlanarYUVLuminanceSource(pixels, stride, height, 0, 0, width, height, false)
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (e: ReaderException) {
            null // no readable code in this picture
        }
    }
}
