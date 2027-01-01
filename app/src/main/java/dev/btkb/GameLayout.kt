package dev.btkb

/** Big movement keys on the left, and eight keys the player chooses. */
object GameLayout {
    /** Q, E, R, F, 1, 2, 3, Tab */
    val DEFAULT_SLOTS = listOf(0x14, 0x08, 0x15, 0x09, 0x1E, 0x1F, 0x20, 0x2B)

    /** W, A, S, D */
    val movement = setOf(0x1A, 0x04, 0x16, 0x07)

    /** Every key that can go into a slot. */
    val choices: List<Key> = KeyLayout.rows.flatten().filter { it.usage != KeyLayout.FN }

    fun rows(slots: List<Int>): List<List<Key>> {
        fun slot(i: Int) = choices.first { it.usage == slots[i] }.copy(width = BIG)
        fun fixed(usage: Int, width: Float) = choices.first { it.usage == usage }.copy(width = width)
        val gap = Key("", 0, 0.5f)
        return listOf(
            listOf(fixed(0x29, SIDE), slot(0), fixed(0x1A, BIG), slot(1), gap, slot(2), slot(3)),
            listOf(fixed(0xE1, SIDE), fixed(0x04, BIG), fixed(0x16, BIG), fixed(0x07, BIG), gap, slot(4), slot(5)),
            listOf(fixed(0xE0, SIDE), fixed(0x2C, 3 * BIG), gap, slot(6), slot(7)),
        )
    }

    fun format(slots: List<Int>) = slots.joinToString(",")

    fun parse(saved: String?): List<Int> {
        val slots = saved.orEmpty().split(',').mapNotNull { text -> choices.find { it.usage == text.toIntOrNull() }?.usage }
        return if (slots.size == DEFAULT_SLOTS.size) slots else DEFAULT_SLOTS
    }

    private const val SIDE = 2f
    private const val BIG = 2.5f
}
