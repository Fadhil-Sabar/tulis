package io.github.fadhil_sabar.tulis.model

import android.graphics.RectF
import io.github.fadhil_sabar.tulis.ink.StrokeItem
import java.util.IdentityHashMap
import kotlin.math.floor

internal class StrokeSpatialIndex(private val strokes: List<StrokeItem>) {
    private val cellSize = 256f
    private val cells = HashMap<Long, MutableList<StrokeItem>>()
    private val overflow = ArrayList<StrokeItem>()
    private val positions = IdentityHashMap<StrokeItem, Int>()
    private val itemCells = IdentityHashMap<StrokeItem, LongArray>()
    private val bounds = RectF()

    init {
        for (index in strokes.indices) {
            val stroke = strokes[index]
            positions[stroke] = index
            if (!stroke.worldBounds(bounds)) continue
            val left = cell(bounds.left)
            val top = cell(bounds.top)
            val right = cell(bounds.right)
            val bottom = cell(bounds.bottom)
            val spanX = right.toLong() - left + 1L
            val spanY = bottom.toLong() - top + 1L
            if (spanX <= 0L || spanY <= 0L || spanX > MAX_CELLS_PER_STROKE || spanY > MAX_CELLS_PER_STROKE || spanX * spanY > MAX_CELLS_PER_STROKE) {
                overflow.add(stroke)
                itemCells[stroke] = LongArray(0)
                continue
            }
            val cellCount = spanX * spanY
            val keys = LongArray(cellCount.toInt())
            var keyIndex = 0
            for (x in left..right) {
                for (y in top..bottom) {
                    val cellKey = key(x, y)
                    keys[keyIndex++] = cellKey
                    cells.getOrPut(cellKey) { ArrayList() }.add(stroke)
                }
            }
            itemCells[stroke] = keys
        }
    }

    fun query(left: Float, top: Float, right: Float, bottom: Float): List<StrokeItem> {
        if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite() || left > right || top > bottom) {
            return strokes.toList()
        }
        val minX = cell(left)
        val minY = cell(top)
        val maxX = cell(right)
        val maxY = cell(bottom)
        val spanX = maxX.toLong() - minX + 1L
        val spanY = maxY.toLong() - minY + 1L
        if (spanX <= 0L || spanY <= 0L || spanX > MAX_QUERY_CELLS || spanY > MAX_QUERY_CELLS || spanX * spanY > MAX_QUERY_CELLS) {
            return strokes.toList()
        }

        val found = java.util.Collections.newSetFromMap(IdentityHashMap<StrokeItem, Boolean>())
        found.addAll(overflow)
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                found.addAll(cells[key(x, y)].orEmpty())
            }
        }

        val result = ArrayList<StrokeItem>()
        for (stroke in found) {
            if (!stroke.worldBounds(bounds)) continue
            if (bounds.right >= left && bounds.left <= right && bounds.bottom >= top && bounds.top <= bottom) result.add(stroke)
        }
        result.sortBy { positions[it] ?: Int.MAX_VALUE }
        return result
    }

    fun queryIndices(left: Float, top: Float, right: Float, bottom: Float): List<Int> {
        val result = ArrayList<Int>()
        for (stroke in query(left, top, right, bottom)) {
            positions[stroke]?.let { result.add(it) }
        }
        return result
    }

    fun reindex(strokes: List<StrokeItem>) {
        for (index in strokes.indices) {
            positions[strokes[index]] = index
        }
    }

    fun remove(strokesToRemove: Collection<StrokeItem>) {
        for (stroke in strokesToRemove) {
            positions.remove(stroke) ?: continue
            overflow.removeAll { it === stroke }
            val cellKeys = itemCells.remove(stroke) ?: LongArray(0)
            for (cellKey in cellKeys) {
                val entries = cells[cellKey] ?: continue
                entries.removeAll { it === stroke }
                if (entries.isEmpty()) cells.remove(cellKey)
            }
        }
    }

    private fun cell(value: Float): Int {
        val scaled = floor(value / cellSize)
        return scaled.toInt()
    }

    private fun key(x: Int, y: Int): Long = (x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)

    private companion object {
        const val MAX_CELLS_PER_STROKE = 1024L
        const val MAX_QUERY_CELLS = 4096L
    }
}
