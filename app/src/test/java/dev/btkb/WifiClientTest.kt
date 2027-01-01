package dev.btkb

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Talks to a small in-process receiver over a real socket. */
class WifiClientTest {
    private val code = "0123-4567-89AB-CDEF"
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).apply { soTimeout = 2000 }
    private val events = LinkedBlockingQueue<WifiClient.Event>()
    private val client = WifiClient(heartbeatMs = 50, timeoutMs = 500) { events += it }

    @After fun tearDown() {
        client.close()
        server.close()
    }

    private fun next(): WifiClient.Event? = events.poll(2, TimeUnit.SECONDS)

    private class Peer(val socket: Socket, val tx: FrameCipher, val rx: FrameCipher)

    private fun accept(peerCode: String = code): Peer {
        val socket = server.accept().apply { soTimeout = 2000 }
        val (ours, theirs) = WifiProtocol.exchangeHello(socket.getInputStream(), socket.getOutputStream())
        val key = WifiProtocol.codeKey(peerCode)
        return Peer(socket, FrameCipher(key, "s2c", theirs, ours), FrameCipher(key, "c2s", theirs, ours))
    }

    private fun connectedPeer(leds: Int = 0): Peer {
        client.connect("127.0.0.1", code, server.localPort)
        return accept().also { it.tx.write(it.socket.getOutputStream(), byteArrayOf(leds.toByte())) }
    }

    @Test fun connectsAndReportsCapsLock() {
        connectedPeer(leds = 2)
        assertEquals(WifiClient.Event.Connected, next())
        assertEquals(WifiClient.Event.Leds(capsLock = true), next())
    }

    @Test fun sendsReportsInOrder() {
        val peer = connectedPeer()
        next()
        client.send(WifiProtocol.keys(byteArrayOf(0, 0, 4, 0, 0, 0, 0, 0)))
        client.send(WifiProtocol.keys(byteArrayOf(0, 0, 5, 0, 0, 0, 0, 0)))
        val keys = (0 until 100).asSequence().map { peer.rx.read(peer.socket.getInputStream())[3].toInt() }
            .filter { it != 0 }.take(2).toList()
        assertEquals(listOf(4, 5), keys)
    }

    @Test fun keepsSendingWhenIdleSoTheReceiverKnowsWeAreThere() {
        val peer = connectedPeer()
        repeat(3) { assertArrayEquals(WifiProtocol.keys(ByteArray(8)), peer.rx.read(peer.socket.getInputStream())) }
    }

    @Test fun wrongCodeIsReportedAsSuch() {
        client.connect("127.0.0.1", code, server.localPort)
        val peer = accept("ZZZZ-ZZZZ-ZZZZ-ZZZZ")
        peer.tx.write(peer.socket.getOutputStream(), byteArrayOf(0))
        assertEquals(WifiClient.Event.WrongCode, next())
    }

    @Test fun closedReceiverIsReportedAsLost() {
        val peer = connectedPeer()
        next(); next()
        peer.socket.close()
        assertEquals(WifiClient.Event.Lost, next())
    }

    @Test fun silentReceiverIsReportedAsLost() {
        connectedPeer()
        next(); next()
        assertEquals(WifiClient.Event.Lost, next())
    }

    @Test fun nobodyListeningIsReportedAsLost() {
        val port = server.localPort
        server.close()
        client.connect("127.0.0.1", code, port)
        assertEquals(WifiClient.Event.Lost, next())
    }

    @Test fun closingOnPurposeReportsNothing() {
        connectedPeer()
        next(); next()
        client.close()
        assertTrue(events.poll(300, TimeUnit.MILLISECONDS) == null)
    }

    @Test fun idleReportsRepeatTheKeysNotTheLastMouseMove() {
        val peer = connectedPeer()
        next()
        val held = WifiProtocol.keys(byteArrayOf(0, 0, 4, 0, 0, 0, 0, 0))
        client.send(held)
        client.send(WifiProtocol.mouse(MouseReport(0, dx = 9)))
        val messages = (0 until 8).map { peer.rx.read(peer.socket.getInputStream()) }
        assertEquals(1, messages.count { it[0] == 2.toByte() })
        assertArrayEquals(held, messages.last())
    }

    @Test fun olderReceiverIsReportedAsOutdated() {
        client.connect("127.0.0.1", code, server.localPort)
        server.accept().getOutputStream().write("BTKB2".toByteArray() + ByteArray(16))
        assertEquals(WifiClient.Event.Outdated, next())
    }

    /** TestPickedPlaceReachesThePhone in the receiver sends the same bytes. */
    @Test fun reportsThePlaceTappedOnThePc() {
        val peer = connectedPeer()
        next(); next()
        peer.tx.write(peer.socket.getOutputStream(), byteArrayOf(-1, -1, 0x40, 0))
        val picked = next() as WifiClient.Event.Picked
        assertEquals(1f, picked.x, 0.001f)
        assertEquals(0.25f, picked.y, 0.001f)
    }
}
