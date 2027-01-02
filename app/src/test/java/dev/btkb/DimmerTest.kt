package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Test

class DimmerTest {
    private val timers = mutableListOf<() -> Unit>()
    private val changes = mutableListOf<Boolean>()
    private val dimmer = Dimmer({ timers += it }) { changes += it }

    private fun runTimers() = timers.toList().also { timers.clear() }.forEach { it() }

    @Test fun dimsAfterTheWait() {
        dimmer.active = true
        assertEquals(emptyList<Boolean>(), changes)
        runTimers()
        assertEquals(listOf(true), changes)
    }

    @Test fun wakingBrightensAndStartsTheWaitAgain() {
        dimmer.active = true
        val first = timers.single()
        dimmer.wake()
        first()
        assertEquals("the old wait no longer counts", emptyList<Boolean>(), changes)
        runTimers()
        dimmer.wake()
        assertEquals(listOf(true, false), changes)
        runTimers()
        assertEquals(listOf(true, false, true), changes)
    }

    @Test fun brightensWhenNoLongerActive() {
        dimmer.active = true
        runTimers()
        dimmer.active = false
        assertEquals(listOf(true, false), changes)
        dimmer.wake()
        runTimers()
        assertEquals("stays bright", listOf(true, false), changes)
    }

    /** Every measured delay draws the screen again. */
    @Test fun stayingActiveDoesNotRestartTheWait() {
        dimmer.active = true
        dimmer.active = true
        assertEquals(1, timers.size)
        runTimers()
        dimmer.active = true
        assertEquals(listOf(true), changes)
    }
}
