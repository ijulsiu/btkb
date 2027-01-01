package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookTest {
    private fun look(
        character: Boolean = true,
        home: Boolean = false,
        connected: Boolean = true,
        pressed: Boolean = false,
        locked: Boolean = false,
    ) = Look.key(character, home, connected, pressed, locked)

    @Test fun lettersAreFilledAndOtherKeysAreOutlined() {
        assertEquals(KeyLook(Look.BASE, null, Look.TEXT, Look.SMALL), look())
        assertEquals(KeyLook(null, Look.LINE, Look.TEXT, Look.SMALL), look(character = false))
    }

    @Test fun homeKeysAreLighterWithAReadableSecondSymbol() =
        assertEquals(KeyLook(Look.HOME, null, Look.TEXT, Look.TEXT), look(home = true))

    @Test fun pressedKeysInvert() {
        val inverted = KeyLook(Look.TEXT, null, Look.INK, Look.INK)
        assertEquals(inverted, look(pressed = true))
        assertEquals(inverted, look(character = false, pressed = true))
        assertEquals("a press must show without a PC too", inverted, look(connected = false, pressed = true))
    }

    @Test fun lockedKeysUseTheAccentEvenWhileHeld() {
        assertEquals(Look.ACCENT, look(character = false, locked = true).fill)
        assertEquals(Look.ACCENT, look(character = false, locked = true, pressed = true).fill)
        assertEquals(Look.INK, look(character = false, locked = true).text)
    }

    @Test fun everythingDimsWithoutAPc() {
        assertEquals(KeyLook(Look.OFF, null, Look.DIM, Look.DIM), look(connected = false))
        assertEquals(look(connected = false), look(home = true, connected = false))
        val outlined = look(character = false, connected = false)
        assertNull(outlined.fill)
        assertNotEquals(Look.LINE, outlined.line)
    }
}
