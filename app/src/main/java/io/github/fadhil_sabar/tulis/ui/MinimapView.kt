package io.github.fadhil_sabar.tulis.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.fadhil_sabar.tulis.canvas.NoteCanvasView
import io.github.fadhil_sabar.tulis.canvas.PalmRejectionPolicy
import io.github.fadhil_sabar.tulis.ink.StrokeItem
import io.github.fadhil_sabar.tulis.model.ImageDraw
import io.github.fadhil_sabar.tulis.model.ImageProvider
import io.github.fadhil_sabar.tulis.model.PageContent
import kotlin.math.roundToInt

private const val BOUNDS_ONLY_STROKE_COUNT = 3000
private const val MIN_SEGMENT_PX_SQ = 0.5625f
private val DEFAULT_VIEW_WORLD = WorldRect(-500f, -500f, 500f, 500f)

class MinimapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val canvasLayoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (r - l != or - ol || b - t != ob - ot) {
            refreshInternal(layoutChanged = true)
        }
    }

    private var observedCanvasView: NoteCanvasView? = null

    var canvasView: NoteCanvasView? = null
        set(value) {
            if (field !== value) {
                detachCanvasListener()
                field = value
                lastRevision = -1
                lastPage = null
                boundsPage = null
                boundsRevision = -1
                cachedContentWorld = null
                currentProjection = null
                lastStrokeCount = -1
                lastStroke = null
                lastTextCount = 0
                lastImageCount = 0
                if (isGestureActive) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                clearGesture()
                if (isAttachedToWindow) {
                    attachCanvasListener()
                }
                refreshInternal(layoutChanged = true)
            }
        }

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
    private val padPxInt = (6f * density).roundToInt()
    private val touchSlopSq = ViewConfiguration.get(context).scaledTouchSlop.toFloat().let { it * it }

    private val contentBounds = RectF()
    private val strokeBounds = RectF()
    private val viewRect = RectF()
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
    private var currentProjection: MinimapProjection? = null
    private var lastRevision = -1
    private var lastPage: PageContent? = null
    private var boundsPage: PageContent? = null
    private var boundsRevision = -1
    private var cachedContentWorld: WorldRect? = null
    private val segmentBuf = FloatArray(4096)
    private var segmentCount = 0
    private var lastStrokeCount = -1
    private var lastStroke: StrokeItem? = null
    private var lastTextCount = 0
    private var lastImageCount = 0
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var gestureProjection: MinimapProjection? = null
    private var downX = 0f
    private var downY = 0f
    private var hasDragged = false

    private val isGestureActive: Boolean
        get() = activePointerId != MotionEvent.INVALID_POINTER_ID

    init {
        background = bgDrawable
        contentDescription = "Peta mini, ketuk atau seret untuk berpindah"
        isFocusable = false
    }

    private fun attachCanvasListener() {
        val cv = canvasView ?: return
        if (observedCanvasView === cv) return
        detachCanvasListener()
        cv.addOnLayoutChangeListener(canvasLayoutListener)
        observedCanvasView = cv
    }

    private fun detachCanvasListener() {
        observedCanvasView?.removeOnLayoutChangeListener(canvasLayoutListener)
        observedCanvasView = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachCanvasListener()
    }

    override fun onDetachedFromWindow() {
        detachCanvasListener()
        if (isGestureActive) {
            clearGesture()
        }
        super.onDetachedFromWindow()
    }

    fun refresh() {
        refreshInternal(layoutChanged = false)
    }

    private fun refreshInternal(layoutChanged: Boolean) {
        if (isGestureActive) {
            invalidate()
            return
        }
        val cv = canvasView ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val mapW = w - 2 * padPxInt
        val mapH = h - 2 * padPxInt
        if (mapW <= 0 || mapH <= 0) return

        val cvW = cv.width
        val cvH = cv.height
        val viewWorld = if (cvW > 0 && cvH > 0) {
            cv.viewport.visibleWorld(cvW, cvH, viewRect)
            WorldRect(viewRect.left, viewRect.top, viewRect.right, viewRect.bottom)
        } else {
            DEFAULT_VIEW_WORLD
        }

        val page = cv.getPage()
        val currentRev = page?.revision ?: 0
        val pageChanged = page !== boundsPage
        val oldContentWorld = cachedContentWorld
        val newContentWorld = updateContentBounds(page, currentRev)
        val contentShrank = oldContentWorld != null &&
            (newContentWorld == null || !newContentWorld.contains(oldContentWorld))

        val targetWorld = MinimapProjection.computeTargetWorldBounds(
            previousWorld = currentProjection?.world,
            contentBounds = newContentWorld,
            viewportRect = viewWorld,
            pageChanged = pageChanged,
            contentShrank = contentShrank,
            layoutChanged = layoutChanged
        )

        val prevProj = currentProjection
        val projLeft = padPxInt.toFloat()
        val projTop = padPxInt.toFloat()
        val proj = if (
            prevProj != null &&
            prevProj.mapW == mapW &&
            prevProj.mapH == mapH &&
            prevProj.mapLeft == projLeft &&
            prevProj.mapTop == projTop &&
            prevProj.world == targetWorld
        ) {
            prevProj
        } else {
            MinimapProjection.create(targetWorld, projLeft, projTop, mapW, mapH) ?: return
        }

        val projectionChanged = prevProj !== proj
        val bmp = cachedBitmap
        val sizeChanged = bmp == null || bmp.width != mapW || bmp.height != mapH
        var needsRedraw = sizeChanged ||
            page !== lastPage ||
            currentRev != lastRevision ||
            projectionChanged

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

        currentProjection = proj

        if (needsRedraw) {
            if (page != null && canAppendStrokes(page, currentRev, proj, projectionChanged)) {
                appendStrokes(page, proj)
            } else {
                updateCachedBitmap(cv, proj)
            }
            lastRevision = currentRev
            lastPage = page
            recordDrawState(page)
        }

        invalidate()
    }

    private fun updateContentBounds(page: PageContent?, pageRevision: Int): WorldRect? {
        if (page === boundsPage && pageRevision == boundsRevision) {
            return cachedContentWorld
        }
        var hasContent = false
        if (page != null) {
            val strokes = page.strokes
            for (i in 0 until strokes.size) {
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
            for (i in 0 until texts.size) {
                texts[i].worldBounds(strokeBounds)
                if (!hasContent) {
                    contentBounds.set(strokeBounds)
                    hasContent = true
                } else {
                    contentBounds.union(strokeBounds)
                }
            }
            val images = page.images
            for (i in 0 until images.size) {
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
        val result = if (hasContent) {
            WorldRect(contentBounds.left, contentBounds.top, contentBounds.right, contentBounds.bottom)
        } else {
            null
        }
        cachedContentWorld = result
        boundsPage = page
        boundsRevision = pageRevision
        return result
    }

    private fun canAppendStrokes(
        page: PageContent,
        rev: Int,
        proj: MinimapProjection,
        projectionChanged: Boolean
    ): Boolean {
        if (page !== lastPage || lastStrokeCount < 0) return false
        val bmp = cachedBitmap ?: return false
        if (bmp.width != proj.mapW || bmp.height != proj.mapH) return false
        if (projectionChanged) return false
        if (pendingImageNames.isNotEmpty()) return false
        val strokeCount = page.strokes.size
        if (strokeCount <= lastStrokeCount) return false
        if (lastStrokeCount > 0 && page.strokes[lastStrokeCount - 1] !== lastStroke) return false
        if (page.texts.size != lastTextCount || page.images.size != lastImageCount) return false
        if (rev != lastRevision + (strokeCount - lastStrokeCount)) return false
        return (strokeCount > BOUNDS_ONLY_STROKE_COUNT) == (lastStrokeCount > BOUNDS_ONLY_STROKE_COUNT)
    }

    private fun appendStrokes(page: PageContent, proj: MinimapProjection) {
        val canvas = cachedCanvas ?: return
        val strokes = page.strokes
        drawStrokeRange(
            canvas,
            strokes,
            lastStrokeCount,
            strokes.size,
            strokes.size > BOUNDS_ONLY_STROKE_COUNT,
            proj
        )
    }

    private fun recordDrawState(page: PageContent?) {
        if (page == null) {
            lastStrokeCount = -1
            lastStroke = null
            lastTextCount = 0
            lastImageCount = 0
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
        proj: MinimapProjection
    ) {
        for (i in from until to) {
            val stroke = strokes[i]
            if (!stroke.worldBounds(strokeBounds)) continue
            val pts = if (boundsOnly) null else stroke.worldPoints()
            if (pts == null || pts.size < 4) {
                val l = proj.worldToBitmapX(strokeBounds.left)
                val t = proj.worldToBitmapY(strokeBounds.top)
                val r = proj.worldToBitmapX(strokeBounds.right)
                val b = proj.worldToBitmapY(strokeBounds.bottom)
                canvas.drawRect(l, t, r, b, strokePaint)
                continue
            }
            val ptCount = pts.size
            var px = proj.worldToBitmapX(pts[0])
            var py = proj.worldToBitmapY(pts[1])
            var j = 2
            while (j < ptCount) {
                val nx = proj.worldToBitmapX(pts[j])
                val ny = proj.worldToBitmapY(pts[j + 1])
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

    private fun updateCachedBitmap(cv: NoteCanvasView, proj: MinimapProjection) {
        val bmpW = proj.mapW
        val bmpH = proj.mapH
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

        if (images.isNotEmpty()) {
            worldToBitmapMatrix.setScale(proj.scale, proj.scale)
            worldToBitmapMatrix.postTranslate(proj.bitmapOx, proj.bitmapOy)
            val activeProvider = if (imageProvider != null) trackingProvider else null
            ImageDraw.drawAll(
                canvas,
                images,
                worldToBitmapMatrix,
                proj.scale,
                activeProvider,
                imagePaint,
                imagePlaceholderPaint,
                tmpMatrix
            )
        }

        drawStrokeRange(canvas, strokes, 0, strokes.size, strokes.size > BOUNDS_ONLY_STROKE_COUNT, proj)

        val textCount = texts.size
        for (i in 0 until textCount) {
            val text = texts[i]
            text.worldBounds(strokeBounds)
            val l = proj.worldToBitmapX(strokeBounds.left)
            val t = proj.worldToBitmapY(strokeBounds.top)
            val r = proj.worldToBitmapX(strokeBounds.right)
            val b = proj.worldToBitmapY(strokeBounds.bottom)
            canvas.drawRect(l, t, r, b, textPaint)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshInternal(layoutChanged = w != oldw || h != oldh)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cv = canvasView ?: return
        val proj = if (isGestureActive) gestureProjection else currentProjection
        proj ?: return

        val saveCount = canvas.save()
        canvas.clipRect(proj.mapLeft, proj.mapTop, proj.mapRight, proj.mapBottom)

        cachedBitmap?.let { bmp ->
            if (bmp.width == proj.mapW && bmp.height == proj.mapH) {
                canvas.drawBitmap(bmp, proj.mapLeft, proj.mapTop, null)
            }
        }

        val cvW = cv.width
        val cvH = cv.height
        if (cvW > 0 && cvH > 0) {
            cv.viewport.visibleWorld(cvW, cvH, viewRect)
        } else {
            viewRect.set(proj.world.left, proj.world.top, proj.world.right, proj.world.bottom)
        }

        viewportMapRect.set(
            proj.worldToViewX(viewRect.left),
            proj.worldToViewY(viewRect.top),
            proj.worldToViewX(viewRect.right),
            proj.worldToViewY(viewRect.bottom)
        )

        canvas.drawRect(viewportMapRect, viewportFillPaint)
        canvas.drawRect(viewportMapRect, viewportStrokePaint)
        canvas.restoreToCount(saveCount)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cv = canvasView ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = event.actionIndex
                if (cv.shouldRejectPalm(event, idx)) {
                    return false
                }
                if (isGestureActive) {
                    endGesture()
                }
                val proj = currentProjection ?: return false
                activePointerId = event.getPointerId(idx)
                gestureProjection = proj
                downX = event.getX(idx)
                downY = event.getY(idx)
                hasDragged = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!isGestureActive) return false
                val activeIdx = event.findPointerIndex(activePointerId)
                if (activeIdx < 0 || cv.shouldRejectPalm(event, activeIdx)) {
                    endGesture()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isGestureActive) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0 || cv.shouldRejectPalm(event, idx)) {
                    endGesture()
                    return true
                }
                val proj = gestureProjection ?: run {
                    endGesture()
                    return true
                }
                val x = event.getX(idx)
                val y = event.getY(idx)
                if (!hasDragged) {
                    val dx = x - downX
                    val dy = y - downY
                    if (dx * dx + dy * dy > touchSlopSq) {
                        hasDragged = true
                    }
                }
                if (hasDragged) {
                    handleTouchAt(x, y, cv, proj)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (!isGestureActive) return false
                val actionIdx = event.actionIndex
                val upId = event.getPointerId(actionIdx)
                val activeIdx = event.findPointerIndex(activePointerId)
                if (upId == activePointerId) {
                    if (!isCanceled(event) && !hasDragged && !cv.shouldRejectPalm(event, actionIdx)) {
                        gestureProjection?.let {
                            handleTouchAt(event.getX(actionIdx), event.getY(actionIdx), cv, it)
                        }
                    }
                    endGesture()
                } else if (
                    activeIdx < 0 ||
                    cv.shouldRejectPalm(event, activeIdx) ||
                    (isCanceled(event) &&
                        PalmRejectionPolicy.isFingerOrUnknownTool(event.getToolType(actionIdx)) &&
                        PalmRejectionPolicy.isFingerOrUnknownTool(event.getToolType(activeIdx)))
                ) {
                    endGesture()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isGestureActive) return super.onTouchEvent(event)
                val idx = event.findPointerIndex(activePointerId)
                if (!isCanceled(event) && !hasDragged && idx >= 0 && !cv.shouldRejectPalm(event, idx)) {
                    gestureProjection?.let {
                        handleTouchAt(event.getX(idx), event.getY(idx), cv, it)
                    }
                }
                endGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isGestureActive) {
                    endGesture()
                    return true
                }
                return super.onTouchEvent(event)
            }
        }
        return super.onTouchEvent(event)
    }

    private fun isCanceled(event: MotionEvent): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.flags and MotionEvent.FLAG_CANCELED) != 0

    private fun clearGesture() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        gestureProjection = null
        hasDragged = false
    }

    private fun endGesture() {
        val wasActive = isGestureActive
        clearGesture()
        parent?.requestDisallowInterceptTouchEvent(false)
        if (wasActive) {
            refresh()
        }
    }

    private fun handleTouchAt(x: Float, y: Float, cv: NoteCanvasView, proj: MinimapProjection) {
        val wx = proj.viewToClampedWorldX(x)
        val wy = proj.viewToClampedWorldY(y)
        if (!wx.isFinite() || !wy.isFinite()) return
        cv.centerWorldOn(wx, wy)
    }
}
