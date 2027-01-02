package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DelayTest {
    private val delay = Delay()
    private fun after(vararg ms: Int): IntRange? {
        ms.forEach(delay::add)
        return delay.range
    }

    @Test fun unknownAtFirst() = assertNull(delay.range)

    @Test fun steadyConnectionIsOneNumber() = assertEquals(6..6, after(5, 6, 7, 6, 9))

    @Test fun spikesAreShownBecauseTheyAreFelt() = assertEquals(6..140, after(5, 6, 140, 7, 6))

    @Test fun oldSpikesAreForgotten() = assertEquals(6..6, after(140, *IntArray(10) { 6 }))

    @Test fun startsOverAfterALostConnection() {
        after(5, 6)
        delay.clear()
        assertNull(delay.range)
    }
}
