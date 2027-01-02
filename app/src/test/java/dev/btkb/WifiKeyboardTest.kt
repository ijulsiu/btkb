package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiKeyboardTest {
    private class FakeClient(val onEvent: (WifiClient.Event) -> Unit) : WifiKeyboard.Client {
        var address: String? = null
        var closed = false
        val sent = mutableListOf<ByteArray>()
        override fun connect(address: String, code: String) { this.address = address }
        override fun send(message: ByteArray) { sent += message }
        override fun close() { closed = true }
    }

    private class FakeStore(override var address: String?, override var code: String?, override var name: String?) :
        WifiKeyboard.Store

    private val clients = mutableListOf<FakeClient>()
    private val timers = mutableListOf<() -> Unit>()
    private var found: WifiDiscovery.Pc? = null
    private val store = FakeStore("10.0.0.5", "code", "ALLY")
    private val keyboard = WifiKeyboard(
        store,
        newClient = { onEvent -> FakeClient(onEvent).also { clients += it } },
        search = { _, done -> done(found) },
        schedule = { _, action -> timers += action },
        onChange = {},
    )

    private val client get() = clients.last()
    private fun runTimers() = timers.toList().also { timers.clear() }.forEach { it() }
    private fun lose() = client.onEvent(WifiClient.Event.Lost)
    private fun connected() {
        keyboard.start()
        client.onEvent(WifiClient.Event.Connected)
    }

    @Test fun startConnectsToTheSavedPc() {
        keyboard.start()
        assertEquals("10.0.0.5", client.address)
        assertEquals(Status.CONNECTING, keyboard.status)
    }

    @Test fun lostConnectionComesBackByItself() {
        connected()
        lose()
        assertEquals(Status.UNREACHABLE, keyboard.status)
        runTimers()
        assertEquals(2, clients.size)
        client.onEvent(WifiClient.Event.Connected)
        assertEquals(Status.CONNECTED, keyboard.status)
    }

    @Test fun keepsRetryingWithoutFlickering() {
        connected()
        repeat(6) {
            lose()
            assertEquals(Status.UNREACHABLE, keyboard.status)
            runTimers()
            assertEquals(Status.UNREACHABLE, keyboard.status)
        }
        assertEquals(7, clients.size)
    }

    @Test fun followsThePcToANewAddress() {
        keyboard.start()
        found = WifiDiscovery.Pc("ALLY", "10.0.0.9")
        lose()
        assertEquals("10.0.0.9", client.address)
        assertEquals("10.0.0.9", store.address)
    }

    @Test fun pcWithTwoAddressesIsNotHammered() {
        keyboard.start()
        found = WifiDiscovery.Pc("ALLY", "10.0.0.9")
        lose()
        found = WifiDiscovery.Pc("ALLY", "10.0.0.5")
        lose()
        assertEquals("second hop must wait for the timer", 2, clients.size)
        runTimers()
        assertEquals(3, clients.size)
    }

    @Test fun disconnectingOnPurposeStaysDisconnected() {
        connected()
        lose()
        keyboard.disconnect()
        runTimers()
        keyboard.start()
        assertEquals(1, clients.size)
        assertEquals(Status.READY, keyboard.status)
    }

    @Test fun connectAfterDisconnectWorks() {
        connected()
        keyboard.disconnect()
        keyboard.connect()
        assertEquals(Status.CONNECTING, keyboard.status)
    }

    @Test fun noRetriesInTheBackgroundUntilTheAppReturns() {
        connected()
        keyboard.pause()
        lose()
        runTimers()
        assertEquals(1, clients.size)
        keyboard.start()
        assertEquals(2, clients.size)
    }

    @Test fun wrongCodeAndOldReceiverDoNotRetry() {
        listOf(WifiClient.Event.WrongCode to Status.WRONG_CODE, WifiClient.Event.Outdated to Status.OUTDATED)
            .forEach { (event, status) ->
                keyboard.connect()
                val count = clients.size
                client.onEvent(event)
                runTimers()
                assertEquals(status, keyboard.status)
                assertEquals(count, clients.size)
            }
    }

    @Test fun eventsFromAReplacedConnectionAreIgnored() {
        keyboard.start()
        val old = client
        keyboard.connect()
        old.onEvent(WifiClient.Event.Connected)
        assertEquals(Status.CONNECTING, keyboard.status)
        assertTrue(old.closed)
    }

    @Test fun nothingIsSentUnlessConnected() {
        keyboard.start()
        keyboard.sendMedia(0xE9)
        assertTrue(client.sent.isEmpty())
        client.onEvent(WifiClient.Event.Connected)
        keyboard.sendMedia(0xE9)
        assertEquals(1, client.sent.count { it[0] == 3.toByte() })
    }

    @Test fun notPairedDoesNothing() {
        store.code = null
        keyboard.start()
        assertTrue(clients.isEmpty())
        assertFalse(keyboard.isPaired)
    }

    @Test fun pickAsksThePcOnceAndReturnsThePlace() {
        connected()
        val places = mutableListOf<Pair<Float, Float>?>()
        keyboard.pick { places += it }
        assertEquals(listOf<Byte>(9, 1), client.sent.last().toList())
        client.onEvent(WifiClient.Event.Picked(0.5f, 0.25f))
        client.onEvent(WifiClient.Event.Picked(0.1f, 0.1f))
        assertEquals(listOf<Pair<Float, Float>?>(0.5f to 0.25f), places)
    }

    @Test fun stoppedPickIgnoresALateTap() {
        connected()
        val places = mutableListOf<Pair<Float, Float>?>()
        keyboard.pick { places += it }
        keyboard.stopPick()
        assertEquals(listOf<Byte>(9, 0), client.sent.last().toList())
        client.onEvent(WifiClient.Event.Picked(0.5f, 0.25f))
        assertTrue(places.isEmpty())
    }

    @Test fun pickEndsWithoutAPlaceWhenTheConnectionIsGone() {
        val places = mutableListOf<Pair<Float, Float>?>()
        keyboard.pick { places += it }
        connected()
        keyboard.pick { places += it }
        lose()
        assertEquals(listOf<Pair<Float, Float>?>(null, null), places)
    }

    @Test fun delayBelongsToTheConnection() {
        connected()
        assertEquals(null, keyboard.delay)
        client.onEvent(WifiClient.Event.Delay(7))
        assertEquals(7..7, keyboard.delay)
        lose()
        assertEquals(null, keyboard.delay)
    }

    @Test fun macroStateComesFromThePc() {
        connected()
        assertEquals("asks on connecting", listOf<Byte>(11, 0), client.sent[0].toList())
        assertEquals("older receivers never answer", null, keyboard.macroRunning)
        client.onEvent(WifiClient.Event.Macro(true))
        assertEquals(true, keyboard.macroRunning)
        lose()
        assertEquals(null, keyboard.macroRunning)
    }

    @Test fun receiverSaysWhatMacrosCanDo() {
        connected()
        assertEquals(listOf<Byte>(12, 0), client.sent[1].toList())
        assertEquals(0, keyboard.macroLevel)
        client.onEvent(WifiClient.Event.MacroLevel(2))
        assertEquals(2, keyboard.macroLevel)
        lose()
        assertEquals(0, keyboard.macroLevel)
    }

    @Test fun placeOfTheMovePadGoesBeforeAMacroThatMoves() {
        connected()
        val spots = List<TouchSpot?>(TouchButtons.COUNT) { null }
        keyboard.startMacro(Macro(listOf(Macro.Group(listOf(Macro.Move(MoveDirection.UP, 500, 500))))), spots, TouchSpot.DEFAULT)
        assertEquals(listOf<Byte>(12, 11), client.sent.takeLast(2).map { it[0] })
    }

    @Test fun stoppingTheMacroSendsNoSteps() {
        connected()
        keyboard.stopMacro()
        assertEquals(listOf<Byte>(11, 0, 0), client.sent.last().toList())
    }
}
