package io.github.fadhil_sabar.tulis.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.Trace
import io.github.fadhil_sabar.tulis.ink.InkBridge
import io.github.fadhil_sabar.tulis.ink.InkRenderer
import io.github.fadhil_sabar.tulis.ink.StrokeItem
import io.github.fadhil_sabar.tulis.ink.forEachInDrawOrder
import io.github.fadhil_sabar.tulis.model.BrushKind
import io.github.fadhil_sabar.tulis.model.PageContent
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor

class PageRenderCache(context: Context) {
    private val density: Float = context.resources.displayMetrics.density
    private val strokePad: Float = 8f * density
    private val strokeRenderer: InkRenderer = InkBridge.createRenderer()

    private val tmpMatrix = Matrix()
    private val tmpItemMatrix = Matrix()
    private val recMatrix = Matrix()
    private val strokeBoundsRect = RectF()
    private val screenBoundsRect = RectF()
    private val chunkScreenRect = RectF()
    private val matrixValues = FloatArray(9)
    private val highlighterScratch = ArrayList<StrokeItem>()
    private val otherScratch = ArrayList<StrokeItem>()

    private class ChunkNode(val node: RenderNode) {
        var recScale: Float = 1f
        val worldBounds = RectF()
        var hasBounds: Boolean = false
        var boundsValid: Boolean = false
        var needsRecord: Boolean = true
    }

    private class PageEntry {
        val highlighters = StrokeChunkPlanner<StrokeItem>()
        val others = StrokeChunkPlanner<StrokeItem>()
        var recRevision: Int = -1
        var recCount: Int = -1
        var dirty: Boolean = true
    }

    private val pages = IdentityHashMap<PageContent, PageEntry>()

