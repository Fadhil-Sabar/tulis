package io.github.fadhil_sabar.tulis.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import io.github.fadhil_sabar.tulis.canvas.NoteCanvasView
import io.github.fadhil_sabar.tulis.ink.StrokeItem
import io.github.fadhil_sabar.tulis.model.ImageDraw
import io.github.fadhil_sabar.tulis.model.ImageProvider
import io.github.fadhil_sabar.tulis.model.PageContent
import kotlin.math.abs
import kotlin.math.max

private const val BOUNDS_ONLY_STROKE_COUNT = 3000
private const val MIN_SEGMENT_PX_SQ = 0.5625f

class MinimapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var canvasView: NoteCanvasView? = null

    var imageProvider: ImageProvider? = null
        set(value) {
            if (field !== value) {
                field = value
                lastRevision = -1
                lastStrokeCount = -1
                lastStroke = null
                lastTextCount = 0
                lastImageCount = 0
                refresh()
            }
        }

    private val bgDrawable = SketchDrawable(
        fill = Palette.CARD,
        stroke = Palette.INK,
        strokeWidthDp = 2f,
        cornerDp = 10f
    )

    private val density = resources.displayMetrics.density
    private val padPx = 6f * density

    private val contentBounds = RectF()
    private val cachedContentBounds = RectF()
    private val strokeBounds = RectF()
    private val worldMapRect = RectF()
    private val cachedWorldMapRect = RectF()
    private val viewRect = RectF()
    private val mapAreaRect = RectF()
    private val viewportMapRect = RectF()

    private val viewportFillPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Palette.YELLOW and 0x00FFFFFF or 0x28000000
    }

    private val viewportStrokePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Palette.RED
        isAntiAlias = true
    }

    private val strokePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Palette.INK_SOFT
        isAntiAlias = true
    }

    private val textPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Palette.INK_SOFT
    }

    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val imagePlaceholderPaint = Paint()
    private val worldToBitmapMatrix = Matrix()
    private val tmpMatrix = Matrix()
    private val pendingImageNames = ArrayList<String>()
    private val pendingImageSides = ArrayList<Int>()
    private val trackingProvider = ImageProvider { name, maxSidePx ->
        val bmp = imageProvider?.bitmap(name, maxSidePx)
        if (bmp == null) {
            pendingImageNames.add(name)
            pendingImageSides.add(maxSidePx)
        }
        bmp
    }

    private var cachedBitmap: Bitmap? = null
    private var cachedCanvas: Canvas? = null
    private var lastRevision = -1
    private var lastPage: PageContent? = null
    private var boundsPage: PageContent? = null
    private var boundsRevision = -1
    private var hasCachedContentBounds = false
    private val segmentBuf = FloatArray(4096)
    private var segmentCount = 0
    private var lastStrokeCount = -1
    private var lastStroke: StrokeItem? = null
    private var lastTextCount = 0
    private var lastImageCount = 0

    init {
        background = bgDrawable
        contentDescription = "Peta mini, ketuk atau seret untuk berpindah"
        isFocusable = false
    }

    fun refresh() {
        val cv = canvasView ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val mapW = w - 2f * padPx
        val mapH = h - 2f * padPx
        if (mapW <= 0f || mapH <= 0f) return

        calculateWorldBounds(cv, worldMapRect)

        val page = cv.getPage()
        val currentRev = page?.revision ?: 0
        var needsRedraw = cachedBitmap == null ||
                page !== lastPage ||
                currentRev != lastRevision ||
                hasWorldBoundsChangedSignificantly(cachedWorldMapRect, worldMapRect)

        if (!needsRedraw && pendingImageNames.isNotEmpty()) {
            val provider = imageProvider
            if (provider != null) {
                for (i in 0 until pendingImageNames.size) {
                    if (provider.bitmap(pendingImageNames[i], pendingImageSides[i]) != null) {
                        needsRedraw = true
                        break
                    }
                }
            }
        }

        if (needsRedraw) {
            val bmpW = mapW.toInt()
            val bmpH = mapH.toInt()
            if (page != null && canAppendStrokes(page, currentRev, bmpW, bmpH)) {
                appendStrokes(page, bmpW, bmpH)
            } else {
                updateCachedBitmap(cv, bmpW, bmpH, worldMapRect)
                cachedWorldMapRect.set(worldMapRect)
            }
            lastRevision = currentRev
            lastPage = page
            recordDrawState(page)
        }

        invalidate()
    }

    private fun hasWorldBoundsChangedSignificantly(old: RectF, new: RectF): Boolean {
        if (old.isEmpty || new.isEmpty) return true
        val dw = abs(new.width() - old.width()) / max(1f, old.width())
        val dh = abs(new.height() - old.height()) / max(1f, old.height())
        val dl = abs(new.left - old.left) / max(1f, old.width())
        val dt = abs(new.top - old.top) / max(1f, old.height())
        return dw > 0.02f || dh > 0.02f || dl > 0.02f || dt > 0.02f
    }

    private fun calculateWorldBounds(cv: NoteCanvasView, out: RectF) {
        val cvW = cv.width
        val cvH = cv.height
        if (cvW > 0 && cvH > 0) {
            cv.viewport.visibleWorld(cvW, cvH, viewRect)
        } else {
            viewRect.set(-500f, -500f, 500f, 500f)
        }

        val page = cv.getPage()
        val pageRevision = page?.revision ?: 0
        if (page !== boundsPage || pageRevision != boundsRevision) {
            var hasContent = false
            if (page != null) {
                val strokes = page.strokes
                val strokeCount = strokes.size
                for (i in 0 until strokeCount) {
                    if (strokes[i].worldBounds(strokeBounds)) {
                        if (!hasContent) {
                            contentBounds.set(strokeBounds)
                            hasContent = true
                        } else {
                            contentBounds.union(strokeBounds)
                        }
                    }
                }
                val texts = page.texts
                val textCount = texts.size
                for (i in 0 until textCount) {
                    texts[i].worldBounds(strokeBounds)
                    if (!hasContent) {
                        contentBounds.set(strokeBounds)
                        hasContent = true
                    } else {
                        contentBounds.union(strokeBounds)
                    }
                }
                val images = page.images
                val imageCount = images.size
                for (i in 0 until imageCount) {
                    val img = images[i]
                    if (img.w > 0f && img.h > 0f) {
                        img.worldBounds(strokeBounds)
                        if (!hasContent) {
                            contentBounds.set(strokeBounds)
                            hasContent = true
                        } else {
                            contentBounds.union(strokeBounds)
                        }
                    }
                }
            }
            hasCachedContentBounds = hasContent
            if (hasContent) {
                cachedContentBounds.set(contentBounds)
            } else {
                cachedContentBounds.setEmpty()
            }
            boundsPage = page
            boundsRevision = pageRevision
        }

        if (hasCachedContentBounds) {
            contentBounds.set(cachedContentBounds)
            out.set(contentBounds)
            out.union(viewRect)
        } else {
            out.set(viewRect)
        }

        val padW = out.width() * 0.10f
        val padH = out.height() * 0.10f
        val pad = max(20f, max(padW, padH))
        out.inset(-pad, -pad)
    }

    private fun canAppendStrokes(page: PageContent, rev: Int, bmpW: Int, bmpH: Int): Boolean {
        if (page !== lastPage || lastStrokeCount < 0) return false
        val bmp = cachedBitmap ?: return false
        if (bmp.width != bmpW || bmp.height != bmpH) return false
        if (hasWorldBoundsChangedSignificantly(cachedWorldMapRect, worldMapRect)) return false
        if (pendingImageNames.isNotEmpty()) return false
        val strokeCount = page.strokes.size
        if (strokeCount <= lastStrokeCount) return false
        if (lastStrokeCount > 0 && page.strokes[lastStrokeCount - 1] !== lastStroke) return false
        if (page.texts.size != lastTextCount || page.images.size != lastImageCount) return false
        if (rev != lastRevision + (strokeCount - lastStrokeCount)) return false
        return (strokeCount > BOUNDS_ONLY_STROKE_COUNT) == (lastStrokeCount > BOUNDS_ONLY_STROKE_COUNT)
    }

    private fun appendStrokes(page: PageContent, bmpW: Int, bmpH: Int) {
        val canvas = cachedCanvas ?: return
        val strokes = page.strokes
        val world = cachedWorldMapRect
        val rw = max(1f, world.width())
        val rh = max(1f, world.height())
        val scale = minOf(bmpW / rw, bmpH / rh)
        val ox = (bmpW - rw * scale) * 0.5f - world.left * scale
        val oy = (bmpH - rh * scale) * 0.5f - world.top * scale
        drawStrokeRange(canvas, strokes, lastStrokeCount, strokes.size, strokes.size > BOUNDS_ONLY_STROKE_COUNT, scale, ox, oy)
    }

    private fun recordDrawState(page: PageContent?) {
        if (page == null) {
            lastStrokeCount = -1
            lastStroke = null
            return
        }
        lastStrokeCount = page.strokes.size
        lastStroke = page.strokes.lastOrNull()
        lastTextCount = page.texts.size
        lastImageCount = page.images.size
    }

    private fun drawStrokeRange(
        canvas: Canvas,
        strokes: List<StrokeItem>,
        from: Int,
        to: Int,
        boundsOnly: Boolean,
        scale: Float,
        ox: Float,
        oy: Float
    ) {
        for (i in from until to) {
            val stroke = strokes[i]
            if (!stroke.worldBounds(strokeBounds)) continue
            val pts = if (boundsOnly) null else stroke.worldPoints()
            if (pts == null || pts.size < 4) {
                val l = strokeBounds.left * scale + ox
                val t = strokeBounds.top * scale + oy
                val r = strokeBounds.right * scale + ox
                val b = strokeBounds.bottom * scale + oy
                canvas.drawRect(l, t, r, b, strokePaint)
                continue
            }
            val ptCount = pts.size
            var px = pts[0] * scale + ox
            var py = pts[1] * scale + oy
            var j = 2
            while (j < ptCount) {
                val nx = pts[j] * scale + ox
                val ny = pts[j + 1] * scale + oy
                val dx = nx - px
                val dy = ny - py
                if (j + 2 >= ptCount || dx * dx + dy * dy >= MIN_SEGMENT_PX_SQ) {
                    addSegment(canvas, px, py, nx, ny)
                    px = nx
                    py = ny
                }
                j += 2
            }
        }
        flushSegments(canvas)
    }

    private fun addSegment(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        if (segmentCount == segmentBuf.size) flushSegments(canvas)
        segmentBuf[segmentCount] = x0
        segmentBuf[segmentCount + 1] = y0
        segmentBuf[segmentCount + 2] = x1
        segmentBuf[segmentCount + 3] = y1
        segmentCount += 4
    }

    private fun flushSegments(canvas: Canvas) {
        if (segmentCount == 0) return
        canvas.drawLines(segmentBuf, 0, segmentCount, strokePaint)
        segmentCount = 0
    }

    private fun updateCachedBitmap(cv: NoteCanvasView, bmpW: Int, bmpH: Int, world: RectF) {
        if (bmpW <= 0 || bmpH <= 0) return
        var bmp = cachedBitmap
        if (bmp == null || bmp.width != bmpW || bmp.height != bmpH) {
            bmp?.recycle()
            bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            cachedBitmap = bmp
            cachedCanvas = Canvas(bmp)
        }
        val canvas = cachedCanvas ?: return
        bmp.eraseColor(0)

        pendingImageNames.clear()
        pendingImageSides.clear()

        val page = cv.getPage() ?: return
        val strokes = page.strokes
        val texts = page.texts
        val images = page.images
        if (strokes.isEmpty() && texts.isEmpty() && images.isEmpty()) return

        val rw = max(1f, world.width())
        val rh = max(1f, world.height())
        val scale = minOf(bmpW / rw, bmpH / rh)
        val scaledW = rw * scale
        val scaledH = rh * scale
        val ox = (bmpW - scaledW) * 0.5f - world.left * scale
        val oy = (bmpH - scaledH) * 0.5f - world.top * scale

        if (images.isNotEmpty()) {
            worldToBitmapMatrix.setScale(scale, scale)
            worldToBitmapMatrix.postTranslate(ox, oy)
            val activeProvider = if (imageProvider != null) trackingProvider else null
            ImageDraw.drawAll(
                canvas,
                images,
                worldToBitmapMatrix,
                scale,
                activeProvider,
                imagePaint,
                imagePlaceholderPaint,
                tmpMatrix
            )
        }

        drawStrokeRange(canvas, strokes, 0, strokes.size, strokes.size > BOUNDS_ONLY_STROKE_COUNT, scale, ox, oy)

        val textCount = texts.size
        for (i in 0 until textCount) {
            val text = texts[i]
            text.worldBounds(strokeBounds)
            val l = strokeBounds.left * scale + ox
            val t = strokeBounds.top * scale + oy
            val r = strokeBounds.right * scale + ox
            val b = strokeBounds.bottom * scale + oy
            canvas.drawRect(l, t, r, b, textPaint)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refresh()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cv = canvasView ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val mapW = w - 2f * padPx
        val mapH = h - 2f * padPx
        if (mapW <= 0f || mapH <= 0f) return

        cachedBitmap?.let { bmp ->
            canvas.drawBitmap(bmp, padPx, padPx, null)
        }

        val world = cachedWorldMapRect
        if (world.isEmpty) return

        val rw = max(1f, world.width())
        val rh = max(1f, world.height())
        val scale = minOf(mapW / rw, mapH / rh)
        val scaledW = rw * scale
        val scaledH = rh * scale
        val ox = padPx + (mapW - scaledW) * 0.5f - world.left * scale
        val oy = padPx + (mapH - scaledH) * 0.5f - world.top * scale

        val cvW = cv.width
        val cvH = cv.height
        if (cvW > 0 && cvH > 0) {
            cv.viewport.visibleWorld(cvW, cvH, viewRect)
        } else {
            viewRect.set(world)
        }

        val vl = viewRect.left * scale + ox
        val vt = viewRect.top * scale + oy
        val vr = viewRect.right * scale + ox
        val vb = viewRect.bottom * scale + oy
        viewportMapRect.set(vl, vt, vr, vb)

        canvas.drawRect(viewportMapRect, viewportFillPaint)
        canvas.drawRect(viewportMapRect, viewportStrokePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cv = canvasView ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                handleTouchAt(event.x, event.y, cv)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTouchAt(x: Float, y: Float, cv: NoteCanvasView) {
        val w = width
        val h = height
        val mapW = w - 2f * padPx
        val mapH = h - 2f * padPx
        if (mapW <= 0f || mapH <= 0f) return

        val world = cachedWorldMapRect
        if (world.isEmpty) return

        val rw = max(1f, world.width())
        val rh = max(1f, world.height())
        val scale = minOf(mapW / rw, mapH / rh)
        if (scale <= 0f) return

        val scaledW = rw * scale
        val scaledH = rh * scale
        val ox = padPx + (mapW - scaledW) * 0.5f - world.left * scale
        val oy = padPx + (mapH - scaledH) * 0.5f - world.top * scale

        val wx = (x - ox) / scale
        val wy = (y - oy) / scale

        cv.centerWorldOn(wx, wy)
    }
}
