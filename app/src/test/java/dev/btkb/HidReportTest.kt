package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportTest {
    /** Reads the descriptor the way a host does and returns bits per main item type. */
    private fun reportBits(mainTag: Int): Int {
        val d = HidReport.DESCRIPTOR
        var i = 0; var size = 0; var count = 0; var bits = 0
        while (i < d.size) {
            val prefix = d[i].toInt() and 0xFF
            val len = prefix and 3
            val value = (0 until len).fold(0) { v, b -> v or ((d[i + 1 + b].toInt() and 0xFF) shl (8 * b)) }
            when (prefix and 0xFC) {
                0x74 -> size = value
                0x94 -> count = value
                mainTag -> bits += size * count
            }
            i += 1 + len
        }
        assertEquals("descriptor must end on an item boundary", d.size, i)
        return bits
    }

    @Test fun descriptorInputMatchesTheReportWeSend() {
        assertEquals(HidReport.build(0, emptyList()).size * 8, reportBits(0x80))
    }

    @Test fun descriptorOutputIsOneLedByte() = assertEquals(8, reportBits(0x90))

    @Test fun descriptorCollectionsAreBalanced() {
        val d = HidReport.DESCRIPTOR
        assertEquals(0xA1.toByte(), d[4])
        assertEquals(0xC0.toByte(), d.last())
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
}
