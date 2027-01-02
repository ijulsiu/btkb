package dev.btkb

/** Eighths of a turn, clockwise, in the order the receiver counts them. */
enum class MoveDirection(val label: Int) {
    UP(R.string.move_up),
    UP_RIGHT(R.string.move_up_right),
    RIGHT(R.string.move_right),
    DOWN_RIGHT(R.string.move_down_right),
    DOWN(R.string.move_down),
    DOWN_LEFT(R.string.move_down_left),
    LEFT(R.string.move_left),
    UP_LEFT(R.string.move_up_left),
}

/** A queue that the receiver plays one step after the other, [times] times. 0 repeats until stopped. */
data class Macro(val steps: List<Step> = emptyList(), val times: Int = 0) {
    sealed interface Step {
        /** The pause after it. */
        val waitMs: Int
    }

    /** Presses [button] of [TouchButtons]. */
    data class Press(val button: Int, override val waitMs: Int) : Step

    /** Holds the move pad. */
    data class Move(val direction: MoveDirection, val holdMs: Int, override val waitMs: Int) : Step

    /** Receivers before 1.10 cannot play these. */
    val moves get() = steps.any { it is Move }

    fun format() = (listOf("$times") + steps.map {
        when (it) {
            is Press -> "${it.button} ${it.waitMs}"
            is Move -> "m${it.direction.ordinal} ${it.holdMs} ${it.waitMs}"
        }
    }).joinToString(";")

    companion object {
        /** A message to the receiver has room for this many. */
        const val MAX_STEPS = 30
        const val MAX_TIMES = 9999
        const val MIN_WAIT = 50
        const val MAX_WAIT = 600_000
        const val DEFAULT_WAIT = 500
        const val DEFAULT_HOLD = 1000

        fun parse(saved: String?): Macro {
            val parts = saved.orEmpty().split(';')
            val times = parts.first().toIntOrNull()?.takeIf { it in 0..MAX_TIMES } ?: return Macro()
            val steps = parts.drop(1).map { parseStep(it) ?: return Macro() }
            return Macro(steps, times)
        }

        private fun parseStep(saved: String): Step? {
            val numbers = saved.removePrefix("m").split(' ').map { it.toIntOrNull() ?: return null }
            if (numbers.drop(1).any { it !in MIN_WAIT..MAX_WAIT }) return null
            return if (saved.startsWith("m")) {
                if (numbers.size == 3) MoveDirection.entries.getOrNull(numbers[0])?.let { Move(it, numbers[1], numbers[2]) } else null
            } else {
                if (numbers.size == 2 && numbers[0] in 0 until TouchButtons.COUNT) Press(numbers[0], numbers[1]) else null
            }
        }

        /** The milliseconds in [typed] seconds, or null when it is no number. */
        fun parseWait(typed: String): Int? =
            typed.replace(',', '.').toDoubleOrNull()?.let { (it * 1000).coerceIn(MIN_WAIT.toDouble(), MAX_WAIT.toDouble()).toInt() }

        fun formatWait(ms: Int): String = ms.toBigDecimal().movePointLeft(3).stripTrailingZeros().toPlainString()
    }
}
