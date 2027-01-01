package dev.btkb

enum class Status { STARTING, UNSUPPORTED, BLOCKED, READY, CONNECTING, CONNECTED, UNREACHABLE, WRONG_CODE, OUTDATED }

/** A way to control a PC. Call it from the main thread. Input is dropped unless [status] is CONNECTED. */
interface KeyboardLink {
    val status: Status
    val hostName: String?
    val capsLock: Boolean

    /** The app came to the screen: connect to the last PC if there is one. Safe to call repeatedly. */
    fun start()

    /** The app left the screen. */
    fun pause()
    fun stop()
    fun disconnect()

    fun sendKeys(report: ByteArray)
    fun sendMouse(report: MouseReport)
    fun sendMedia(usage: Int)

    /** Returns how many characters could not be sent. */
    fun sendText(text: String): Int
}
