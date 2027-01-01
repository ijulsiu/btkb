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
        assertEquals("Esc", KeyLayout.keyAt(0f, 0f, 1500f, 600f).label)
        assertEquals("Q", KeyLayout.keyAt(155f, 250f, 1500f, 600f).label)
        assertEquals("Space", KeyLayout.keyAt(600f, 550f, 1500f, 600f).label)
        assertEquals("→", KeyLayout.keyAt(1499f, 599f, 1500f, 600f).label)
    }

    @Test fun touchesOutsideTheEdgesClampToTheNearestKey() {
        assertEquals("Esc", KeyLayout.keyAt(-5f, -5f, 1500f, 600f).label)
        assertEquals("→", KeyLayout.keyAt(1500f, 600f, 1500f, 600f).label)
    }
}
