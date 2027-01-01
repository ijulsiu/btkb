package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLayoutTest {
    private val keys = KeyLayout.rows.flatten()
    private fun usageOf(label: String) = keys.first { it.label == label }.usage

    @Test fun everyRowFillsTheFullWidth() {
        KeyLayout.rows.forEachIndexed { i, row ->
            assertEquals("row $i", KeyLayout.UNITS, row.sumOf { it.width.toDouble() }.toFloat(), 0.001f)
        }
    }

    @Test fun labelsMapToUsbHidUsageCodes() {
        val expected = mapOf(
            "A" to 0x04, "Q" to 0x14, "Z" to 0x1D, "1" to 0x1E, "0" to 0x27, "Enter" to 0x28,
            "Esc" to 0x29, "Bksp" to 0x2A, "Tab" to 0x2B, "Space" to 0x2C, "-" to 0x2D, "=" to 0x2E,
            "[" to 0x2F, "]" to 0x30, "\\" to 0x31, ";" to 0x33, "'" to 0x34, "`" to 0x35,
            "," to 0x36, "." to 0x37, "/" to 0x38, "Caps" to 0x39, "F1" to 0x3A, "F12" to 0x45,
            "PrtSc" to 0x46, "Del" to 0x4C, "→" to 0x4F, "←" to 0x50, "↓" to 0x51, "↑" to 0x52,
            "Ctrl" to 0xE0, "Shift" to 0xE1, "Alt" to 0xE2, "Win" to 0xE3, "AltGr" to 0xE6,
        )
        expected.forEach { (label, usage) -> assertEquals(label, usage, usageOf(label)) }
    }

    @Test fun everyLetterAndDigitIsPresent() {
        val labels = keys.map { it.label }.toSet()
        (('A'..'Z') + ('0'..'9')).forEach { assertTrue("$it missing", it.toString() in labels) }
    }

    @Test fun noUsageIsAssignedTwice() {
        val all = keys.map { it.usage } + keys.mapNotNull { it.fnUsage }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun fnLayerTurnsArrowsIntoNavigation() {
        fun fn(label: String) = keys.first { it.label == label }.fnUsage
        assertEquals(0x4A, fn("←"))
        assertEquals(0x4D, fn("→"))
        assertEquals(0x4B, fn("↑"))
        assertEquals(0x4E, fn("↓"))
        assertEquals(0x49, fn("Del"))
    }

    @Test fun touchesLandOnTheKeyUnderTheFinger() {
        // 1500 x 600: one unit is 100 px wide, one row is 100 px tall.
        assertEquals("Esc", KeyLayout.keyAt(KeyLayout.rows, 0f, 0f, 1500f, 600f).label)
        assertEquals("Q", KeyLayout.keyAt(KeyLayout.rows, 155f, 250f, 1500f, 600f).label)
        assertEquals("Space", KeyLayout.keyAt(KeyLayout.rows, 600f, 550f, 1500f, 600f).label)
        assertEquals("→", KeyLayout.keyAt(KeyLayout.rows, 1499f, 599f, 1500f, 600f).label)
    }

    @Test fun touchesOutsideTheEdgesClampToTheNearestKey() {
        assertEquals("Esc", KeyLayout.keyAt(KeyLayout.rows, -5f, -5f, 1500f, 600f).label)
        assertEquals("→", KeyLayout.keyAt(KeyLayout.rows, 1500f, 600f, 1500f, 600f).label)
    }

    @Test fun symbolsAreShownForEveryKeyShiftChanges() {
        val symbols = keys.filter { it.shiftLabel != null }.associate { it.label to it.shiftLabel }
        assertEquals(
            mapOf(
                "`" to "~", "1" to "!", "2" to "@", "3" to "#", "4" to "$", "5" to "%", "6" to "^", "7" to "&",
                "8" to "*", "9" to "(", "0" to ")", "-" to "_", "=" to "+", "[" to "{", "]" to "}", "\\" to "|",
                ";" to ":", "'" to "\"", "," to "<", "." to ">", "/" to "?",
            ),
            symbols,
        )
    }

    @Test fun gameLayoutFillsEveryRowAndKeepsTheMovementKeys() {
        val rows = GameLayout.rows(GameLayout.DEFAULT_SLOTS)
        rows.forEach { row -> assertEquals(KeyLayout.UNITS, row.sumOf { it.width.toDouble() }.toFloat(), 0.001f) }
        val labels = rows.flatten().map { it.label }
        listOf("W", "A", "S", "D", "Space", "Shift", "Ctrl", "Esc").forEach { assertTrue("$it missing", it in labels) }
    }

    @Test fun gameSlotsShowTheChosenKeys() {
        val slots = GameLayout.DEFAULT_SLOTS.toMutableList().also { it[0] = 0x10 }
        val labels = GameLayout.rows(slots).flatten().map { it.label }
        assertTrue("M" in labels)
    }

    @Test fun savedGameSlotsSurviveDamage() {
        val slots = GameLayout.DEFAULT_SLOTS.toMutableList().also { it[2] = 0x3A }
        assertEquals(slots, GameLayout.parse(GameLayout.format(slots)))
        listOf(null, "", "1,2", "x", "9999,1,2,3,4,5,6,7").forEach { assertEquals(GameLayout.DEFAULT_SLOTS, GameLayout.parse(it)) }
    }

    @Test fun keyboardSplitsBetweenTheHands() {
        val seams = KeyLayout.rows.map { row ->
            val end = row.indexOfFirst { it.usage in KeyLayout.leftHandEnds }
            if (end < 0) null else row.take(end + 1).sumOf { it.width.toDouble() }
        }
        assertEquals(listOf(6.5, 6.0, 6.5, 6.75, 7.0, null), seams)
    }

    @Test fun homeKeysAreTheRowWhereTheFingersRest() {
        assertEquals("ASDFGHJKL;'", keys.filter { it.usage in KeyLayout.homeRow }.joinToString("") { it.label })
        assertEquals("FJ", keys.filter { it.usage in KeyLayout.marked }.joinToString("") { it.label })
        val game = GameLayout.rows(GameLayout.DEFAULT_SLOTS).flatten()
        assertEquals("WASD", game.filter { it.usage in GameLayout.movement }.joinToString("") { it.label })
    }
}
