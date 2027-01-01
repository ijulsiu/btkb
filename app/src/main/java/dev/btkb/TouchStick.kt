package dev.btkb

import kotlin.math.hypot

/**
 * A joystick on the PC's screen. [x] and [y] are its middle, from 0 to 1 across the screen.
 * [size] is how far to drag, in screen heights.
 */
data class TouchSpot(val x: Float, val y: Float, val size: Float) {
    fun format() = "$x,$y,$size"

    companion object {
        /** Where most games put it: bottom left. */
        val DEFAULT = TouchSpot(0.15f, 0.72f, 0.12f)

        /** Right of the middle, where most games let a finger turn the camera. */
        val CAMERA = TouchSpot(0.7f, 0.45f, 0.3f)
        const val MIN_SIZE = 0.03f
        const val MAX_SIZE = 0.4f

        fun parseOrNull(saved: String?): TouchSpot? {
            val (x, y, size) = saved.orEmpty().split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 } ?: return null
            return if (x in 0f..1f && y in 0f..1f && size in MIN_SIZE..MAX_SIZE) TouchSpot(x, y, size) else null
        }

        fun parse(saved: String?) = parseOrNull(saved) ?: DEFAULT
    }
}

/** [dx] and [dy] say how far the touch is dragged: 1 is the spot's whole size. */
data class TouchReport(val spot: TouchSpot, val held: Boolean, val dx: Float, val dy: Float)

/** Walks by dragging a touch on the PC's screen, for games with a joystick there. */
class TouchStick(private val spot: TouchSpot, private val send: (TouchReport) -> Unit) : DirectionPad {
    override var pressed = emptySet<Direction>()
        private set
    private val lifted = TouchReport(spot, held = false, dx = 0f, dy = 0f)
    private var last = lifted

    override fun touch(x: Float, y: Float) {
        pressed = Direction.at(x, y)
        if (pressed.isEmpty()) {
            report(lifted)
            return
        }
        val length = hypot(x, y)
        val push = (length / FULL_PUSH).coerceAtMost(1f) / length
        report(TouchReport(spot, held = true, dx = x * push, dy = y * push))
    }

    override fun release() {
        pressed = emptySet()
        report(lifted)
    }

    private fun report(next: TouchReport) {
        if (next == last) return
        last = next
        send(next)
    }

    private companion object {
        /** A thumb on an arrow already means full speed. */
        const val FULL_PUSH = 0.6f
    }
}
