package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchButtonsTest {
    private val sent = mutableListOf<String>()
    private val spot = TouchSpot(0.8f, 0.9f, 0.04f)
    private val buttons = TouchButtons(
        sendKeys = { sent += "keys $it" },
        sendTap = { number, held, at -> sent += "$number $held ${at.x}" },
    )

    private fun place(vararg placed: Int) {
        buttons.spots = List(TouchButtons.COUNT) { if (it in placed) spot else null }
    }

    @Test fun placedButtonTouchesTheScreen() {
        place(2)
        buttons.press(2)
        buttons.release(2)
        assertEquals(listOf("3 true 0.8", "3 false 0.8"), sent)
    }

    @Test fun otherButtonsPressTheirKey() {
        buttons.press(0)
        buttons.press(10)
        buttons.release(0)
        buttons.release(10)
        assertEquals(listOf("keys [43]", "keys [43, 39]", "keys [39]", "keys []"), sent)
    }

    @Test fun tabComesFirstAndTenIsTheZeroKey() {
        listOf("Tab", "1", "9", "10").forEach { buttons.press(TouchButtons.LABELS.indexOf(it)) }
        assertEquals("keys [43, 30, 38, 39]", sent.last())
        assertEquals("Tab", TouchButtons.LABELS.first())
    }

    @Test fun pressingAndReleasingTwiceCountsOnce() {
        place(0)
        repeat(2) { buttons.press(0) }
        repeat(2) { buttons.release(0) }
        assertEquals(2, sent.size)
    }

    @Test fun movingAHeldButtonLiftsItWhereItWas() {
        place(0)
        buttons.press(0)
        place()
        assertEquals("1 false 0.8", sent.last())
        sent.clear()
        buttons.release(0)
        assertTrue(sent.isEmpty())
    }

    @Test fun savedSpotsSurviveDamage() {
        place(0, 10)
        assertEquals(buttons.spots, TouchButtons.parse(TouchButtons.format(buttons.spots)))
        val none = List<TouchSpot?>(TouchButtons.COUNT) { null }
        listOf(null, "", "x;y", ";;").forEach { assertEquals(it, none, TouchButtons.parse(it)) }
        assertEquals(spot, TouchButtons.parse("junk;" + spot.format())[1])
    }
}
