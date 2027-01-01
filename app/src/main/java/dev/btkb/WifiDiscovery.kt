package dev.btkb

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/** Finds PCs running btkb-receiver. Blocks, so call it from a background thread. */
object WifiDiscovery {
    data class Pc(val name: String, val address: String)

    private const val ASK = "BTKB?"
    private const val ANSWER = "BTKB!"
    private const val TIMEOUT_MS = 1500

    /** Returns the PC called [name] as soon as it answers, or the first one when [name] is null. */
    fun find(
        name: String?,
        targets: List<InetAddress> = broadcastAddresses(),
        port: Int = WifiProtocol.PORT,
        timeoutMs: Int = TIMEOUT_MS,
    ): Pc? {
        var found: Pc? = null
        ask(targets, port, timeoutMs) { pc ->
            if (name == null || pc.name == name) found = pc
            found == null
        }
        return found
    }

    /** Waits the whole time and returns every PC that answered. */
    fun findAll(
        targets: List<InetAddress> = broadcastAddresses(),
        port: Int = WifiProtocol.PORT,
        timeoutMs: Int = TIMEOUT_MS,
    ): List<Pc> {
        val found = mutableSetOf<Pc>()
        ask(targets, port, timeoutMs) { pc ->
            found += pc
            true
        }
        return found.toList()
    }

    /** Hands over each answer until time is up or [onAnswer] returns false. */
    private fun ask(targets: List<InetAddress>, port: Int, timeoutMs: Int, onAnswer: (Pc) -> Boolean) {
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (target in targets) {
                    // One network may refuse while another works.
                    runCatching { socket.send(DatagramPacket(ASK.toByteArray(), ASK.length, target, port)) }
                }
                val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                val packet = DatagramPacket(ByteArray(300), 300)
                while (true) {
                    val leftMs = (deadline - System.nanoTime()) / 1_000_000
                    if (leftMs <= 0) return
                    socket.soTimeout = leftMs.toInt()
                    packet.length = packet.data.size
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length)
                    val address = packet.address.hostAddress
                    if (!text.startsWith(ANSWER) || address == null) continue
                    if (!onAnswer(Pc(text.removePrefix(ANSWER), address))) return
                }
            }
        } catch (e: IOException) {
            // Nobody else answered in time, or there is no network.
        }
    }

    /** Every network the phone is on, its own hotspot included. */
    private fun broadcastAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast }
            .toList()
    }.getOrDefault(emptyList())
}
