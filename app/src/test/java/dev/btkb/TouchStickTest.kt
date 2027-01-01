package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TouchStickTest {
    private val spot = TouchSpot(0.2f, 0.7f, 0.1f)
    private val sent = mutableListOf<TouchReport>()
    private val stick = TouchStick(spot) { sent += it }

    @Test fun pushingAnArmDragsAllTheWay() {
        stick.touch(0.7f, 0f)
        stick.touch(0f, -0.7f)
        stick.release()
        assertEquals(
            listOf(TouchReport(spot, true, 1f, 0f), TouchReport(spot, true, 0f, -1f), TouchReport(spot, false, 0f, 0f)),
            sent,
        )
    }

    @Test fun anyAngleWorksAndNeverLeavesTheCircle() {
        stick.touch(2f, 1f)
        val report = sent.single()
        assertEquals(1f, hypot(report.dx, report.dy), 0.001f)
        assertEquals(2f, report.dx / report.dy, 0.001f)
    }

    @Test fun gentlePushDragsLess() {
        stick.touch(0.3f, 0f)
        assertEquals(0.5f, sent.single().dx, 0.01f)
    }

    @Test fun middleTouchesNothing() {
        stick.touch(0.05f, 0f)
        stick.release()
        assertTrue(sent.isEmpty())
    }

    @Test fun backToTheMiddleLiftsTheTouch() {
        stick.touch(0.7f, 0f)
        stick.touch(0f, 0f)
        stick.release()
        assertEquals(listOf(true, false), sent.map { it.held })
    }

    @Test fun sameDirectionIsSentOnce() {
        repeat(3) { stick.touch(0.9f, 0f) }
        assertEquals(1, sent.size)
    }

    @Test fun litArmsFollowTheThumb() {
        stick.touch(0.6f, -0.6f)
        assertEquals(setOf(Direction.UP, Direction.RIGHT), stick.pressed)
        stick.release()
        assertTrue(stick.pressed.isEmpty())
    }

    @Test fun savedSpotSurvivesDamage() {
        assertEquals(spot, TouchSpot.parse(spot.format()))
        listOf(null, "", "1,2", "a,b,c", "0.5,2,0.1", "NaN,0.5,0.1", "0.5,0.5,0").forEach {
            assertEquals(it, TouchSpot.DEFAULT, TouchSpot.parse(it))
        }
    }
}
