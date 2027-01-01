package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyStateTest {
    private val a = 0x04
    private val b = 0x05
    private val ctrl = 0xE0
    private val shift = 0xE1
    private val win = 0xE3
    private val state = KeyState()

    /** Renders reports as "modifiers:keys" so sequences are easy to read. */
    private fun List<ByteArray>.text() = map { r -> "${r[0]}:" + r.drop(2).filter { it != 0.toByte() }.joinToString(",") }
    private fun tap(usage: Int, at: Long = 0) = state.down(usage, at).text() + state.up(usage, at + 50).text()

    @Test fun plainKeyPressesAndReleases() = assertEquals(listOf("0:4", "0:"), tap(a))

    @Test fun twoKeysCanBeHeldTogether() {
        state.down(a, 0)
        assertEquals(listOf("0:4,5"), state.down(b, 10).text())
        assertEquals(listOf("0:5"), state.up(a, 20).text())
    }

    @Test fun heldModifierAppliesToEveryKeyUntilReleased() {
        assertEquals(listOf("2:"), state.down(shift, 0).text())
        assertEquals(listOf("2:4", "2:"), tap(a, 10))
        assertEquals(listOf("2:5", "2:"), tap(b, 100))
        assertEquals(listOf("0:"), state.up(shift, 200).text())
        assertFalse(state.isLatched(shift))
    }

    @Test fun tappedModifierAppliesToTheNextKeyOnly() {
        tap(shift)
        assertTrue(state.isLatched(shift))
        assertEquals(listOf("2:", "2:4", "2:", "0:"), tap(a, 100))
        assertFalse(state.isLatched(shift))
        assertEquals(listOf("0:5", "0:"), tap(b, 200))
    }

    @Test fun tappedModifiersStack() {
        tap(ctrl)
        tap(shift, 100)
        assertEquals(listOf("3:", "3:4", "3:", "0:"), tap(a, 200))
    }

    @Test fun latchedModifierDoesNotLeakIntoAnOverlappingSecondKey() {
        tap(shift)
        state.down(a, 100)
        assertEquals(listOf("0:4", "0:4,5"), state.down(b, 120).text())
        assertEquals(listOf("0:5"), state.up(a, 140).text())
    }

    @Test fun secondTapCancelsTheLatch() {
        tap(shift)
        tap(shift, 100)
        assertFalse(state.isLatched(shift))
    }

    @Test fun longHoldDoesNotLatch() {
        state.down(ctrl, 0)
        state.up(ctrl, 1000)
        assertFalse(state.isLatched(ctrl))
    }

    @Test fun winKeyNeverLatchesSoATapOpensStart() {
        assertEquals(listOf("8:", "0:"), tap(win))
        assertFalse(state.isLatched(win))
    }

    @Test fun stickyOffDisablesLatching() {
        state.sticky = false
        tap(shift)
        assertFalse(state.isLatched(shift))
    }

    @Test fun turningStickyOffClearsAnExistingLatch() {
        tap(shift)
        state.sticky = false
        assertEquals(listOf("0:4", "0:"), tap(a, 100))
    }

    @Test fun releaseAllClearsKeysAndLatches() {
        tap(shift)
        state.down(ctrl, 100)
        state.down(a, 110)
        assertEquals(listOf("0:"), state.releaseAll().text())
        assertEquals(listOf("0:5", "0:"), tap(b, 200))
    }

    @Test fun releasingAKeyThatIsNotDownSendsNothing() = assertEquals(emptyList<String>(), state.up(a, 0).text())

    @Test fun pressingAKeyAlreadyDownSendsNothing() {
        state.down(a, 0)
        assertEquals(emptyList<String>(), state.down(a, 10).text())
    }

    @Test fun chordPressesModifiersFirstAndReleasesThemLast() =
        assertEquals(listOf("4:", "4:43", "4:", "0:"), state.chord(4, 0x2B).text())

    @Test fun chordKeepsKeysThatAreAlreadyHeld() {
        state.down(a, 0)
        assertEquals(listOf("1:4", "1:4,6", "1:4", "0:4"), state.chord(1, 0x06).text())
    }

    @Test fun shiftIsActiveWhileHeldOrLatched() {
        assertFalse(state.isShiftActive)
        state.down(shift, 0)
        assertTrue(state.isShiftActive)
        state.up(shift, 50)
        assertTrue(state.isShiftActive)
        tap(a, 100)
        assertFalse(state.isShiftActive)
    }
}
