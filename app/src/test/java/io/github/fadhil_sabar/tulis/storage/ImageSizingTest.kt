package io.github.fadhil_sabar.tulis.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSizingTest {
    @Test
    fun sampleSizeForKeepsLongSideAtLeastTarget() {
        assertEquals(1, ImageSizing.sampleSizeFor(2048, 1536, 2048))
        assertEquals(1, ImageSizing.sampleSizeFor(2047, 1000, 2048))
        assertEquals(2, ImageSizing.sampleSizeFor(4096, 3072, 2048))
        assertEquals(4, ImageSizing.sampleSizeFor(8192, 6144, 2048))
        assertEquals(1, ImageSizing.sampleSizeFor(4000, 200, 2048))
    }

    @Test
    fun sampleSizeForHandlesDegenerateInput() {
        assertEquals(1, ImageSizing.sampleSizeFor(0, 0, 2048))
        assertEquals(1, ImageSizing.sampleSizeFor(-5, 10, 2048))
        assertEquals(1, ImageSizing.sampleSizeFor(100, 100, 0))
    }

    @Test
    fun sampleSizeForPixelsReducesHugeSensorInput() {
        assertEquals(1, ImageSizing.sampleSizeForPixels(10_000, 10_000, 100_000_000L))
        val wide = ImageSizing.sampleSizeForPixels(20_000, 15_000, 100_000_000L)
        assertTrue(wide >= 2)
        val scaled = (20_000L / wide) * (15_000L / wide)
        assertTrue(scaled <= 100_000_000L)
    }

    @Test
    fun sampleSizeForPixelsIsOneBelowLimit() {
        assertEquals(1, ImageSizing.sampleSizeForPixels(1000, 1000, 100_000_000L))
        assertEquals(1, ImageSizing.sampleSizeForPixels(100, 100, 0L))
    }

    @Test
    fun fitWithinKeepsAspectRatioAndCapsLongSide() {
        val small = ImageSizing.fitWithin(1000, 500, 2048)
        assertEquals(1000, small[0])
        assertEquals(500, small[1])

        val large = ImageSizing.fitWithin(4000, 2000, 2048)
        assertEquals(2048, large[0])
        assertEquals(1024, large[1])

        val tall = ImageSizing.fitWithin(1000, 4000, 2048)
        assertEquals(512, tall[0])
        assertEquals(2048, tall[1])
    }

    @Test
    fun fitWithinNeverReturnsZeroPixels() {
        val thin = ImageSizing.fitWithin(20_000, 1, 2048)
        assertTrue(thin[0] >= 1)
        assertTrue(thin[1] >= 1)

        val degenerate = ImageSizing.fitWithin(0, -3, 2048)
        assertEquals(1, degenerate[0])
        assertEquals(1, degenerate[1])
    }
}
