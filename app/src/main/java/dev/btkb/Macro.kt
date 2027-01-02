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

/** The receiver plays [groups] one after the other, [times] times. 0 repeats until stopped. */
data class Macro(val groups: List<Group> = emptyList(), val times: Int = 0) {
    /** [steps] play one after the other, [times] times, before the next group begins. */
    data class Group(val steps: List<Step>, val times: Int = 1)

    sealed interface Step {
        /** The pause after it. */
        val waitMs: Int
    }

    /** Presses [button] of [TouchButtons]. */
    data class Press(val button: Int, override val waitMs: Int) : Step

    /** Holds the move pad. */
    data class Move(val direction: MoveDirection, val holdMs: Int, override val waitMs: Int) : Step

    val steps get() = groups.flatMap { it.steps }
    val grouped get() = groups.any { it.times != 1 }

    /** What the receiver must know to play it: 1 for [Move], 2 for groups that repeat. */
    val level get() = if (grouped) 2 else if (steps.any { it is Move }) 1 else 0

    fun format() = (listOf("$times") + groups.flatMap { listOf("g${it.times}") + it.steps.map(::formatStep) }).joinToString(";")

    private fun formatStep(step: Step) = when (step) {
        is Press -> "${step.button} ${step.waitMs}"
        is Move -> "m${step.direction.ordinal} ${step.holdMs} ${step.waitMs}"
    }

    companion object {
        /** A message to the receiver has room for this many steps and groups together. */
        const val MAX_ROWS = 33
        const val MAX_TIMES = 9999
        const val MIN_WAIT = 50
        const val MAX_WAIT = 600_000
        const val DEFAULT_WAIT = 500
        const val DEFAULT_HOLD = 1000

        fun parse(saved: String?): Macro {
            val parts = saved.orEmpty().split(';')
            val times = parts.first().toIntOrNull()?.takeIf { it in 0..MAX_TIMES } ?: return Macro()
            val groups = mutableListOf<Group>()
            for (part in parts.drop(1)) {
                if (part.startsWith("g")) {
                    groups += Group(emptyList(), part.drop(1).toIntOrNull()?.takeIf { it in 1..MAX_TIMES } ?: return Macro())
                } else {
                    val step = parseStep(part) ?: return Macro()
                    val group = groups.removeLastOrNull() ?: Group(emptyList()) // none before 1.11
                    groups += group.copy(steps = group.steps + step)
                }
            }
            return Macro(groups, times)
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
