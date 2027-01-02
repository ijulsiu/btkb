package dev.btkb

/** A queue of buttons that the receiver presses one after the other, [times] times. 0 repeats until stopped. */
data class Macro(val steps: List<Step> = emptyList(), val times: Int = 0) {
    /** Presses [button] of [TouchButtons], then waits. */
    data class Step(val button: Int, val waitMs: Int)

    fun format() = (listOf("$times") + steps.map { "${it.button} ${it.waitMs}" }).joinToString(";")

    companion object {
        /** A message to the receiver has room for this many. */
        const val MAX_STEPS = 30
        const val MAX_TIMES = 9999
        const val MIN_WAIT = 50
        const val MAX_WAIT = 600_000
        const val DEFAULT_WAIT = 500

        fun parse(saved: String?): Macro {
            val parts = saved.orEmpty().split(';')
            val times = parts.first().toIntOrNull()?.takeIf { it in 0..MAX_TIMES } ?: return Macro()
            val steps = parts.drop(1).map { part ->
                val numbers = part.split(' ').map { it.toIntOrNull() ?: return Macro() }
                if (numbers.size != 2 || numbers[0] !in 0 until TouchButtons.COUNT || numbers[1] !in MIN_WAIT..MAX_WAIT) return Macro()
                Step(numbers[0], numbers[1])
            }
            return Macro(steps, times)
        }

        /** The milliseconds in [typed] seconds, or null when it is no number. */
        fun parseWait(typed: String): Int? =
            typed.replace(',', '.').toDoubleOrNull()?.let { (it * 1000).coerceIn(MIN_WAIT.toDouble(), MAX_WAIT.toDouble()).toInt() }

        fun formatWait(ms: Int): String = ms.toBigDecimal().movePointLeft(3).stripTrailingZeros().toPlainString()
    }
}