    fun draw(
        canvas: Canvas,
        page: PageContent,
        pageToScreen: Matrix,
        scale: Float,
        gestureActive: Boolean
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated) {
            drawAccelerated(canvas, page, pageToScreen, scale, gestureActive)
        } else {
            drawStrokesDirect(canvas, page, pageToScreen, 0, page.strokes.size)
        }
    }

    private fun drawAccelerated(
        canvas: Canvas,
        page: PageContent,
        pageToScreen: Matrix,
        scale: Float,
        gestureActive: Boolean
    ) {
        val entry = pages[page] ?: PageEntry().also { pages[page] = it }
        if (entry.dirty || page.revision != entry.recRevision || page.strokes.size != entry.recCount) {
            reconcile(entry, page)
        }
        screenBoundsRect.set(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat())
        drawChunks(canvas, entry.highlighters, pageToScreen, scale, gestureActive)
        drawChunks(canvas, entry.others, pageToScreen, scale, gestureActive)
    }

    private fun reconcile(entry: PageEntry, page: PageContent) {
        val strokes = page.strokes
        highlighterScratch.clear()
        otherScratch.clear()
        for (i in 0 until strokes.size) {
            val item = strokes[i]
            if (item.brushKind == BrushKind.HIGHLIGHTER) {
                highlighterScratch.add(item)
            } else {
                otherScratch.add(item)
            }
        }
        releaseChunks(entry.highlighters.reconcile(highlighterScratch))
        releaseChunks(entry.others.reconcile(otherScratch))
        highlighterScratch.clear()
        otherScratch.clear()
        entry.recRevision = page.revision
        entry.recCount = strokes.size
        entry.dirty = false
    }

    private fun drawChunks(
        canvas: Canvas,
        planner: StrokeChunkPlanner<StrokeItem>,
        pageToScreen: Matrix,
        scale: Float,
        gestureActive: Boolean
    ) {
        pageToScreen.getValues(matrixValues)
        val tx = matrixValues[Matrix.MTRANS_X]
        val ty = matrixValues[Matrix.MTRANS_Y]
        val chunks = planner.chunks
        for (i in 0 until chunks.size) {
            val chunk = chunks[i]
            val cn = chunkNodeOf(chunk)
            if (chunk.changed || !cn.boundsValid) {
                computeChunkBounds(chunk.items, cn)
                chunk.changed = false
            }
            if (!cn.hasBounds) continue

            chunkScreenRect.set(cn.worldBounds)
            pageToScreen.mapRect(chunkScreenRect)
            chunkScreenRect.inset(-strokePad, -strokePad)
            if (!RectF.intersects(chunkScreenRect, screenBoundsRect)) continue

            val scaleChanged = if (gestureActive) {
                val k = scale / cn.recScale
                k < 0.5f || k > 2f
            } else {
                scale != cn.recScale
            }
            if (cn.needsRecord || !cn.node.hasDisplayList() || scaleChanged) {
                if (!recordChunk(chunk.items, cn, scale)) {
                    drawItemsDirect(canvas, chunk.items, pageToScreen)
                    continue
                }
            }

            val k = scale / cn.recScale
            val saveCount = canvas.save()
            canvas.translate(tx, ty)
            canvas.scale(k, k)
            canvas.drawRenderNode(cn.node)
            canvas.restoreToCount(saveCount)
        }
    }

    private fun chunkNodeOf(chunk: StrokeChunk<StrokeItem>): ChunkNode {
        val existing = chunk.payload
        if (existing is ChunkNode) return existing
        val created = ChunkNode(RenderNode("PageRenderCacheChunk").apply {
            setClipToBounds(false)
        })
        chunk.payload = created
        return created
    }

    private fun computeChunkBounds(items: List<StrokeItem>, cn: ChunkNode) {
        cn.hasBounds = false
        for (i in 0 until items.size) {
            if (items[i].worldBounds(strokeBoundsRect)) {
                if (cn.hasBounds) {
                    cn.worldBounds.union(strokeBoundsRect)
                } else {
                    cn.worldBounds.set(strokeBoundsRect)
                    cn.hasBounds = true
                }
            }
        }
        cn.boundsValid = true
        cn.needsRecord = true
    }

    private fun recordChunk(items: List<StrokeItem>, cn: ChunkNode, scale: Float): Boolean {
        Trace.beginSection("PageRenderCache.record")
        try {
            val wb = cn.worldBounds
            val fl = floor(wb.left * scale - strokePad)
            val ft = floor(wb.top * scale - strokePad)
            val fr = ceil(wb.right * scale + strokePad)
            val fb = ceil(wb.bottom * scale + strokePad)
            if (!fl.isFinite() || !ft.isFinite() || !fr.isFinite() || !fb.isFinite()) {
                return rejectChunk(cn)
            }
            val left = fl.toInt()
            val top = ft.toInt()
            val right = fr.toInt()
            val bottom = fb.toInt()

            val width = right.toLong() - left
            val height = bottom.toLong() - top
            if (width <= 0L || height <= 0L || width > MAX_NODE_DIMENSION || height > MAX_NODE_DIMENSION || width * height > MAX_NODE_PIXELS) {
                return rejectChunk(cn)
            }

            recMatrix.setScale(scale, scale)
            cn.node.setPosition(left, top, right, bottom)
            val renderCanvas = cn.node.beginRecording(width.toInt(), height.toInt())
            try {
                renderCanvas.translate(-left.toFloat(), -top.toFloat())
                for (i in 0 until items.size) {
                    InkBridge.draw(strokeRenderer, renderCanvas, items[i], recMatrix, tmpMatrix)
                }
            } finally {
                cn.node.endRecording()
            }
            cn.recScale = scale
            cn.needsRecord = false
            return true
        } finally {
            Trace.endSection()
        }
    }

    private fun rejectChunk(cn: ChunkNode): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cn.node.discardDisplayList()
        }
        cn.needsRecord = true
        return false
    }

    private companion object {
        const val MAX_NODE_DIMENSION = 16384L
        const val MAX_NODE_PIXELS = 16_777_216L
    }

    private fun drawItemsDirect(canvas: Canvas, items: List<StrokeItem>, pageToScreen: Matrix) {
        for (i in 0 until items.size) {
            val strokeItem = items[i]
            if (strokeItem.worldBounds(strokeBoundsRect)) {
                pageToScreen.mapRect(strokeBoundsRect)
                if (!RectF.intersects(strokeBoundsRect, screenBoundsRect)) {
                    continue
                }
            }
            tmpItemMatrix.set(pageToScreen)
            InkBridge.draw(strokeRenderer, canvas, strokeItem, tmpItemMatrix, tmpMatrix)
        }
    }

    private fun drawStrokesDirect(
        canvas: Canvas,
        page: PageContent,
        pageToScreen: Matrix,
        startIndex: Int,
        endIndex: Int
    ) {
        val strokes = page.strokes
        screenBoundsRect.set(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat())

        forEachInDrawOrder(strokes, startIndex, endIndex) { strokeItem ->
            if (strokeItem.worldBounds(strokeBoundsRect)) {
                pageToScreen.mapRect(strokeBoundsRect)
                if (!RectF.intersects(strokeBoundsRect, screenBoundsRect)) {
                    return@forEachInDrawOrder
                }
            }
            tmpItemMatrix.set(pageToScreen)
            InkBridge.draw(strokeRenderer, canvas, strokeItem, tmpItemMatrix, tmpMatrix)
        }
    }

    private fun releaseChunks(chunks: List<StrokeChunk<StrokeItem>>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        for (i in 0 until chunks.size) {
            (chunks[i].payload as? ChunkNode)?.node?.discardDisplayList()
        }
    }

    private fun releaseEntry(entry: PageEntry) {
        releaseChunks(entry.highlighters.clear())
        releaseChunks(entry.others.clear())
    }

    fun onStrokeAppended(page: PageContent) {
        pages[page]?.dirty = true
    }

    fun invalidate(page: PageContent) {
        pages[page]?.dirty = true
    }

    fun discard(page: PageContent) {
        val entry = pages.remove(page) ?: return
        releaseEntry(entry)
    }

    fun retainOnly(pageList: Collection<PageContent>) {
        val retained = java.util.Collections.newSetFromMap(IdentityHashMap<PageContent, Boolean>())
        retained.addAll(pageList)
        val iterator = pages.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!retained.contains(entry.key)) {
                releaseEntry(entry.value)
                iterator.remove()
            }
        }
    }

    fun discardAll() {
        for (entry in pages.values) {
            releaseEntry(entry)
        }
        pages.clear()
    }
}
