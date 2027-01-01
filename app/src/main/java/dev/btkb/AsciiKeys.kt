package dev.btkb

/** Types characters as key presses, for Bluetooth, which has no way to send text. */
object AsciiKeys {
    data class Stroke(val modifiers: Int, val usage: Int)

    private const val SHIFT = 2
    private const val LAST_CHARACTER_USAGE = 0x38

    private val strokes: Map<Char, Stroke> = buildMap {
        put(' ', Stroke(0, 0x2C))
        put('\n', Stroke(0, 0x28))
        put('\t', Stroke(0, 0x2B))
        for (key in KeyLayout.rows.flatten()) {
            if (key.label.length != 1 || key.usage > LAST_CHARACTER_USAGE) continue
            put(key.label[0].lowercaseChar(), Stroke(0, key.usage))
            put((key.shiftLabel ?: key.label)[0], Stroke(SHIFT, key.usage))
        }
    }

    /** Null when a US keyboard has no such character. */
    fun stroke(char: Char): Stroke? = strokes[char]
}
