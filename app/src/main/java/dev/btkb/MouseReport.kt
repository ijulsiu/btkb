package dev.btkb

/**
 * [buttons] has one bit each for left, right and middle. Movement is relative.
 * [wheel] and [hwheel] count 1/120 notch: up and right are positive.
 */
data class MouseReport(val buttons: Int, val dx: Int = 0, val dy: Int = 0, val wheel: Int = 0, val hwheel: Int = 0)

/** Turns fine scrolling into whole notches and keeps what is left for the next call. */
class WheelSteps {
    private var rest = 0

    fun add(units: Int): Int {
        rest += units
        val steps = rest / UNITS_PER_NOTCH
        rest -= steps * UNITS_PER_NOTCH
        return steps
    }

    private companion object {
        const val UNITS_PER_NOTCH = 120
    }
}
