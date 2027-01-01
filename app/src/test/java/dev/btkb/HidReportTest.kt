package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportTest {
    /** Reads the descriptor the way a host does: bits per report ID and main item type. */
    private fun reportBits(): Map<Pair<Int, Int>, Int> {
        val d = HidReport.DESCRIPTOR
        val bits = mutableMapOf<Pair<Int, Int>, Int>()
        var i = 0; var size = 0; var count = 0; var id = 0; var depth = 0
        while (i < d.size) {
            val prefix = d[i].toInt() and 0xFF
            val len = prefix and 3
            val value = (0 until len).fold(0) { v, b -> v or ((d[i + 1 + b].toInt() and 0xFF) shl (8 * b)) }
            when (val tag = prefix and 0xFC) {
                0x74 -> size = value
                0x94 -> count = value
                0x84 -> id = value
                0xA0 -> depth++
                0xC0 -> depth--
                INPUT, OUTPUT -> bits.merge(id to tag, size * count, Int::plus)
            }
            i += 1 + len
        }
        assertEquals("descriptor must end on an item boundary", d.size, i)
        assertEquals("collections must be closed", 0, depth)
        return bits
    }

    @Test fun descriptorMatchesTheReportsWeSend() {
        val expected = mapOf(
            (HidReport.KEYBOARD_ID to INPUT) to HidReport.build(0, emptyList()).size * 8,
            (HidReport.KEYBOARD_ID to OUTPUT) to 8,
            (HidReport.MOUSE_ID to INPUT) to HidReport.mouse(MouseReport(0), 0, 0).size * 8,
            (HidReport.MEDIA_ID to INPUT) to HidReport.media(0).size * 8,
        )
        assertEquals(expected, reportBits())
    }

    @Test fun mouseReportIsLittleEndian() {
        assertEquals(
            listOf<Byte>(1, 5, 0, -2, -1, 1, -1),
            HidReport.mouse(MouseReport(1, dx = 5, dy = -2), wheel = 1, hwheel = -1).toList(),
        )
    }

    @Test fun mediaReportIsLittleEndian() = assertEquals(listOf(0xE9.toByte(), 0), HidReport.media(0xE9).toList())

    @Test fun wheelStepsKeepTheRemainder() {
        val steps = WheelSteps()
        assertEquals(listOf(0, 1, 0, -1), listOf(steps.add(100), steps.add(100), steps.add(-100), steps.add(-100)))
    }

    @Test fun reportHoldsModifiersThenReservedThenKeys() {
        assertEquals(listOf<Byte>(2, 0, 4, 5, 0, 0, 0, 0), HidReport.build(2, listOf(4, 5)).toList())
    }

    @Test fun seventhKeyIsDroppedNotDisplacing() {
        val r = HidReport.build(0, listOf(4, 5, 6, 7, 8, 9, 10))
        assertEquals(listOf<Byte>(0, 0, 4, 5, 6, 7, 8, 9), r.toList())
    }

    @Test fun capsLockIsReadFromTheLedByte() {
        assertTrue(HidReport.capsLock(byteArrayOf(0x02)))
        assertFalse(HidReport.capsLock(byteArrayOf(0x01)))
        assertFalse(HidReport.capsLock(byteArrayOf()))
    }

    @Test fun capsLockIsReadWhenTheStackPrependsTheReportId() {
        assertTrue(HidReport.capsLock(byteArrayOf(0x01, 0x02)))
        assertFalse(HidReport.capsLock(byteArrayOf(0x02, 0x00)))
    }

    private companion object {
        const val INPUT = 0x80
        const val OUTPUT = 0x90
    }
}
