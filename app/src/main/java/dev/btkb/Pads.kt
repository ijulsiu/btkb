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

    /** Called once per drawn frame while the pad is held. */
    fun tick(elapsedMs: Long) = Unit
}

/** Joins the keys held on several controls, because each report lists all of them. */
class HeldKeys(private val send: (ByteArray) -> Unit) {
    private val held = mutableMapOf<Any, List<Int>>()

    /** Returns where one control reports its held keys. */
    fun control(): (List<Int>) -> Unit {
        val own = Any()
        return { keys ->
            held[own] = keys
            send(HidReport.build(0, held.values.flatten()))
        }
    }
}

/** Walks with W, A, S and D. Diagonals press two keys. */
class MovePad(private val send: (List<Int>) -> Unit) : DirectionPad {
    override var pressed = emptySet<Direction>()
        private set

    override fun touch(x: Float, y: Float) = press(Direction.at(x, y))

    override fun release() = press(emptySet())

    private fun press(directions: Set<Direction>) {
        if (directions == pressed) return
        pressed = directions
        send(directions.map { it.key })
    }
}

/** Top speed in mouse steps per second. Games turn these into very different angles. */
enum class CameraSpeed(val stepsPerSecond: Int) {
    SLOW(450), NORMAL(900), FAST(1800);

    /** The same for a finger on the screen, in screen heights. */
    val screensPerSecond get() = stepsPerSecond / 1500f
}

/** How hard a camera pad is pushed, from 0 to 1. Gentle pushes turn much slower, for aiming. */
fun cameraPush(x: Float, y: Float): Float {
    val length = hypot(x, y)
    if (length <= CAMERA_DEAD_ZONE) return 0f
    val push = ((length - CAMERA_DEAD_ZONE) / (1 - CAMERA_DEAD_ZONE)).coerceAtMost(1f)
    return CAMERA_GENTLEST + (1 - CAMERA_GENTLEST) * push * push
}

private const val CAMERA_DEAD_ZONE = 0.2f
private const val CAMERA_GENTLEST = 0.1f

/** After a stall, turn as if little time had passed instead of spinning round. */
const val LONGEST_FRAME_MS = 50L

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

    override fun tick(elapsedMs: Long) {
        val push = cameraPush(x, y)
        if (!held || push == 0f) return
        val length = hypot(x, y)
        val steps = speed.stepsPerSecond * push * elapsedMs.coerceIn(0, LONGEST_FRAME_MS) / 1000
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
    }
}
