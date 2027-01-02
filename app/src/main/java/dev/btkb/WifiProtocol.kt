package dev.btkb

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

/** The receiver speaks another protocol version than this app. */
class OutdatedException : IOException()

/** Mirrors receiver/proto.go, which documents the wire format. */
object WifiProtocol {
    const val PORT = 47800
    private const val NONCE_SIZE = 16
    private const val CODE_LENGTH = 16
    private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val MAX_TEXT_BYTES = 200
    private const val KEYS: Byte = 1
    private const val MOUSE: Byte = 2
    private const val MEDIA: Byte = 3
    private const val TEXT: Byte = 4
    private const val TOUCH: Byte = 5
    private const val RING: Byte = 6
    private const val TAP: Byte = 7
    private const val CAMERA: Byte = 8
    private const val PICK: Byte = 9
    private const val PING: Byte = 10
    private const val MACRO: Byte = 11
    private const val MACRO_PLACE: Byte = 12
    private const val FIRST_DIRECTION = 0xF0
    private const val GROUP = 0xF8.toByte()
    private val MAGIC = "BTKB3".toByteArray()
    private const val NAME_LENGTH = 4 // "BTKB", followed by the version

    private fun normalize(code: String) = code.uppercase()
        .replace('O', '0').replace('I', '1').replace('L', '1')
        .filter { it in CODE_ALPHABET }

    fun isCode(typed: String) = normalize(typed).length == CODE_LENGTH

    fun codeKey(code: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(("btkb-v1" + normalize(code)).toByteArray())

    fun keys(report: ByteArray): ByteArray = byteArrayOf(KEYS) + report

    fun isKeys(message: ByteArray) = message[0] == KEYS

    fun mouse(report: MouseReport): ByteArray = ByteBuffer.allocate(10).put(MOUSE).put(report.buttons.toByte())
        .putShort(report.dx.toShort()).putShort(report.dy.toShort())
        .putShort(report.wheel.toShort()).putShort(report.hwheel.toShort()).array()

    fun media(usage: Int): ByteArray = ByteBuffer.allocate(3).put(MEDIA).putShort(usage.toShort()).array()

    /** The move pad's finger. */
    fun touch(report: TouchReport) = drag(TOUCH, report)

    /** The camera pad's finger. */
    fun camera(report: TouchReport) = drag(CAMERA, report)

    private fun drag(type: Byte, report: TouchReport): ByteArray {
        fun signed(value: Float) = (value * Short.MAX_VALUE).roundToInt().toShort()
        return ByteBuffer.allocate(12).put(type).put(if (report.held) 1 else 0)
            .putShort(part(report.spot.x)).putShort(part(report.spot.y)).putShort(part(report.spot.size))
            .putShort(signed(report.dx)).putShort(signed(report.dy)).array()
    }

    /** Shows on the PC where [TouchStick] will touch, or hides that again when [spot] is null. */
    fun ring(spot: TouchSpot?): ByteArray = ByteBuffer.allocate(8).put(RING).put(if (spot != null) 1 else 0)
        .putShort(part(spot?.x ?: 0f)).putShort(part(spot?.y ?: 0f)).putShort(part(spot?.size ?: 0f)).array()

    /** Touch button [number], from 1. */
    fun tap(number: Int, held: Boolean, at: TouchSpot): ByteArray = ByteBuffer.allocate(7).put(TAP).put(number.toByte())
        .put(if (held) 1 else 0).putShort(part(at.x)).putShort(part(at.y)).array()

    /** Starts or stops asking for a tap on the PC's screen. */
    fun pick(on: Boolean) = byteArrayOf(PICK, if (on) 1 else 0)

    /** The tapped place, or null when [message] is about something else. */
    fun place(message: ByteArray): WifiClient.Event.Picked? {
        if (message.size != 4) return null
        val parts = ByteBuffer.wrap(message)
        fun next() = (parts.short.toInt() and 0xFFFF) / 65535f
        return WifiClient.Event.Picked(next(), next())
    }

    /** The PC sends this back at once. */
    fun ping(id: Byte) = byteArrayOf(PING, id)

    /** The [ping] that [message] answers, or null when it is about something else. */
    fun answeredPing(message: ByteArray): Byte? = if (message.size == 2 && message[0] == PING) message[1] else null

    /** Starts [macro] on the PC. Buttons touch their place in [spots], or press their key without one. */
    fun macro(macro: Macro, spots: List<TouchSpot?>): ByteArray {
        fun playable(step: Macro.Step) =
            step !is Macro.Press || spots[step.button] != null || TouchButtons.key(step.button) != null
        val groups = macro.groups.map { it.copy(steps = it.steps.filter(::playable)) }
        val rows = groups.sumOf { it.steps.size } + if (macro.grouped) groups.size else 0
        val message = ByteBuffer.allocate(3 + rows * 7).put(MACRO).putShort(macro.times.toShort())
        for (group in groups) {
            if (macro.grouped) message.put(GROUP).putShort(group.times.toShort()).putInt(0)
            group.steps.forEach { putStep(message, it, spots) }
        }
        return message.array()
    }

    private fun putStep(message: ByteBuffer, step: Macro.Step, spots: List<TouchSpot?>) {
        fun time(ms: Int) = (ms / 10).toShort()
        when (step) {
            is Macro.Press -> {
                val spot = spots[step.button]
                message.put(if (spot != null) 0 else TouchButtons.key(step.button)!!.toByte())
                    .putShort(part(spot?.x ?: 0f)).putShort(part(spot?.y ?: 0f))
            }
            is Macro.Move -> message.put((FIRST_DIRECTION + step.direction.ordinal).toByte()).putShort(time(step.holdMs)).putShort(0)
        }
        message.putShort(time(step.waitMs))
    }

    /** What macros move: the game's joystick at [spot], or W, A, S and D without one. */
    fun macroPlace(spot: TouchSpot?): ByteArray = ByteBuffer.allocate(7).put(MACRO_PLACE)
        .putShort(part(spot?.x ?: 0f)).putShort(part(spot?.y ?: 0f)).putShort(part(spot?.size ?: 0f)).array()

    fun askMacroLevel() = byteArrayOf(MACRO_PLACE, 0)

    /** The highest [Macro.level] the PC can play, or null when [message] is about something else. */
    fun macroLevel(message: ByteArray): Int? =
        if (message.size == 2 && message[0] == MACRO_PLACE) message[1].toInt() else null

    /** Asks whether a macro runs on the PC. */
    fun askMacro() = byteArrayOf(MACRO, 0)

    /** Whether a macro runs, or null when [message] is about something else. */
    fun macroState(message: ByteArray): Boolean? =
        if (message.size == 2 && message[0] == MACRO) message[1] != 0.toByte() else null

    private fun part(value: Float) = (value * 0xFFFF).roundToInt().toShort()

    /** Splits [text] into messages that fit a frame, never inside a character. */
    fun text(text: String): List<ByteArray> {
        val messages = mutableListOf<ByteArray>()
        val chunk = ByteArrayOutputStream()
        fun flush() {
            if (chunk.size() > 0) messages += byteArrayOf(TEXT) + chunk.toByteArray()
            chunk.reset()
        }
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val bytes = String(Character.toChars(codePoint)).toByteArray()
            if (chunk.size() + bytes.size > MAX_TEXT_BYTES) flush()
            chunk.write(bytes, 0, bytes.size)
            i += Character.charCount(codePoint)
        }
        flush()
        return messages
    }

