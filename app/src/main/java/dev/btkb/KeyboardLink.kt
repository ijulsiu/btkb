package dev.btkb

enum class Status { STARTING, UNSUPPORTED, BLOCKED, READY, CONNECTING, CONNECTED, UNREACHABLE, WRONG_CODE }

/** A way to get key reports to a PC. Call it from the main thread. */
interface KeyboardLink {
    val status: Status
    val hostName: String?
    val capsLock: Boolean

    /** Connects to the last PC if there is one. Safe to call repeatedly. */
    fun start()
    fun stop()
    fun disconnect()
    fun send(report: ByteArray)
}
