package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TouchSwipeTest {
    private val sent = mutableListOf<TouchReport>()

    private fun swipe(size: Float = 0.3f, speed: CameraSpeed = CameraSpeed.NORMAL) =
        TouchSwipe(TouchSpot(0.7f, 0.5f, size), speed) { sent += it }

    /** How far the finger slid to the right in all, in screen heights. Jumps back to the middle do not count. */
    private fun travel() = sent.zipWithNext { a, b -> if (a.held && b.held) (b.dx - a.dx) * a.spot.size else 0f }.sum()

    @Test fun keepsSlidingForAsLongAsThePadIsHeld() {
        val pad = swipe()
        pad.touch(1f, 0f)
        repeat(60) { pad.tick(16) }
        val first = travel()
        repeat(60) { pad.tick(16) }
        assertTrue("$first", first > 0.4f)
        assertTrue("${travel()}", travel() > first * 1.8f)
    }

    @Test fun startsAgainFromTheMiddleAtTheRim() {
        val pad = swipe(size = 0.1f)
        pad.touch(1f, 0f)
        repeat(60) { pad.tick(16) }
        assertTrue(sent.all { hypot(it.dx, it.dy) <= 1f })
        val lift = sent.indexOfFirst { !it.held }
        assertTrue(lift > 0)
        assertEquals(listOf(true, 0f), sent[lift + 1].let { listOf(it.held, it.dx) })
    }

    @Test fun releaseLiftsOnce() {
        val pad = swipe()
        pad.touch(0f, -1f)
        pad.tick(16)
        pad.release()
        pad.release()
        pad.tick(16)
        assertEquals(1, sent.count { !it.held })
        assertTrue(pad.pressed.isEmpty())
    }

    @Test fun touchingTheMiddleDoesNotTapTheScreen() {
        val pad = swipe()
        pad.touch(0.05f, 0f)
        pad.tick(16)
        pad.release()
        assertTrue(sent.isEmpty())
    }

    @Test fun backInTheMiddleTheFingerRests() {
        val pad = swipe()
        pad.touch(1f, 0f)
        pad.tick(16)
        pad.touch(0f, 0f)
        sent.clear()
        repeat(10) { pad.tick(16) }
        assertTrue(sent.isEmpty())
    }

    @Test fun speedSettingChangesTheSwipe() {
        fun turn(speed: CameraSpeed): Float {
            sent.clear()
            val pad = swipe(speed = speed)
            pad.touch(1f, 0f)
            repeat(10) { pad.tick(16) }
            return travel()
        }
        assertTrue(turn(CameraSpeed.SLOW) < turn(CameraSpeed.NORMAL))
        assertTrue(turn(CameraSpeed.NORMAL) < turn(CameraSpeed.FAST))
    }
}
