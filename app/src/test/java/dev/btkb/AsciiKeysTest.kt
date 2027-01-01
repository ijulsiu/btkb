package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AsciiKeysTest {
    @Test fun lettersDigitsAndSymbols() {
        assertEquals(AsciiKeys.Stroke(0, 0x04), AsciiKeys.stroke('a'))
        assertEquals(AsciiKeys.Stroke(2, 0x04), AsciiKeys.stroke('A'))
        assertEquals(AsciiKeys.Stroke(0, 0x1E), AsciiKeys.stroke('1'))
        assertEquals(AsciiKeys.Stroke(2, 0x1F), AsciiKeys.stroke('@'))
        assertEquals(AsciiKeys.Stroke(0, 0x2C), AsciiKeys.stroke(' '))
        assertEquals(AsciiKeys.Stroke(0, 0x28), AsciiKeys.stroke('\n'))
        assertEquals(AsciiKeys.Stroke(0, 0x2B), AsciiKeys.stroke('\t'))
    }

    @Test fun everyPrintableAsciiCharacterCanBeTyped() {
        (' '..'~').forEach { assertNotNull("$it", AsciiKeys.stroke(it)) }
    }

    @Test fun otherCharactersCannot() {
        assertNull(AsciiKeys.stroke('é'))
        assertNull(AsciiKeys.stroke('€'))
    }
}
