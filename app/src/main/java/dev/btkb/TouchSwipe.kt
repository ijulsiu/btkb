package dev.btkb

import kotlin.math.hypot

/**
 * Turns the camera by sliding a finger over the PC's screen for as long as the pad is held.
 * At the rim of [spot] the finger lifts and starts again from the middle.
 */
class TouchSwipe(private val spot: TouchSpot, private val speed: CameraSpeed, private val send: (TouchReport) -> Unit) :
    DirectionPad {
    override var pressed = emptySet<Direction>()
        private set
    private var x = 0f
    private var y = 0f
    private var held = false
    private var slidX = 0f
    private var slidY = 0f

    override fun touch(x: Float, y: Float) {
        this.x = x
        this.y = y
        pressed = Direction.at(x, y)
        if (!held && pressed.isNotEmpty()) land()
    }

    override fun tick(elapsedMs: Long) {
        val push = cameraPush(x, y)
        if (!held || push == 0f) return
        val length = hypot(x, y)
        val slide = speed.screensPerSecond * push * elapsedMs.coerceIn(0, LONGEST_FRAME_MS) / 1000 / spot.size
        val nextX = slidX + x / length * slide
        val nextY = slidY + y / length * slide
        if (hypot(nextX, nextY) > 1) {
            lift()
            land()
        } else {
            slidX = nextX
            slidY = nextY
            report()
        }
    }

    override fun release() {
        pressed = emptySet()
        if (held) lift()
    }

    private fun land() {
        held = true
        slidX = 0f
        slidY = 0f
        report()
    }

    private fun lift() {
        held = false
        report()
    }

    private fun report() = send(TouchReport(spot, held, slidX, slidY))
}
