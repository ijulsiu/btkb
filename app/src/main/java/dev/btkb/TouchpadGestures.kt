package dev.btkb

import kotlin.math.hypot

/**
 * Turns finger positions, in dp, into mouse reports.
 *
 * One finger moves the pointer and a tap clicks. Tap and then drag holds the left button.
 * Two fingers scroll, and a two-finger tap clicks right. Three fingers click the middle button.
 */
class TouchpadGestures(
    private val emit: (MouseReport) -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit,
) {
    private var fingers = mapOf<Int, Pair<Float, Float>>()
    private var mostFingers = 0
    private var downAt = 0L
    private var lastMoveAt = 0L
    private var travelled = 0f

    /** Buttons held by the button bar, and the left button held by a tap or a drag. */
    private var barButtons = 0
    private var tapHeld = false
    private var dragging = false
    private var sentButtons = 0

    /** Changes whenever a pending tap release must no longer happen. */
    private var tapToken = 0

    private var restX = 0f
    private var restY = 0f

    fun down(finger: Int, x: Float, y: Float, timeMs: Long) {
        if (fingers.isEmpty()) {
            mostFingers = 0
            travelled = 0f
            downAt = timeMs
            lastMoveAt = timeMs
            restX = 0f
            restY = 0f
            tapToken++
            dragging = tapHeld
        }
        fingers = fingers + (finger to (x to y))
        mostFingers = maxOf(mostFingers, fingers.size)
    }

    fun move(positions: Map<Int, Pair<Float, Float>>, timeMs: Long) {
        val moved = fingers.keys.filter { it in positions }
        if (moved.isEmpty()) return
        var dx = moved.map { positions.getValue(it).first - fingers.getValue(it).first }.average().toFloat()
        var dy = moved.map { positions.getValue(it).second - fingers.getValue(it).second }.average().toFloat()
        fingers = fingers + positions.filterKeys { it in fingers }
        val step = hypot(dx, dy)
        if (step == 0f) return
        val before = travelled
        travelled += step
        val elapsed = (timeMs - lastMoveAt).coerceAtLeast(1)
        lastMoveAt = timeMs
        if (travelled <= TAP_SLOP) return
        if (before < TAP_SLOP) {
            // Skip the wobble of a tap, so that a drag starts without a jump.
            val useful = (travelled - TAP_SLOP) / step
            dx *= useful
            dy *= useful
        }
        when {
            mostFingers == 1 || dragging -> movePointer(dx, dy, step / elapsed)
            fingers.size >= 2 -> scroll(dx, dy)
        }
    }

    fun up(finger: Int, timeMs: Long) {
        if (finger !in fingers) return
        fingers = fingers - finger
        if (fingers.isNotEmpty()) return
        val tapped = travelled <= TAP_SLOP && timeMs - downAt <= TAP_MS
        if (dragging) {
            dragging = false
            tapHeld = false
            sendButtons()
            if (tapped) click(LEFT)
        } else if (tapped) {
            when (mostFingers) {
                1 -> holdTap()
                2 -> click(RIGHT)
                3 -> click(MIDDLE)
            }
        }
    }

    /** A button of the bar below the pad: 0 left, 1 right, 2 middle. */
    fun button(index: Int, down: Boolean) {
        val bit = 1 shl index
        barButtons = if (down) barButtons or bit else barButtons and bit.inv()
        sendButtons()
    }

    fun cancel() {
        fingers = emptyMap()
        barButtons = 0
        tapHeld = false
        dragging = false
        tapToken++
        sendButtons()
    }

    /** Presses at once and releases a little later, unless the next touch turns this into a drag. */
    private fun holdTap() {
        tapHeld = true
        sendButtons()
        val token = ++tapToken
        schedule(DRAG_WAIT_MS) {
            if (token == tapToken) {
                tapHeld = false
                sendButtons()
            }
        }
    }

    private fun click(button: Int) {
        emit(MouseReport(buttons() or button))
        emit(MouseReport(buttons()))
    }

    private fun movePointer(dx: Float, dy: Float, speed: Float) {
        val gain = (1f + speed * SPEED_GAIN).coerceAtMost(MAX_GAIN)
        send(dx * gain, dy * gain) { x, y -> MouseReport(buttons(), dx = x, dy = y) }
    }

    /** Content follows the fingers, as on the phone itself. */
    private fun scroll(dx: Float, dy: Float) =
        send(-dx * SCROLL_UNITS, dy * SCROLL_UNITS) { x, y -> MouseReport(buttons(), wheel = y, hwheel = x) }

    private fun send(x: Float, y: Float, report: (Int, Int) -> MouseReport) {
        restX += x
        restY += y
        val wholeX = restX.toInt()
        val wholeY = restY.toInt()
        restX -= wholeX
        restY -= wholeY
        if (wholeX != 0 || wholeY != 0) emit(report(wholeX, wholeY))
    }

    private fun buttons() = barButtons or if (tapHeld) LEFT else 0

    private fun sendButtons() {
        if (buttons() == sentButtons) return
        sentButtons = buttons()
        emit(MouseReport(sentButtons))
    }

    private companion object {
        const val LEFT = 1
        const val RIGHT = 2
        const val MIDDLE = 4
        const val TAP_SLOP = 6f
        const val TAP_MS = 250L
        const val DRAG_WAIT_MS = 180L
        const val SPEED_GAIN = 1.5f
        const val MAX_GAIN = 4f
        const val SCROLL_UNITS = 4f // one notch per 30 dp
    }
}
