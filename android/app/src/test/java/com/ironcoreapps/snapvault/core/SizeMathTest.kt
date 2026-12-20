package com.ironcoreapps.snapvault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Size and bitrate decisions are verified without a device. The thresholds are pinned to numbers:
 * if the arithmetic changes, a test breaks first instead of the behaviour drifting silently.
 */
class SizeMathTest {

    private val limit = SizeMath.limitBytes(SizeMath.DEFAULT_MAX_FILE_MB)

    @Test
    fun defaultCeilingIsTwentyFiveDecimalMegabytes() {
        assertEquals(25, SizeMath.DEFAULT_MAX_FILE_MB)
        assertEquals(25_000_000L, limit) // SPEC.md: 25 MB (25,000,000 bytes)
    }

    @Test
    fun targetIsNinetyPercentOfTheCeiling() {
        assertEquals(22_500_000L, SizeMath.targetBytes(limit))
    }

    @Test
    fun oneMinuteVideoFitsAt1080p() {
        assertEquals(3000, SizeMath.totalKbps(60_000, limit))
        assertEquals(2884, SizeMath.videoKbps(60_000, limit))
        assertEquals(1080, SizeMath.pickTier(60_000, limit)?.height)
    }

    @Test
    fun threeMinuteVideoNeedsTheFourEightyTier() {
        assertEquals(884, SizeMath.videoKbps(180_000, limit)) // 720p needs 900
        assertEquals(480, SizeMath.pickTier(180_000, limit)?.height)
    }

    @Test
    fun theLowestTierJustFits() {
        assertEquals(302, SizeMath.videoKbps(430_000, limit))
        assertEquals(360, SizeMath.pickTier(430_000, limit)?.height)
    }

    @Test
    fun aLongVideoCannotBeShrunk() {
        assertEquals(293, SizeMath.videoKbps(440_000, limit))
        assertNull(SizeMath.pickTier(440_000, limit))
        assertNull(SizeMath.pickTier(1_200_000, limit))
    }

    @Test
    fun theCeilingIsConfigurable() {
        val fifty = SizeMath.limitBytes(50)
        assertEquals(50_000_000L, fifty)
        assertEquals(360, SizeMath.pickTier(860_000, fifty)?.height)
        assertNull(SizeMath.pickTier(880_000, fifty))
    }

    @Test
    fun invalidDurationsDoNotCrash() {
        assertNull(SizeMath.pickTier(0, limit))
        assertNull(SizeMath.pickTier(-5, limit))
        assertNull(SizeMath.videoKbps(0, limit))
        assertEquals(0, SizeMath.totalKbps(0, limit))
    }

    @Test
    fun theChosenTierNeverExceedsTheCeiling() {
        for (seconds in listOf(30L, 60L, 120L, 240L, 400L)) {
            val tier = SizeMath.pickTier(seconds * 1000, limit) ?: continue
            val kbps = SizeMath.videoKbps(seconds * 1000, limit)!!
            assertTrue(kbps >= tier.floorKbps)
            val estimatedBytes = (kbps + SizeMath.AUDIO_KBPS + SizeMath.CONTAINER_KBPS) * 1000L / 8 * seconds
            assertTrue("$seconds s: $estimatedBytes", estimatedBytes <= limit)
        }
    }

    @Test
    fun sizeFormatting() {
        assertEquals("25.0 MB", SizeMath.mb(25_000_000))
        assertEquals("0.5 MB", SizeMath.mb(500_000))
    }
}
