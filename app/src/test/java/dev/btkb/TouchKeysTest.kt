package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchKeysTest {
    private val sent = mutableListOf<String>()
    private val touch = TouchKeys(KeyState()) { r ->
        sent += "${r[0]}:" + r.drop(2).filter { it != 0.toByte() }.joinToString(",")
    }

    private fun key(label: String) = KeyLayout.rows.flatten().first { it.label == label }
    private fun tap(label: String) {
        touch.down(0, key(label), 0)
        touch.up(0, 50)
    }

    @Test fun tapSendsPressThenRelease() {
        tap("Q")
        assertEquals(listOf("0:20", "0:"), sent)
    }

    @Test fun twoFingersHoldShiftAndLetter() {
        touch.down(0, key("Shift"), 0)
        touch.down(1, key("A"), 10)
        touch.up(1, 20)
        touch.up(0, 30)
        assertEquals(listOf("2:", "2:4", "2:", "0:"), sent)
    }

    @Test fun keyStaysDownUntilTheLastFingerOnItLifts() {
        touch.down(0, key("A"), 0)
        touch.down(1, key("A"), 10)
        touch.up(0, 20)
        assertTrue(touch.isPressed(key("A")))
        assertEquals(listOf("0:4"), sent)
        touch.up(1, 30)
        assertFalse(touch.isPressed(key("A")))
        assertEquals(listOf("0:4", "0:"), sent)
    }

    @Test fun fnSwitchesTheLayerWithoutSendingAnything() {
        tap("Fn")
        assertEquals(emptyList<String>(), sent)
        assertTrue(touch.fn)
        tap("←")
        assertEquals(listOf("0:74", "0:"), sent)
    }

    @Test fun fnTappedAgainReturnsToArrows() {
        tap("Fn")
        tap("Fn")
        tap("←")
        assertEquals(listOf("0:80", "0:"), sent)
    }

    @Test fun keysWithoutAnFnMeaningStillWorkWhileFnIsOn() {
        tap("Fn")
        tap("A")
        assertEquals(listOf("0:4", "0:"), sent)
    }

    @Test fun keyHeldWhileFnTogglesReleasesTheSameUsage() {
        touch.down(0, key("←"), 0)
        touch.down(1, key("Fn"), 10)
        touch.up(1, 20)
        touch.up(0, 30)
        assertEquals(listOf("0:80", "0:"), sent)
    }

    @Test fun releaseAllLetsGoOfEverythingAndIgnoresTheLateFingerLift() {
        touch.down(0, key("Q"), 0)
        touch.releaseAll()
        touch.up(0, 10)
        assertEquals(listOf("0:20", "0:"), sent)
    }

    @Test fun releaseAllWithNothingPressedSendsNothing() {
        touch.releaseAll()
        assertEquals(emptyList<String>(), sent)
    }

    @Test fun releaseAllClearsALatchedModifier() {
        tap("Shift")
        touch.releaseAll()
        sent.clear()
        tap("A")
        assertEquals(listOf("0:4", "0:"), sent)
    }

    @Test fun slidingOntoAnotherKeySwitchesToIt() {
        touch.down(0, key("W"), 0)
        touch.slide(0, key("W"), 5)
        touch.slide(0, key("D"), 10)
        touch.up(0, 20)
        assertEquals(listOf("0:26", "0:", "0:7", "0:"), sent)
    }

    @Test fun slidingAFingerThatIsNotDownDoesNothing() {
        touch.slide(0, key("W"), 5)
        assertEquals(emptyList<String>(), sent)
    }

    @Test fun gapsBetweenKeyGroupsSendNothing() {
        touch.down(0, Key("", 0), 0)
        touch.up(0, 10)
        assertEquals(emptyList<String>(), sent)
    }
}
