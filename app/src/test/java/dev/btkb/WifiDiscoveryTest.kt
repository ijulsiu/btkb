package dev.btkb

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

class WifiDiscoveryTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val receiver = DatagramSocket(0, loopback)

    @After fun tearDown() = receiver.close()

    private fun answerWith(vararg answers: String) = thread(isDaemon = true) {
        val packet = DatagramPacket(ByteArray(64), 64)
        runCatching {
            receiver.receive(packet)
            if (String(packet.data, 0, packet.length) != "BTKB?") return@runCatching
            answers.forEach { receiver.send(DatagramPacket(it.toByteArray(), it.length, packet.socketAddress)) }
        }
    }

    private fun find(name: String? = null) =
        WifiDiscovery.find(name, listOf(loopback), receiver.localPort, timeoutMs = 300)

    @Test fun findsAReceiverByItsAnswer() {
        answerWith("BTKB!ROG-ALLY")
        assertEquals(WifiDiscovery.Pc("ROG-ALLY", "127.0.0.1"), find())
    }

    @Test fun skipsOtherPcsWhenLookingForOne() {
        answerWith("BTKB!OTHER", "garbage", "BTKB!ROG-ALLY")
        assertEquals("ROG-ALLY", find("ROG-ALLY")?.name)
    }

    @Test fun givesUpWhenNobodyAnswers() = assertNull(find())

    @Test fun findsEveryReceiverOnce() {
        answerWith("BTKB!ROG-ALLY", "garbage", "BTKB!ROG-ALLY", "BTKB!DESK")
        val all = WifiDiscovery.findAll(listOf(loopback), receiver.localPort, timeoutMs = 300)
        assertEquals(listOf("ROG-ALLY", "DESK"), all.map { it.name })
    }

    @Test fun findsNothingWhenNobodyAnswers() =
        assertEquals(emptyList<WifiDiscovery.Pc>(), WifiDiscovery.findAll(listOf(loopback), receiver.localPort, timeoutMs = 50))
}
