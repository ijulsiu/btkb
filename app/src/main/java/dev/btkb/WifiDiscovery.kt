package dev.btkb

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/** Finds PCs running btkb-receiver. Blocks, so call it from a background thread. */
object WifiDiscovery {
    data class Pc(val name: String, val address: String)

    private const val ASK = "BTKB?"
    private const val ANSWER = "BTKB!"

    /** Returns the first PC that answers, or the one called [name] when given. */
    fun find(
        name: String?,
        targets: List<InetAddress> = broadcastAddresses(),
        port: Int = WifiProtocol.PORT,
        timeoutMs: Int = 1500,
    ): Pc? = try {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (target in targets) {
                // One network may refuse while another works.
                runCatching { socket.send(DatagramPacket(ASK.toByteArray(), ASK.length, target, port)) }
            }
            receive(socket, name, System.nanoTime() + timeoutMs * 1_000_000L)
        }
    } catch (e: IOException) {
        null
    }

    private fun receive(socket: DatagramSocket, name: String?, deadline: Long): Pc? {
        val packet = DatagramPacket(ByteArray(300), 300)
        while (true) {
            val leftMs = (deadline - System.nanoTime()) / 1_000_000
            if (leftMs <= 0) return null
            socket.soTimeout = leftMs.toInt()
            packet.length = packet.data.size
            try {
                socket.receive(packet)
            } catch (e: SocketTimeoutException) {
                return null
            }
            val text = String(packet.data, 0, packet.length)
            if (!text.startsWith(ANSWER)) continue
            val pc = Pc(text.removePrefix(ANSWER), packet.address.hostAddress ?: continue)
            if (name == null || pc.name == name) return pc
        }
    }

    private fun broadcastAddresses(): List<InetAddress> =
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast }
            .toList()
}
