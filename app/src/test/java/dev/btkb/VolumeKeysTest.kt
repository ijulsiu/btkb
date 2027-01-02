package dev.btkb

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeKeysTest {
    @Test fun savedChoiceComesBack() {
        for (keys in listOf(VolumeKeys(1, 10), VolumeKeys(0, null), VolumeKeys(null, 3), VolumeKeys(null, null))) {
            assertEquals(keys, VolumeKeys.parse(keys.format()))
        }
    }

    @Test fun volumeStaysVolumeUntilChosenOrWhenDamaged() {
        listOf(null, "", "x;y", "11;-1", "99").forEach { assertEquals(it, VolumeKeys(null, null), VolumeKeys.parse(it)) }
    }
}
