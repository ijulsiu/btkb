package dev.btkb

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One connection to the PC receiver. Use a new instance for each connection.
 * [onEvent] runs on a background thread. Nothing is reported after [close].
 */
class WifiClient(
    private val heartbeatMs: Long = 300,
    private val timeoutMs: Int = 6000,
    private val pingMs: Long = 1000,
    private val onEvent: (Event) -> Unit,
) : WifiKeyboard.Client {
    sealed interface Event {
        data object Connected : Event
        data class Leds(val capsLock: Boolean) : Event
        /** A place on the PC's screen, as shares of its width and height. */
        data class Picked(val x: Float, val y: Float) : Event
        /** The PC answered after this long, or has not answered for this long. */
        data class Delay(val ms: Int) : Event
        /** A macro started or ended on the PC. */
        data class Macro(val running: Boolean) : Event
        /** The highest [dev.btkb.Macro.level] the receiver can play. */
        data class MacroLevel(val level: Int) : Event
        data object WrongCode : Event
        data object Outdated : Event
        data object Lost : Event
    }

    private val socket = Socket()
    private val writer = Executors.newSingleThreadScheduledExecutor()

    // Touched only on the writer thread.
    private var tx: FrameCipher? = null
    private var lastKeys = WifiProtocol.keys(ByteArray(8))

    @Volatile private var closed = false

    /** The ping that is waiting for its answer. */
    @Volatile private var ping: Ping? = null

    /** Receivers before 1.6 never answer, and must not look slow. */
    @Volatile private var answers = false

    private class Ping(val id: Byte, val sentAt: Long) {
        val age get() = ((System.nanoTime() - sentAt) / 1_000_000).toInt()
    }

    override fun connect(address: String, code: String) = connect(address, code, WifiProtocol.PORT)

    fun connect(address: String, code: String, port: Int) {
        thread(name = "btkb-wifi", isDaemon = true) {
            val end = try {
                run(address, code, port)
                Event.Lost
            } catch (e: GeneralSecurityException) {
                Event.WrongCode
            } catch (e: OutdatedException) {
                Event.Outdated
            } catch (e: IOException) {
                Event.Lost
            }
            if (!closed) onEvent(end)
            close()
        }
    }

    @Synchronized override fun send(message: ByteArray) {
        if (!closed) writer.execute { write(message) }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        // Let queued reports out first, so a final key release is not lost.
        writer.execute { socket.close() }
        writer.shutdown()
    }

    private fun run(address: String, code: String, port: Int) {
        socket.tcpNoDelay = true
        socket.soTimeout = timeoutMs
        socket.connect(InetSocketAddress(address, port), timeoutMs)
        val input = socket.getInputStream()
        val (ours, theirs) = WifiProtocol.exchangeHello(input, socket.getOutputStream())
        val key = WifiProtocol.codeKey(code)
        val rx = FrameCipher(key, "s2c", ours, theirs)
        val leds = rx.read(input) // fails here when the code is wrong
        startWriter(FrameCipher(key, "c2s", ours, theirs))
        report(Event.Connected)
        report(Event.Leds(HidReport.capsLock(leds)))
        while (true) {
            val message = rx.read(input)
            val answered = WifiProtocol.answeredPing(message)
            if (answered != null) {
                pingAnswered(answered)
            } else {
                report(
                    WifiProtocol.place(message)
                        ?: WifiProtocol.macroState(message)?.let(Event::Macro)
                        ?: WifiProtocol.macroLevel(message)?.let(Event::MacroLevel)
                        ?: Event.Leds(HidReport.capsLock(message)),
                )
            }
        }
    }

    private fun report(event: Event) {
        if (!closed) onEvent(event)
    }

    @Synchronized private fun startWriter(cipher: FrameCipher) {
        if (closed) return
        writer.execute { tx = cipher }
        writer.scheduleWithFixedDelay({ write(lastKeys) }, 0, heartbeatMs, TimeUnit.MILLISECONDS)
        writer.scheduleWithFixedDelay(::ping, pingMs, pingMs, TimeUnit.MILLISECONDS)
    }

    private var pings: Byte = 0

    /** Sends one ping at a time. While its answer is missing, the wait so far counts. */
    private fun ping() {
        val waiting = ping
        if (waiting != null && answers) {
            report(Event.Delay(waiting.age))
            return
        }
        val next = Ping(++pings, System.nanoTime())
        ping = next
        write(WifiProtocol.ping(next.id))
    }

    private fun pingAnswered(id: Byte) {
        val waiting = ping?.takeIf { it.id == id } ?: return
        ping = null
        answers = true
        report(Event.Delay(waiting.age))
    }

    private fun write(message: ByteArray) {
        val cipher = tx ?: return
        if (WifiProtocol.isKeys(message)) lastKeys = message
        try {
            cipher.write(socket.getOutputStream(), message)
        } catch (e: IOException) {
            socket.close() // the reader thread notices and reports it
        }
    }
}
