package dev.btkb

/** [usage] is a USB HID keyboard usage code, or [KeyLayout.FN] for the local layer switch. */
data class Key(
    val label: String,
    val usage: Int,
    val width: Float = 1f,
    val fnLabel: String? = null,
    val fnUsage: Int? = null,
)

/** US ANSI layout. HID sends key positions, so Windows must use a US layout for labels to match. */
object KeyLayout {
    const val UNITS = 15f
    const val FN = -1

    val rows: List<List<Key>> = listOf(
        listOf(Key("Esc", 0x29, 1.5f)) +
            (1..12).map { Key("F$it", 0x39 + it) } +
            Key("Del", 0x4C, 1.5f, "Ins", 0x49),
        listOf(Key("`", 0x35)) +
            "1234567890".mapIndexed { i, c -> Key(c.toString(), 0x1E + i) } +
            listOf(Key("-", 0x2D), Key("=", 0x2E), Key("Bksp", 0x2A, 2f)),
        listOf(Key("Tab", 0x2B, 1.5f)) +
            letters("QWERTYUIOP") +
            listOf(Key("[", 0x2F), Key("]", 0x30), Key("\\", 0x31, 1.5f)),
        listOf(Key("Caps", 0x39, 1.75f)) +
            letters("ASDFGHJKL") +
            listOf(Key(";", 0x33), Key("'", 0x34), Key("Enter", 0x28, 2.25f)),
        listOf(Key("Shift", 0xE1, 2f)) +
            letters("ZXCVBNM") +
            listOf(
                Key(",", 0x36), Key(".", 0x37), Key("/", 0x38), Key("Shift", 0xE5),
                Key("↑", 0x52, 1f, "PgUp", 0x4B), Key("PrtSc", 0x46, 1f, "Menu", 0x65),
            ),
        listOf(
            Key("Ctrl", 0xE0, 1.5f), Key("Win", 0xE3, 1.25f), Key("Alt", 0xE2, 1.25f),
            Key("Space", 0x2C, 5.5f), Key("AltGr", 0xE6, 1.25f), Key("Fn", FN, 1.25f),
            Key("←", 0x50, 1f, "Home", 0x4A), Key("↓", 0x51, 1f, "PgDn", 0x4E),
            Key("→", 0x4F, 1f, "End", 0x4D),
        ),
    )

    private fun letters(s: String) = s.map { Key(it.toString(), 0x04 + (it - 'A')) }

    /** Gaps between drawn keys belong to a key too, so a touch is never lost. */
    fun keyAt(x: Float, y: Float, width: Float, height: Float): Key {
        val row = rows[(y / height * rows.size).toInt().coerceIn(rows.indices)]
        val unit = x / width * UNITS
        var right = 0f
        for (key in row) {
            right += key.width
            if (unit < right) return key
        }
        return row.last()
    }
}
