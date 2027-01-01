package dev.btkb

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

/** Mirrors receiver/proto.go, which documents the wire format. */
object WifiProtocol {
    const val PORT = 47800
    private const val NONCE_SIZE = 16
    private const val CODE_LENGTH = 16
    private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val MAGIC = "BTKB1".toByteArray()

    private fun normalize(code: String) = code.uppercase()
        .replace('O', '0').replace('I', '1').replace('L', '1')
        .filter { it in CODE_ALPHABET }

    fun isCode(typed: String) = normalize(typed).length == CODE_LENGTH

    fun codeKey(code: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(("btkb-v1" + normalize(code)).toByteArray())

    /** Sends our random value and returns ours to theirs. */
    fun exchangeHello(input: InputStream, output: OutputStream): Pair<ByteArray, ByteArray> {
        val ours = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }
        output.write(MAGIC + ours)
        val hello = ByteArray(MAGIC.size + NONCE_SIZE)
        DataInputStream(input).readFully(hello)
        if (!hello.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("not a BTKB receiver")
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
