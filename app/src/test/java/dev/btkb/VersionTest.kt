package dev.btkb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test fun newerVersionsAreFound() {
        assertTrue(Version.isNewer("v1.2", "1.1"))
        assertTrue(Version.isNewer("v1.10", "1.9"))
        assertTrue(Version.isNewer("v1.1.1", "1.1"))
        assertTrue(Version.isNewer("2.0", "1.9.9"))
    }

    @Test fun sameOlderAndBrokenVersionsAreNot() {
        listOf("v1.1", "1.1.0", "v1.0", "0.9", "", "latest", "v1.x").forEach { assertFalse(it, Version.isNewer(it, "1.1")) }
    }
}
