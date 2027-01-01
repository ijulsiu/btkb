package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadsTest {
    private val keys = mutableListOf<String>()
    private val mouse = mutableListOf<MouseReport>()
    private val held = HeldKeys { report ->
        keys += report.drop(2).filter { it != 0.toByte() }.map { LETTERS.getValue(it.toInt()) }.sorted().joinToString("")
    }
    private val move = MovePad(held.control())
    private val camera = CameraPad { mouse += it }

    @Test fun eachDirectionPressesItsKey() {
        move.touch(0f, -0.8f)
        move.touch(0.8f, 0f)
        move.touch(0f, 0.8f)
        move.touch(-0.8f, 0f)
        move.release()
        assertEquals(listOf("W", "D", "S", "A", ""), keys)
    }

    @Test fun diagonalsPressTwoKeys() {
        move.touch(0.6f, -0.6f)
        move.touch(-0.6f, 0.6f)
        assertEquals(listOf("DW", "AS"), keys)
    }

    @Test fun smallMovementsSendNothingNew() {
        move.touch(0f, -0.8f)
        move.touch(0.1f, -0.7f)
        assertEquals(listOf("W"), keys)
    }

    @Test fun middleOfThePadPressesNothing() {
        move.touch(0.05f, 0.05f)
        move.release()
        assertEquals(emptyList<String>(), keys)
    }

    @Test fun fingerBeyondThePadStillMoves() {
        move.touch(3f, 0f)
        assertEquals(listOf("D"), keys)
    }

    @Test fun anotherButtonDoesNotStopTheWalk() {
        val button = held.control()
        move.touch(0f, -0.8f)
        button(listOf(0x1E))
        button(emptyList())
        move.release()
        assertEquals(listOf("W", "1W", "W", ""), keys)
    }

    @Test fun touchingTheCameraPadHoldsRightClick() {
        camera.touch(0f, 0f)
        camera.touch(0.5f, 0f)
        camera.tick(16)
        camera.release()
        camera.release()
        assertEquals(MouseReport(2), mouse.first())
        assertEquals(MouseReport(0), mouse.last())
        assertEquals(1, mouse.count { it.buttons == 0 })
    }

    @Test fun cameraKeepsTurningWhileHeld() {
        camera.touch(1f, 0f)
        repeat(60) { camera.tick(16) }
        val first = mouse.sumOf { it.dx }
        repeat(60) { camera.tick(16) }
        assertTrue("$first", first > 300)
        assertEquals(first * 2.0, mouse.sumOf { it.dx }.toDouble(), 2.0)
        assertEquals(0, mouse.sumOf { it.dy })
    }

    @Test fun pushingFurtherTurnsFaster() {
        fun turn(push: Float): Int {
            mouse.clear()
            camera.touch(0f, -push)
            repeat(30) { camera.tick(16) }
            camera.release()
            return -mouse.sumOf { it.dy }
        }
        val gentle = turn(0.4f)
        assertTrue("$gentle", gentle > 0)
        assertTrue(turn(1f) > gentle * 2)
        assertEquals("speed has a limit", turn(1f), turn(3f))
    }

    @Test fun restingInTheMiddleHoldsTheButtonWithoutTurning() {
        camera.touch(0.05f, 0f)
        repeat(30) { camera.tick(16) }
        assertEquals(listOf(MouseReport(2)), mouse)
    }

    @Test fun turningDoesNotDependOnTheScreenRate() {
        fun turn(stepMs: Long): Int {
            mouse.clear()
            camera.touch(1f, 0f)
            repeat((960 / stepMs).toInt()) { camera.tick(stepMs) }
            camera.release()
            return mouse.sumOf { it.dx }
        }
        assertEquals(turn(16).toDouble(), turn(8).toDouble(), 2.0)
    }

    @Test fun aStalledPhoneDoesNotSpinTheCamera() {
        camera.touch(1f, 0f)
        camera.tick(5000)
        assertTrue(mouse.sumOf { it.dx } < 200)
    }

    @Test fun nothingMovesAfterRelease() {
        camera.touch(1f, 0f)
        camera.release()
        mouse.clear()
        camera.tick(16)
        assertTrue(mouse.isEmpty())
    }

    @Test fun speedSettingChangesTheTurn() {
        fun turn(speed: CameraSpeed): Int {
            mouse.clear()
            camera.speed = speed
            camera.touch(1f, 0f)
            repeat(60) { camera.tick(16) }
            camera.release()
            return mouse.sumOf { it.dx }
        }
        assertTrue(turn(CameraSpeed.SLOW) < turn(CameraSpeed.NORMAL))
        assertTrue(turn(CameraSpeed.NORMAL) < turn(CameraSpeed.FAST))
    }

    private companion object {
        val LETTERS = mapOf(0x1A to "W", 0x04 to "A", 0x16 to "S", 0x07 to "D", 0x1E to "1")
    }
}
