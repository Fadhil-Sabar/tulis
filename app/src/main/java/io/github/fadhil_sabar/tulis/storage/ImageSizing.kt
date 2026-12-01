package io.github.fadhil_sabar.tulis.storage

import kotlin.math.max
import kotlin.math.roundToInt

object ImageSizing {
    fun sampleSizeFor(width: Int, height: Int, maxSidePx: Int): Int {
        if (width <= 0 || height <= 0 || maxSidePx <= 0) return 1
        val longSide = max(width, height).toLong()
        var sample = 1L
        while (longSide / (sample * 2L) >= maxSidePx) {
            sample *= 2L
        }
        return sample.toInt()
    }

    fun sampleSizeForPixels(width: Int, height: Int, maxPixels: Long): Int {
        if (width <= 0 || height <= 0 || maxPixels <= 0L) return 1
        val pixels = width.toLong() * height.toLong()
        var sample = 1L
        while (pixels / (sample * sample) > maxPixels) {
            sample *= 2L
        }
        return sample.toInt()
    }

    fun fitWithin(width: Int, height: Int, maxSidePx: Int): IntArray {
        if (width <= 0 || height <= 0) return intArrayOf(1, 1)
        val side = maxSidePx.coerceAtLeast(1)
        val longSide = max(width, height)
        if (longSide <= side) return intArrayOf(width, height)
        val scale = side.toFloat() / longSide.toFloat()
        return intArrayOf(
            (width * scale).roundToInt().coerceIn(1, side),
            (height * scale).roundToInt().coerceIn(1, side)
        )
    }
}
