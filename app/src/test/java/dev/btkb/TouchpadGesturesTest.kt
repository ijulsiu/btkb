package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchpadGesturesTest {
    private val sent = mutableListOf<MouseReport>()
    private val timers = mutableListOf<() -> Unit>()
    private val pad = TouchpadGestures(emit = { sent += it }, schedule = { _, action -> timers += action })

    private fun buttons() = sent.map { it.buttons }
    private fun runTimers() = timers.toList().also { timers.clear() }.forEach { it() }
    private fun tap(finger: Int, at: Long) {
        pad.down(finger, 100f, 100f, at)
        pad.up(finger, at + 60)
    }

    @Test fun draggingMovesThePointer() {
        pad.down(0, 100f, 100f, 0)
        pad.move(mapOf(0 to (120f to 100f)), 20)
        pad.move(mapOf(0 to (140f to 90f)), 40)
        pad.up(0, 500)
        assertTrue(sent.sumOf { it.dx } > 0)
        assertTrue(sent.sumOf { it.dy } < 0)
        assertTrue(sent.all { it.buttons == 0 && it.wheel == 0 })
    }

    @Test fun slowMovementIsNotLostToRounding() {
        pad.down(0, 0f, 0f, 0)
        for (i in 1..200) pad.move(mapOf(0 to (i * 0.2f to 0f)), i * 16L)
        assertTrue("moved ${sent.sumOf { it.dx }}", sent.sumOf { it.dx } in 25..80)
    }

    @Test fun fastMovementGoesFurther() {
        fun distance(stepMs: Long): Int {
            sent.clear()
            pad.down(0, 0f, 0f, 0)
            for (i in 1..10) pad.move(mapOf(0 to (i * 20f to 0f)), i * stepMs)
            pad.up(0, 9000)
            return sent.sumOf { it.dx }
        }
        assertTrue(distance(8) > distance(100) * 3 / 2)
    }

    @Test fun tapClicksLeft() {
        tap(0, 0)
        assertEquals(listOf(1), buttons())
        runTimers()
        assertEquals(listOf(1, 0), buttons())
    }

    @Test fun twoTapsDoubleClick() {
        tap(0, 0)
        tap(0, 120)
        runTimers()
        assertEquals(listOf(1, 0, 1, 0), buttons())
    }

    @Test fun tapThenDragHoldsTheButton() {
        tap(0, 0)
        pad.down(0, 100f, 100f, 120)
        runTimers()
        pad.move(mapOf(0 to (150f to 100f)), 160)
        pad.up(0, 400)
        assertEquals(1, sent.first().buttons)
        assertTrue(sent.any { it.dx > 0 })
        assertTrue(sent.filter { it.dx > 0 }.all { it.buttons == 1 })
        assertEquals(0, sent.last().buttons)
        assertEquals(2, buttons().zipWithNext().count { (x, y) -> x != y } + 1)
    }

    @Test fun twoFingerTapClicksRight() {
        pad.down(0, 100f, 100f, 0)
        pad.down(1, 200f, 100f, 10)
        pad.up(0, 60)
        pad.up(1, 70)
        assertEquals(listOf(2, 0), buttons())
    }

    @Test fun twoFingerDragScrollsWithTheContent() {
        pad.down(0, 100f, 100f, 0)
        pad.down(1, 200f, 100f, 10)
        pad.move(mapOf(0 to (100f to 140f), 1 to (200f to 140f)), 30)
        pad.move(mapOf(0 to (100f to 160f), 1 to (200f to 160f)), 50)
        assertTrue(sent.sumOf { it.wheel } > 0)
        assertTrue(sent.all { it.dx == 0 && it.dy == 0 && it.buttons == 0 })
    }

    @Test fun fingerLeftAfterScrollingDoesNotMoveThePointer() {
        pad.down(0, 100f, 100f, 0)
        pad.down(1, 200f, 100f, 10)
        pad.move(mapOf(0 to (100f to 140f), 1 to (200f to 140f)), 30)
        pad.up(1, 40)
        sent.clear()
        pad.move(mapOf(0 to (300f to 300f)), 60)
        pad.up(0, 90)
        assertTrue(sent.toString(), sent.isEmpty())
    }

    @Test fun longPressIsNotAClick() {
        pad.down(0, 100f, 100f, 0)
        pad.up(0, 800)
        assertEquals(emptyList<MouseReport>(), sent)
    }

    @Test fun buttonBarHoldsWhileAnotherFingerMoves() {
        pad.button(0, true)
        pad.down(0, 100f, 100f, 10)
        pad.move(mapOf(0 to (150f to 100f)), 30)
        pad.button(0, false)
        assertTrue(sent.filter { it.dx > 0 }.all { it.buttons == 1 })
        assertEquals(0, sent.last().buttons)
    }

    @Test fun cancelReleasesEverything() {
        pad.button(1, true)
        tap(0, 0)
        pad.cancel()
        assertEquals(0, sent.last().buttons)
        sent.clear()
        runTimers()
        pad.cancel()
        assertTrue(sent.isEmpty())
    }
}