    /** Sends our random value and returns ours to theirs. */
    fun exchangeHello(input: InputStream, output: OutputStream): Pair<ByteArray, ByteArray> {
        val ours = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }
        output.write(MAGIC + ours)
        val hello = ByteArray(MAGIC.size + NONCE_SIZE)
        DataInputStream(input).readFully(hello)
        if (!hello.copyOf(NAME_LENGTH).contentEquals(MAGIC.copyOf(NAME_LENGTH))) throw IOException("not a BTKB receiver")
        if (!hello.copyOf(MAGIC.size).contentEquals(MAGIC)) throw OutdatedException()
        return ours to hello.copyOfRange(MAGIC.size, hello.size)
    }
}

/** Protects one direction of one connection. Not thread safe. */
class FrameCipher(key: ByteArray, direction: String, clientNonce: ByteArray, serverNonce: ByteArray) {
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private var counter = 0L
    private val sessionKey = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        update(direction.toByteArray())
        update(clientNonce)
        SecretKeySpec(doFinal(serverNonce), "AES")
    }

    fun write(output: OutputStream, plain: ByteArray) {
        val sealed = crypt(Cipher.ENCRYPT_MODE, plain)
        output.write(byteArrayOf(sealed.size.toByte()) + sealed)
    }

    fun read(input: InputStream): ByteArray {
        val size = input.read()
        if (size < 0) throw EOFException()
        val sealed = ByteArray(size)
        DataInputStream(input).readFully(sealed)
        return crypt(Cipher.DECRYPT_MODE, sealed)
    }

    private fun crypt(mode: Int, data: ByteArray): ByteArray {
        val nonce = ByteBuffer.allocate(12).putInt(0).putLong(counter++).array()
        cipher.init(mode, sessionKey, GCMParameterSpec(128, nonce))
        return cipher.doFinal(data)
    }
}
