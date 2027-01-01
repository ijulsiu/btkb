package dev.btkb

import kotlin.math.abs
import kotlin.math.hypot

enum class Direction(val dx: Int, val dy: Int, val key: Int) {
    UP(0, -1, 0x1A), // W
    LEFT(-1, 0, 0x04), // A
    DOWN(0, 1, 0x16), // S
    RIGHT(1, 0, 0x07); // D

    companion object {
        private const val DEAD_ZONE = 0.2f

        /** sin(22.5°), which gives straight and diagonal directions equal room. */
        private const val SHARE = 0.38f

        /** [x] and [y] are 0 in the middle of the pad and 1 at its rim. Right and down are positive. */
        fun at(x: Float, y: Float): Set<Direction> {
            val length = hypot(x, y)
            if (length < DEAD_ZONE) return emptySet()
            return entries.filterTo(mutableSetOf()) { (x * it.dx + y * it.dy) / length > SHARE }
        }
    }
}

/** Takes the thumb's place on a pad, in the units of [Direction.at]. */
interface DirectionPad {
    val pressed: Set<Direction>
    fun touch(x: Float, y: Float)
    fun release()
}

/** Walks with W, A, S and D. Diagonals press two keys. */
class MovePad(private val send: (ByteArray) -> Unit) : DirectionPad {
    override var pressed = emptySet<Direction>()
        private set

    override fun touch(x: Float, y: Float) = press(Direction.at(x, y))

    override fun release() = press(emptySet())

    private fun press(directions: Set<Direction>) {
        if (directions == pressed) return
        pressed = directions
        send(HidReport.build(0, directions.map { it.key }))
    }
}

/** Top speed in mouse steps per second. Games turn these into very different angles. */
enum class CameraSpeed(val stepsPerSecond: Int) { SLOW(450), NORMAL(900), FAST(1800) }

/** Holds the right mouse button while touched, and keeps moving the mouse towards the finger. */
class CameraPad(private val emit: (MouseReport) -> Unit) : DirectionPad {
    var speed = CameraSpeed.NORMAL
    var held = false
        private set
    override var pressed = emptySet<Direction>()
        private set

    private var x = 0f
    private var y = 0f
    private var restX = 0f
    private var restY = 0f

    override fun touch(x: Float, y: Float) {
        this.x = x
        this.y = y
        pressed = Direction.at(x, y)
        if (held) return
        held = true
        restX = 0f
        restY = 0f
        emit(MouseReport(RIGHT_BUTTON))
    }

    /** Call once per drawn frame while the pad is held. */
    fun tick(elapsedMs: Long) {
        val length = hypot(x, y)
        if (!held || length <= DEAD_ZONE) return
        val push = ((length - DEAD_ZONE) / (1 - DEAD_ZONE)).coerceAtMost(1f)
        val steps = speed.stepsPerSecond * (GENTLEST + (1 - GENTLEST) * push * push) *
            elapsedMs.coerceIn(0, LONGEST_FRAME_MS) / 1000
        restX += x / length * steps
        restY += y / length * steps
        val dx = restX.toInt()
        val dy = restY.toInt()
        restX -= dx
        restY -= dy
        if (abs(dx) + abs(dy) > 0) emit(MouseReport(RIGHT_BUTTON, dx, dy))
    }

    override fun release() {
        pressed = emptySet()
        if (!held) return
        held = false
        emit(MouseReport(0))
    }

    private companion object {
        const val RIGHT_BUTTON = 2
        const val DEAD_ZONE = 0.2f
        const val GENTLEST = 0.1f

        /** After a stall, turn as if little time had passed instead of spinning round. */
        const val LONGEST_FRAME_MS = 50L
    }
}
