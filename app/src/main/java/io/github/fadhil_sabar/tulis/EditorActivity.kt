package io.github.fadhil_sabar.tulis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.fadhil_sabar.tulis.canvas.CanvasListener
import io.github.fadhil_sabar.tulis.canvas.ImageCache
import io.github.fadhil_sabar.tulis.canvas.NoteCanvasView
import io.github.fadhil_sabar.tulis.export.ExportJob
import io.github.fadhil_sabar.tulis.export.ExportOptions
import io.github.fadhil_sabar.tulis.export.Exporter
import io.github.fadhil_sabar.tulis.model.NoteMode
import io.github.fadhil_sabar.tulis.model.NotebookMeta
import io.github.fadhil_sabar.tulis.model.PageContent
import io.github.fadhil_sabar.tulis.model.PageOrientation
import io.github.fadhil_sabar.tulis.model.PageStack
import io.github.fadhil_sabar.tulis.model.pageH
import io.github.fadhil_sabar.tulis.model.pageW
import io.github.fadhil_sabar.tulis.model.TextItem
import io.github.fadhil_sabar.tulis.model.Tool
import io.github.fadhil_sabar.tulis.shape.ShapeKind
import io.github.fadhil_sabar.tulis.storage.ImageStore
import io.github.fadhil_sabar.tulis.storage.NotebookRepository
import io.github.fadhil_sabar.tulis.storage.PageLoadResult
import io.github.fadhil_sabar.tulis.ui.ExportProgressDialog
import io.github.fadhil_sabar.tulis.ui.Fonts
import io.github.fadhil_sabar.tulis.ui.Icon
import io.github.fadhil_sabar.tulis.ui.IconView
import io.github.fadhil_sabar.tulis.ui.MinimapView
import io.github.fadhil_sabar.tulis.ui.Palette
import io.github.fadhil_sabar.tulis.ui.SketchDrawable
import io.github.fadhil_sabar.tulis.ui.SketchSlider
import io.github.fadhil_sabar.tulis.ui.TapAction
import io.github.fadhil_sabar.tulis.ui.UiPrefs
import io.github.fadhil_sabar.tulis.ui.UndoBar
import io.github.fadhil_sabar.tulis.ui.showExportDialog
import io.github.fadhil_sabar.tulis.ui.showGestureSettingsDialog
import io.github.fadhil_sabar.tulis.ui.showPaperDialog
import kotlin.math.abs

class EditorActivity : Activity() {

    enum class ToolDock { TOP, BOTTOM, LEFT, RIGHT }

    companion object {
        const val EXTRA_ID = "id"
        private const val REQ_EXPORT = 7001
        private const val REQ_EXPORT_DIR = 7002
        private const val REQ_IMAGE = 7003
        private const val KEY_PENDING_IMAGE = "pending_image_uri"
    }

    private lateinit var repo: NotebookRepository
    private var meta: NotebookMeta? = null
    private var notebookId: String = ""

    private lateinit var rootLayout: FrameLayout
    private lateinit var canvasView: NoteCanvasView
    private lateinit var topBar: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var btnUndo: IconView
    private lateinit var btnRedo: IconView

    private var chipCenter: View? = null
    private var chipZoom: TextView? = null
    private var tabletZoomPill: TextView? = null
    private var tabletPagePill: TextView? = null
    private var minimapView: MinimapView? = null

    private var pageBar: LinearLayout? = null
    private var btnPrevPage: IconView? = null
    private var btnNextPage: IconView? = null
    private var pageIndicator: TextView? = null
    private var btnAddPage: View? = null
    private var btnDeletePage: View? = null
    private var tabletBtnDeletePage: View? = null

    private var bottomToolbar: View? = null
    private var toolScrollView: View? = null
    private val toolButtons = mutableMapOf<Tool, View>()
    private val toolDots = mutableMapOf<Tool, View>()

    private var tabletPageRail: View? = null
    private var tabletSidePanel: View? = null
    private var tabletToolPanel: View? = null
    private var tabletBottomRow: LinearLayout? = null
    private var tabletToolDock: ToolDock = ToolDock.TOP
    private var tabletRailList: ListView? = null
    private var tabletRailPageCount = -1
    private var tabletRailGeneration = -1
    private var tabletRailCurrentIndex = -1
    private val thumbnailTokens = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private var nextThumbnailToken = 0L
    private var tabletSideColorViews = mutableMapOf<Int, View>()
    private var tabletSideSlider: SketchSlider? = null
    private var tabletSideSwitchBtn: FrameLayout? = null
    private var tabletSideKnob: View? = null
    private var phoneSwitchBtn: FrameLayout? = null
    private var phoneSwitchKnob: View? = null
    private var tabletStrokePreview: View? = null
    private var tabletSelectChips: SelectFilterChips? = null
    private var phoneSelectChips: SelectFilterChips? = null
    private var tabletSideTitle: TextView? = null
    private var tabletSidePanelStrip: View? = null
    private var tabletSidePanelFull: View? = null
    private var isPanelCollapsed: Boolean = false
    private var isRailHidden: Boolean = false
    private var isMetaDirty: Boolean = false
    private var isCurrentPageLoadFailed = false
    private val thumbMemoryCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    private val thumbExecutor = java.util.concurrent.Executors.newFixedThreadPool(2)

    private var activeTool: Tool = Tool.PEN
    private var previousTool: Tool? = null
    private var eraserReturnTool: Tool? = null
    private var activeColor: Int = Palette.INK
    private var activeStrokeWidth: Float = 4f
    private var fingerCanDraw: Boolean = true

    private var penWidth = 4f
    private var markerWidth = 8f
    private var highlighterWidth = 20f
    private var shapeWidth = 4f

    private var penColor = Palette.INK
    private var markerColor = Palette.INK
    private var highlighterColor = Palette.YELLOW
    private var shapeColor = Palette.INK
    private var snapShapes = true
    private var tabletShapePicker: LinearLayout? = null

    private var currentPageIndex: Int = 0
    private var pageLoadToken: Int = 0
    private var lastSavedRevision: Int = -1
    private var pageStack: PageStack? = null
    private val loadingPages = mutableSetOf<Int>()
    private val pendingPageEvictions = mutableSetOf<PageContent>()
    @Volatile private var pageWindowFirst = 0
    @Volatile private var pageWindowLast = -1
    @Volatile private var pageStructureGeneration = 0
    private var saveFailureShown = false
    private var pageSaveFailed = false
    private var metaSaveFailed = false
    private var saveRetryDelayMs = 1000L
    private var isPageMutationPending = false
    private val inFlightPageRevisions = java.util.IdentityHashMap<PageContent, Int>()
    private val failedPageSaves = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<PageContent, Boolean>())
    private var isExitSavePending = false
    private var exitSaveCompleted = false
    private var skipSavingOnExit = false
    private var pendingThumbnailRenders = 0
    private var exitBarrierScheduled = false
    private var lastZoomPct: Int = -1
    private var pillZoomPct: Int = -1

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isAutosavePending = false
    private val autosaveRunnable = Runnable {
        if (canvasView.hasPendingShape()) {
            scheduleAutosave()
        } else {
            flushAutosave(immediateThumb = false)
        }
    }
    private val saveRetryRunnable = Runnable {
        saveRetryDelayMs = (saveRetryDelayMs * 2).coerceAtMost(30_000L)
        flushAutosave(immediateThumb = false)
    }
    private val saveMetaRunnable = Runnable { writeMeta() }

    private var optionsPopup: PopupWindow? = null

    private val isTablet: Boolean
        get() = UiPrefs.physicalWidthDp(this) >= 840f

    private val isPhoneLandscape: Boolean
        get() = !isTablet && UiPrefs.physicalHeightDp(this) < 500f

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(UiPrefs.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repo = NotebookRepository(this)
        notebookId = intent.getStringExtra(EXTRA_ID) ?: ""
        if (notebookId.isEmpty()) {
            finish()
            return
        }

        meta = repo.loadMeta(notebookId)
        val currentMeta = meta
        if (currentMeta == null) {
            finish()
            return
        }

        val prefs = getSharedPreferences("tulis_prefs", MODE_PRIVATE)
        fingerCanDraw = prefs.getBoolean("finger_draws", true)
        penWidth = prefs.getFloat("width_pen", 4f).coerceIn(1f, 16f)
        markerWidth = prefs.getFloat("width_marker", 8f).coerceIn(2f, 28f)
        highlighterWidth = prefs.getFloat("width_highlighter", 20f).coerceIn(6f, 48f)
        shapeWidth = prefs.getFloat("width_shape", 4f).coerceIn(1f, 16f)
        penColor = prefs.getInt("color_pen", Palette.INK)
        markerColor = prefs.getInt("color_marker", Palette.INK)
        highlighterColor = prefs.getInt("color_highlighter", Palette.YELLOW)
        shapeColor = prefs.getInt("color_shape", Palette.INK)
        snapShapes = prefs.getBoolean("snap_shapes", true)
        isPanelCollapsed = prefs.getBoolean("panel_collapsed", false)
        isRailHidden = prefs.getBoolean("rail_hidden", false)
        tabletToolDock = try {
            ToolDock.valueOf(prefs.getString("tool_dock", ToolDock.TOP.name) ?: ToolDock.TOP.name)
        } catch (_: Exception) {
            ToolDock.TOP
        }

        currentPageIndex = if (currentMeta.mode == NoteMode.PAGED) {
            currentMeta.lastPage.coerceIn(0, (currentMeta.pageCount - 1).coerceAtLeast(0))
        } else {
            0
        }

        activeStrokeWidth = getWidthForTool(activeTool)

        buildUi(currentMeta)
        canvasView.shapeKind = runCatching {
            ShapeKind.valueOf(prefs.getString("shape_kind", ShapeKind.RECT.name) ?: ShapeKind.RECT.name)
        }.getOrDefault(ShapeKind.RECT)
        canvasView.snapShapes = snapShapes
        applyToolSelection(Tool.PEN)

        if (currentMeta.mode == NoteMode.INFINITE) {
            canvasView.viewport.set(currentMeta.vpScale, currentMeta.vpTx, currentMeta.vpTy)
            updateZoomIndicator()
            loadPage(currentPageIndex)
        } else {
            val pw = currentMeta.orientation.pageW
            val ph = currentMeta.orientation.pageH
            val s = PageStack(currentMeta.pageCount, pw, ph, PageStack.GAP)
            pageStack = s
            canvasView.setPageSize(pw, ph)
            canvasView.setStack(s)
            val windowStart = (currentPageIndex - 1).coerceAtLeast(0)
            val windowEnd = (currentPageIndex + 1).coerceAtMost(currentMeta.pageCount - 1)
            pageWindowFirst = windowStart
            pageWindowLast = windowEnd
            for (idx in (windowStart..windowEnd).sortedBy { abs(it - currentPageIndex) }) {
                requestPagedPageLoad(idx, s)
            }
            canvasView.post {
                canvasView.scrollToPage(currentMeta.lastPage)
            }
        }
        repo.gcImagesAsync(notebookId)

        savedInstanceState?.getString(KEY_PENDING_IMAGE)?.let { saved ->
            val uri = android.net.Uri.parse(saved)
            pendingImageUri = uri
            insertImageFromUri(uri)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        optionsPopup?.dismiss()
        val m = meta ?: return
        toolButtons.clear()
        toolDots.clear()
        tabletSideColorViews.clear()
        tabletSideSlider = null
        tabletPageRail = null
        tabletSidePanel = null
        tabletToolPanel = null
        tabletBottomRow = null
        tabletRailList = null
        tabletRailPageCount = -1
        tabletRailGeneration = -1
        tabletRailCurrentIndex = -1
        tabletBtnDeletePage = null
        tabletSideSwitchBtn = null
        tabletSideKnob = null
        tabletStrokePreview = null
        tabletSideTitle = null
        tabletSidePanelStrip = null
        tabletSidePanelFull = null
        chipCenter = null
        chipZoom = null
        tabletZoomPill = null
        tabletPagePill = null
        minimapView = null
        pageBar = null
        bottomToolbar = null
        toolScrollView = null

        buildUi(m)
        applyToolSelection(activeTool)
        updateUndoRedoState()
        if (m.mode == NoteMode.INFINITE) {
            updateZoomIndicator()
        } else {
            canvasView.setPageSize(m.orientation.pageW, m.orientation.pageH)
            canvasView.setStack(pageStack)
            updatePageIndicator()
            if (!canvasView.hasMovedViewport) {
                canvasView.fitPage()
            }
        }
    }

    private fun dp(v: Float): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    }

    private fun toolLabelSp(baseSp: Float): Float {
        val scale = resources.configuration.fontScale.coerceAtMost(1.3f)
        return (baseSp * scale) / resources.configuration.fontScale
    }

    private fun widthRangeForTool(t: Tool): FloatArray {
        return when (t) {
            Tool.PEN, Tool.SHAPE -> floatArrayOf(1f, 16f, 0.5f, 4f)
            Tool.MARKER -> floatArrayOf(2f, 28f, 1f, 8f)
            Tool.HIGHLIGHTER -> floatArrayOf(6f, 48f, 1f, 20f)
            else -> floatArrayOf(1f, 16f, 0.5f, 4f)
        }
    }

    private fun getWidthForTool(t: Tool): Float {
        return when (t) {
            Tool.PEN -> penWidth
            Tool.SHAPE -> shapeWidth
            Tool.MARKER -> markerWidth
            Tool.HIGHLIGHTER -> highlighterWidth
            else -> 4f
        }
    }

    private fun setWidthForTool(t: Tool, w: Float) {
        val range = widthRangeForTool(t)
        val clamped = w.coerceIn(range[0], range[1])
        when (t) {
            Tool.PEN -> penWidth = clamped
            Tool.SHAPE -> shapeWidth = clamped
            Tool.MARKER -> markerWidth = clamped
            Tool.HIGHLIGHTER -> highlighterWidth = clamped
            else -> {}
        }
    }

    private fun getColorForTool(t: Tool): Int {
        return when (t) {
            Tool.PEN -> penColor
            Tool.SHAPE -> shapeColor
            Tool.MARKER -> markerColor
            Tool.HIGHLIGHTER -> highlighterColor
            else -> activeColor
        }
    }

    private fun setColorForTool(t: Tool, c: Int) {
        val key = when (t) {
            Tool.PEN -> { penColor = c; "color_pen" }
            Tool.SHAPE -> { shapeColor = c; "color_shape" }
            Tool.MARKER -> { markerColor = c; "color_marker" }
            Tool.HIGHLIGHTER -> { highlighterColor = c; "color_highlighter" }
            else -> null
        }
        if (key != null) {
            getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putInt(key, c).apply()
        }
    }

    private fun buildUi(m: NotebookMeta) {
        rootLayout = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(if (m.mode == NoteMode.PAGED) Palette.DESK else Palette.CANVAS)
        }

        canvasView = NoteCanvasView(this).apply {
            mode = m.mode
            tool = activeTool
            colorArgb = activeColor
            widthWorld = activeStrokeWidth
            fingerDraws = fingerCanDraw
            fitWholePage = false
            onStylusDetected = {
                if (fingerCanDraw) {
                    fingerCanDraw = false
                    canvasView.fingerDraws = false
                    getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("finger_draws", false).apply()
                    updateSwitchUi(false)
                    Toast.makeText(this@EditorActivity, "Stylus terdeteksi, jari untuk geser", Toast.LENGTH_SHORT).show()
                }
            }
            listener = object : CanvasListener {
                override fun onContentChanged() {
                    if (isCurrentPageLoadFailed) return
                    isMetaDirty = true
                    scheduleAutosave()
                    minimapView?.refresh()
                }

                override fun onRequestTextEdit(item: TextItem?, wx: Float, wy: Float) {
                    showTextEditDialog(item, wx, wy)
                }

                override fun onHistoryChanged() {
                    updateUndoRedoState()
                }

                override fun onMultiFingerTap(fingers: Int): Boolean {
                    performAction(UiPrefs.tapAction(this@EditorActivity, fingers))
                    return true
                }

                override fun onRequestSelectionColor(x: Float, y: Float, current: Int) {
                    showSelectionColorPopover(x, y, current)
                }

                override fun onViewportChanged() {
                    updateZoomIndicator()
                    minimapView?.refresh()
                    saveMeta()
                }

                override fun onVisiblePageChanged(index: Int) {
                    currentPageIndex = index
                    updatePageIndicator()
                    if (isTablet) {
                        refreshTabletPageRail()
                    }
                }

                override fun onPageWindowChanged(first: Int, last: Int) {
                    val s = pageStack ?: return
                    pageWindowFirst = first
                    pageWindowLast = last
                    for (idx in (first..last).sortedBy { abs(it - currentPageIndex) }) {
                        requestPagedPageLoad(idx, s)
                    }
                    val dirtyList = s.dirtyPages().toMap()
                    for (idx in s.residentIndices()) {
                        if (idx < first - 1 || idx > last + 1) {
                            val dirtyPage = dirtyList[idx]
                            if (dirtyPage != null) {
                                pendingPageEvictions.add(dirtyPage)
                                savePageSnapshot(idx, dirtyPage, s)
                            } else {
                                s.evict(idx)
                                canvasView.invalidatePages()
                            }
                        }
                    }
                }
            }
        }
        canvasView.setPaper(m.paperStyle, m.paperSpacing)
        canvasView.imageDir = repo.imageDir(notebookId)

        if (isTablet) {
            buildTabletUi(m)
        } else {
            buildPhoneUi(m)
        }

        setContentView(rootLayout)
        canvasView.isEnabled = !isPageMutationPending && !isCurrentPageLoadFailed
        updateUndoRedoState()
    }

    private fun buildPhoneUi(m: NotebookMeta) {
        if (isPhoneLandscape) {
            val canvasLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                rightMargin = dp(72f)
            }
            rootLayout.addView(canvasView, canvasLp)

            topBar = buildTopBar(m)
            val topBarLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                setMargins(dp(12f), dp(8f), dp(76f), 0)
            }
            rootLayout.addView(topBar, topBarLp)

            if (m.mode == NoteMode.INFINITE) {
                val (cChip, zChip) = buildInfiniteChips()
                chipCenter = cChip
                chipZoom = zChip
                val cLp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START
                ).apply {
                    setMargins(dp(12f), dp(62f), 0, 0)
                }
                rootLayout.addView(cChip, cLp)

                val zLp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(0, dp(62f), dp(84f), 0)
                }
                rootLayout.addView(zChip, zLp)
            }

            val bToolbar = buildBottomToolbar()
            bottomToolbar = bToolbar
            val bottomToolbarLp = FrameLayout.LayoutParams(
                dp(64f),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            ).apply {
                setMargins(0, dp(6f), dp(6f), dp(6f))
            }
            rootLayout.addView(bToolbar, bottomToolbarLp)

            if (m.mode == NoteMode.PAGED) {
                updatePageIndicator()
            }
        } else {
            rootLayout.addView(canvasView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))

            topBar = buildTopBar(m)
            val topBarLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                setMargins(dp(16f), dp(44f), dp(16f), 0)
            }
            rootLayout.addView(topBar, topBarLp)

            if (m.mode == NoteMode.INFINITE) {
                val (cChip, zChip) = buildInfiniteChips()
                chipCenter = cChip
                chipZoom = zChip
                val cLp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START
                ).apply {
                    setMargins(dp(16f), dp(104f), 0, 0)
                }
                rootLayout.addView(cChip, cLp)

                val zLp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(0, dp(104f), dp(16f), 0)
                }
                rootLayout.addView(zChip, zLp)
            }

            val bToolbar = buildBottomToolbar()
            bottomToolbar = bToolbar
            val bottomToolbarLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                setMargins(dp(12f), 0, dp(12f), dp(28f))
            }
            rootLayout.addView(bToolbar, bottomToolbarLp)

            if (m.mode == NoteMode.PAGED) {
                val pBar = buildPageBar(m)
                pageBar = pBar
                val pageBarLp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply {
                    setMargins(dp(16f), 0, dp(16f), dp(112f))
                }
                rootLayout.addView(pBar, pageBarLp)
                updatePageIndicator()
            }
        }
    }

    private fun buildTabletUi(m: NotebookMeta) {
        val panelW = if (isPanelCollapsed) dp(56f) else dp(232f)

        val canvasLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        applyTabletFitInsets(m)
        rootLayout.addView(canvasView, canvasLp)

        topBar = buildTabletTopBar(m)
        val topBarLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(72f),
            Gravity.TOP
        ).apply {
            setMargins(dp(16f), dp(14f), dp(16f), 0)
        }
        rootLayout.addView(topBar, topBarLp)

        if (m.mode == NoteMode.PAGED) {
            val rail = buildTabletPageRail(m)
            tabletPageRail = rail
            rail.visibility = if (isRailHidden) View.GONE else View.VISIBLE
            val railLp = FrameLayout.LayoutParams(
                dp(168f),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START
            ).apply {
                setMargins(if (tabletToolDock == ToolDock.LEFT) dp(108f) else dp(16f), dp(100f), 0, dp(16f))
            }
            rootLayout.addView(rail, railLp)
            refreshTabletPageRail()
        }

        val panel = buildTabletSidePanel(m)
        tabletSidePanel = panel
        val panelLp = FrameLayout.LayoutParams(
            panelW,
            if (isPanelCollapsed) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END
        ).apply {
            setMargins(0, dp(100f), dp(16f), dp(16f))
        }
        rootLayout.addView(panel, panelLp)

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        tabletBottomRow = bottomRow

        if (m.mode == NoteMode.PAGED) {
            val pagePill = TextView(this).apply {
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 4)
                setTextColor(Palette.INK)
                textSize = 18f
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                setPadding(dp(16f), 0, dp(16f), 0)
                minimumHeight = dp(40f)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    canvasView.toggleFitMode()
                }
            }
            tabletPagePill = pagePill
            bottomRow.addView(pagePill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)))
        }

        val zoomPill = TextView(this).apply {
            val pct = (canvasView.viewport.scale * 100f).toInt()
            text = "$pct%"
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 5)
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            minimumHeight = dp(40f)
            isClickable = true
            isFocusable = true
            contentDescription = if (m.mode == NoteMode.INFINITE) {
                "Zoom $pct persen, ketuk untuk mengatur ulang"
            } else {
                "Zoom $pct persen, ketuk untuk beralih mode pas"
            }
            setOnClickListener {
                if (m.mode == NoteMode.INFINITE) {
                    canvasView.viewport.zoomAt(1f / canvasView.viewport.scale, canvasView.width / 2f, canvasView.height / 2f)
                    updateZoomIndicator()
                    minimapView?.refresh()
                    saveMeta()
                } else {
                    canvasView.toggleFitMode()
                }
            }
        }
        tabletZoomPill = zoomPill
        pillZoomPct = -1
        updateZoomIndicator()
        bottomRow.addView(zoomPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)).apply {
            if (m.mode == NoteMode.PAGED) {
                marginStart = dp(8f)
            }
        })

        val bottomRowLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = if (tabletToolDock == ToolDock.BOTTOM) dp(96f) else dp(24f)
        }
        rootLayout.addView(bottomRow, bottomRowLp)

        val toolPanel = buildTabletToolPanel(tabletToolDock)
        tabletToolPanel = toolPanel
        rootLayout.addView(toolPanel, makeTabletToolPanelLayoutParams(tabletToolDock))

        if (m.mode == NoteMode.PAGED) {
            updatePageIndicator()
        }

        if (m.mode == NoteMode.INFINITE && UiPrefs.minimapVisible(this)) {
            val minimap = MinimapView(this).apply {
                canvasView = this@EditorActivity.canvasView
                imageProvider = this@EditorActivity.canvasView.imageProvider()
            }
            minimapView = minimap
            val minimapLp = FrameLayout.LayoutParams(
                dp(160f),
                dp(112f),
                Gravity.BOTTOM or Gravity.START
            ).apply {
                setMargins(dp(16f), 0, 0, dp(16f))
            }
            rootLayout.addView(minimap, minimapLp)
            minimap.refresh()
            updateTabletLayout()
        }
    }

    private fun makeTabletToolPanelLayoutParams(dock: ToolDock): FrameLayout.LayoutParams {
        return when (dock) {
            ToolDock.TOP -> FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(14f)
            }
            ToolDock.BOTTOM -> FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(16f)
            }
            ToolDock.LEFT -> FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            ).apply {
                topMargin = dp(94f)
                bottomMargin = dp(16f)
                marginStart = dp(16f)
            }
            ToolDock.RIGHT -> FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            ).apply {
                topMargin = dp(94f)
                bottomMargin = dp(16f)
                marginEnd = dp(16f)
            }
        }
    }

    private fun applyTabletFitInsets(m: NotebookMeta) {
        val railOffset = if (tabletToolDock == ToolDock.LEFT) dp(92f) else 0
        val railW = if (m.mode == NoteMode.PAGED && !isRailHidden) dp(168f) + dp(12f) + railOffset else 0
        val panelOffset = if (tabletToolDock == ToolDock.RIGHT) dp(92f) else 0
        val panelW = if (isPanelCollapsed) dp(56f) else dp(232f)

        val inLeft = if (tabletToolDock == ToolDock.LEFT) maxOf(dp(16f) + railW, dp(92f)) else (dp(16f) + railW)
        val inRight = if (tabletToolDock == ToolDock.RIGHT) maxOf(dp(16f) + panelW + dp(12f), dp(92f)) else (dp(16f) + panelW + dp(12f))
        val inBottom = if (tabletToolDock == ToolDock.BOTTOM) dp(88f) else dp(16f)
        canvasView.setFitInsets(inLeft, dp(94f), inRight, inBottom)
    }

    private fun updateTabletLayout() {
        val m = meta ?: return
        val panelW = if (isPanelCollapsed) dp(56f) else dp(232f)

        tabletPageRail?.let { rail ->
            rail.visibility = if (isRailHidden) View.GONE else View.VISIBLE
            val rLp = rail.layoutParams as? FrameLayout.LayoutParams
            if (rLp != null) {
                val startMargin = if (tabletToolDock == ToolDock.LEFT) dp(108f) else dp(16f)
                if (rLp.marginStart != startMargin) {
                    rLp.marginStart = startMargin
                    rail.layoutParams = rLp
                }
            }
        }

        tabletSidePanel?.let { panel ->
            val pLp = panel.layoutParams as? FrameLayout.LayoutParams
            if (pLp != null) {
                pLp.width = panelW
                pLp.height = if (isPanelCollapsed) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
                val endMargin = if (tabletToolDock == ToolDock.RIGHT) dp(108f) else dp(16f)
                pLp.marginEnd = endMargin
                panel.layoutParams = pLp
            }
            tabletSidePanelStrip?.visibility = if (isPanelCollapsed) View.VISIBLE else View.GONE
            tabletSidePanelFull?.visibility = if (isPanelCollapsed) View.GONE else View.VISIBLE
        }

        tabletBottomRow?.let { row ->
            val bLp = row.layoutParams as? FrameLayout.LayoutParams
            if (bLp != null) {
                val bMargin = if (tabletToolDock == ToolDock.BOTTOM) dp(96f) else dp(24f)
                if (bLp.bottomMargin != bMargin) {
                    bLp.bottomMargin = bMargin
                    row.layoutParams = bLp
                }
            }
        }

        minimapView?.let { mm ->
            val mLp = mm.layoutParams as? FrameLayout.LayoutParams
            if (mLp != null) {
                val onLeft = tabletToolDock != ToolDock.LEFT
                val gravity = Gravity.BOTTOM or (if (onLeft) Gravity.START else Gravity.END)
                val bottom = if (tabletToolDock == ToolDock.BOTTOM) dp(96f) else dp(16f)
                val sideMargin = if (onLeft) dp(16f) else panelW + dp(28f)
                mLp.gravity = gravity
                mLp.bottomMargin = bottom
                mLp.marginStart = if (onLeft) sideMargin else 0
                mLp.marginEnd = if (onLeft) 0 else sideMargin
                mm.layoutParams = mLp
            }
        }

        applyTabletFitInsets(m)

        if (m.mode == NoteMode.PAGED && !canvasView.hasMovedViewport) {
            canvasView.post {
                if (!canvasView.hasMovedViewport) {
                    canvasView.fitPage()
                }
            }
        }
    }

    private fun buildTopBar(m: NotebookMeta): LinearLayout {
        var actionsScroll: HorizontalScrollView? = null
        val bar = object : LinearLayout(this) {
            override fun measureChildWithMargins(
                child: View,
                parentWidthMeasureSpec: Int,
                widthUsed: Int,
                parentHeightMeasureSpec: Int,
                heightUsed: Int
            ) {
                val adjustedWidthSpec = if (
                    child === actionsScroll &&
                    MeasureSpec.getMode(parentWidthMeasureSpec) != MeasureSpec.UNSPECIFIED
                ) {
                    val maxRight = (MeasureSpec.getSize(parentWidthMeasureSpec) - paddingLeft - paddingRight - dp(52f))
                        .coerceAtLeast(0)
                    MeasureSpec.makeMeasureSpec(maxRight, MeasureSpec.AT_MOST)
                } else {
                    parentWidthMeasureSpec
                }
                super.measureChildWithMargins(child, adjustedWidthSpec, widthUsed, parentHeightMeasureSpec, heightUsed)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44f)
        }

        val leftGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnBack = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Kembali ke beranda"
            setOnClickListener {
                requestExitAfterSave()
            }
        }
        val backIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.BACK
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Kembali ke beranda"
        }
        btnBack.addView(backIcon, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        leftGroup.addView(btnBack, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
            marginEnd = dp(8f)
        })

        titleView = TextView(this).apply {
            text = m.title
            setTextColor(Palette.INK)
            textSize = 20f
            typeface = Fonts.ui(context)
            setSingleLine(true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            setPadding(dp(16f), 0, dp(16f), 0)
            minHeight = dp(44f)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                showRenameSketchDialog()
            }
        }
        leftGroup.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        bar.addView(leftGroup, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }

        if (isPhoneLandscape && m.mode == NoteMode.PAGED) {
            val pillContainer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
                setPadding(dp(2f), 0, dp(2f), 0)
                minimumHeight = dp(44f)
            }

            val prevBtn = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "Halaman sebelumnya"
                setOnClickListener {
                    if (currentPageIndex > 0) {
                        switchPage(currentPageIndex - 1)
                    }
                }
            }
            val prevIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = Icon.PREV
                tint = Palette.INK
                strokeWidthDp = 2.2f
                contentDescription = "Halaman sebelumnya"
            }
            btnPrevPage = prevIcon
            prevBtn.addView(prevIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
            pillContainer.addView(prevBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))

            val indicator = TextView(this).apply {
                text = "1 / ${m.pageCount}"
                setTextColor(Palette.INK)
                textSize = 18f
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                minWidth = dp(56f)
                minHeight = dp(44f)
            }
            pageIndicator = indicator
            pillContainer.addView(indicator, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val nextBtn = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "Halaman berikutnya"
                setOnClickListener {
                    val currentM = meta ?: return@setOnClickListener
                    if (currentPageIndex < currentM.pageCount - 1) {
                        switchPage(currentPageIndex + 1)
                    }
                }
            }
            val nextIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = Icon.NEXT
                tint = Palette.INK
                strokeWidthDp = 2.2f
                contentDescription = "Halaman berikutnya"
            }
            btnNextPage = nextIcon
            nextBtn.addView(nextIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
            pillContainer.addView(nextBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))

            actionsRow.addView(pillContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6f)
            })

            val addBtn = FrameLayout(this).apply {
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
                isClickable = true
                isFocusable = true
                contentDescription = "+ Halaman"
                setOnClickListener {
                    addNewPage()
                }
            }
            val addIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = Icon.ADD
                tint = Palette.INK
                strokeWidthDp = 2.4f
                contentDescription = "+ Halaman"
            }
            addBtn.addView(addIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
            btnAddPage = addBtn
            actionsRow.addView(addBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
                marginEnd = dp(6f)
            })

            val delBtn = FrameLayout(this).apply {
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
                isClickable = true
                isFocusable = true
                contentDescription = "Hapus halaman ini"
                setOnClickListener {
                    confirmDeletePage()
                }
            }
            val delIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = Icon.TRASH
                tint = Palette.RED
                strokeWidthDp = 2f
                contentDescription = "Hapus halaman ini"
            }
            delBtn.addView(delIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
            btnDeletePage = delBtn
            actionsRow.addView(delBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
                marginEnd = dp(6f)
            })
        }

        val undoRedoPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 1)
            setPadding(dp(4f), 0, dp(4f), 0)
            minimumHeight = dp(44f)
        }

        val btnUndoContainer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Urungkan"
            setOnClickListener {
                canvasView.undo()
            }
        }
        btnUndo = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.UNDO
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Urungkan"
        }
        btnUndoContainer.addView(btnUndo, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        undoRedoPill.addView(btnUndoContainer, LinearLayout.LayoutParams(dp(44f), dp(44f)))

        val btnRedoContainer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Ulangi"
            setOnClickListener {
                canvasView.redo()
            }
        }
        btnRedo = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.REDO
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Ulangi"
        }
        btnRedoContainer.addView(btnRedo, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        undoRedoPill.addView(btnRedoContainer, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
            marginStart = dp(2f)
        })

        actionsRow.addView(buildPaperButton(44f, 24f, m), LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
            marginEnd = dp(6f)
        })
        actionsRow.addView(buildImageButton(44f, 24f), LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
            marginEnd = dp(6f)
        })
        actionsRow.addView(buildExportButton(44f, 24f, m), LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
            marginEnd = dp(6f)
        })
        actionsRow.addView(undoRedoPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val rightScrollView = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(actionsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        actionsScroll = rightScrollView
        bar.addView(rightScrollView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        return bar
    }

    private fun buildPaperButton(sizeDp: Float, iconDp: Float, m: NotebookMeta): FrameLayout {
        val btn = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Kertas"
            setOnClickListener {
                val paged = m.mode == NoteMode.PAGED
                showPaperDialog(
                    this@EditorActivity,
                    m.paperStyle,
                    m.paperSpacing,
                    if (paged) m.orientation else null,
                    if (paged) { o -> confirmOrientationChange(o) } else null
                ) { s, sp ->
                    m.paperStyle = s
                    m.paperSpacing = sp
                    canvasView.setPaper(s, sp)
                    isMetaDirty = true
                    saveMeta()
                }
            }
        }
        val icon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.PAPER
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Kertas"
        }
        btn.addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER))
        return btn
    }

    private fun buildImageButton(sizeDp: Float, iconDp: Float): FrameLayout {
        val btn = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Sisipkan gambar"
            setOnClickListener {
                val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_IMAGE)
                } catch (_: Exception) {
                    Toast.makeText(this@EditorActivity, "Tidak ada aplikasi pemilih gambar", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val icon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.IMAGE
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Sisipkan gambar"
        }
        btn.addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER))
        return btn
    }

    private fun buildExportButton(sizeDp: Float, iconDp: Float, m: NotebookMeta): FrameLayout {
        val btn = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Ekspor"
            setOnClickListener {
                showExportDialog(
                    this@EditorActivity,
                    m.mode == NoteMode.PAGED,
                    m.pageCount,
                    currentPageIndex,
                    m.orientation == PageOrientation.LANDSCAPE,
                    { index, imageView, placeholder -> loadExportThumb(index, imageView, placeholder) }
                ) { startExport(it) }
            }
        }
        val icon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.EXPORT
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Ekspor"
        }
        btn.addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER))
        return btn
    }

    private fun buildTabletTopBar(m: NotebookMeta): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val leftGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnBack = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Kembali ke beranda"
            setOnClickListener {
                requestExitAfterSave()
            }
        }
        val backIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.BACK
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Kembali ke beranda"
        }
        btnBack.addView(backIcon, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
        leftGroup.addView(btnBack, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
            marginEnd = dp(12f)
        })

        titleView = TextView(this).apply {
            text = m.title
            setTextColor(Palette.INK)
            textSize = 22f
            typeface = Fonts.ui(context)
            setSingleLine(true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            setPadding(dp(22f), 0, dp(22f), 0)
            minHeight = dp(52f)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                showRenameSketchDialog()
            }
        }
        leftGroup.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        bar.addView(leftGroup, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val rightGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }

        if (m.mode == NoteMode.PAGED) {
            val btnToggleRail = FrameLayout(this).apply {
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
                isClickable = true
                isFocusable = true
                contentDescription = "Rel halaman"
                setOnClickListener {
                    isRailHidden = !isRailHidden
                    getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("rail_hidden", isRailHidden).apply()
                    updateTabletLayout()
                }
            }
            val pageIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = Icon.PAGE
                tint = Palette.INK
                strokeWidthDp = 2f
                contentDescription = "Rel halaman"
            }
            btnToggleRail.addView(pageIcon, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
            rightGroup.addView(btnToggleRail, LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
                marginEnd = dp(12f)
            })
        }

        rightGroup.addView(buildPaperButton(52f, 26f, m), LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
            marginEnd = dp(12f)
        })
        rightGroup.addView(buildImageButton(52f, 26f), LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
            marginEnd = dp(12f)
        })
        rightGroup.addView(buildExportButton(52f, 26f, m), LinearLayout.LayoutParams(dp(52f), dp(52f)).apply {
            marginEnd = dp(12f)
        })

        val undoRedoPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 1)
            setPadding(dp(4f), 0, dp(4f), 0)
            minimumHeight = dp(52f)
        }

        val btnUndoContainer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Urungkan"
            setOnClickListener {
                canvasView.undo()
            }
        }
        btnUndo = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.UNDO
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Urungkan"
        }
        btnUndoContainer.addView(btnUndo, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
        undoRedoPill.addView(btnUndoContainer, LinearLayout.LayoutParams(dp(48f), dp(48f)))

        val btnRedoContainer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Ulangi"
            setOnClickListener {
                canvasView.redo()
            }
        }
        btnRedo = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.REDO
            tint = Palette.INK
            strokeWidthDp = 2f
            contentDescription = "Ulangi"
        }
        btnRedoContainer.addView(btnRedo, FrameLayout.LayoutParams(dp(26f), dp(26f), Gravity.CENTER))
        undoRedoPill.addView(btnRedoContainer, LinearLayout.LayoutParams(dp(48f), dp(48f)).apply {
            marginStart = dp(2f)
        })

        rightGroup.addView(undoRedoPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val rightScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(rightGroup, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bar.addView(rightScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        return bar
    }

    private class ToolDragHandleView(context: Context) : View(context) {
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.INK
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
        }
        var isVerticalLayout: Boolean = false

        init {
            isClickable = false
            isFocusable = false
            minimumWidth = (44f * resources.displayMetrics.density).toInt()
            minimumHeight = (44f * resources.displayMetrics.density).toInt()
            contentDescription = "Pegangan seret bilah alat"
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val step = 5f * resources.displayMetrics.density
            val lineLen = 16f * resources.displayMetrics.density
            if (isVerticalLayout) {
                val halfL = lineLen / 2f
                for (i in -1..1) {
                    val y = cy + i * step
                    canvas.drawLine(cx - halfL, y, cx + halfL, y, linePaint)
                }
            } else {
                val halfL = lineLen / 2f
                for (i in -1..1) {
                    val x = cx + i * step
                    canvas.drawLine(x, cy - halfL, x, cy + halfL, linePaint)
                }
            }
        }
    }

    private fun buildTabletToolPanel(dock: ToolDock): View {
        val isHoriz = (dock == ToolDock.TOP || dock == ToolDock.BOTTOM)
        var toolsScroll: View? = null
        val panel = object : LinearLayout(this) {
            override fun measureChildWithMargins(
                child: View,
                parentWidthMeasureSpec: Int,
                widthUsed: Int,
                parentHeightMeasureSpec: Int,
                heightUsed: Int
            ) {
                var wSpec = parentWidthMeasureSpec
                var hSpec = parentHeightMeasureSpec
                if (child === toolsScroll) {
                    if (isHoriz && MeasureSpec.getMode(parentWidthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                        val maxToolsW = (MeasureSpec.getSize(parentWidthMeasureSpec) - paddingLeft - paddingRight - dp(32f))
                            .coerceAtLeast(0)
                        wSpec = MeasureSpec.makeMeasureSpec(maxToolsW, MeasureSpec.AT_MOST)
                    } else if (!isHoriz && MeasureSpec.getMode(parentHeightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                        val maxToolsH = (MeasureSpec.getSize(parentHeightMeasureSpec) - paddingTop - paddingBottom - dp(32f))
                            .coerceAtLeast(0)
                        hSpec = MeasureSpec.makeMeasureSpec(maxToolsH, MeasureSpec.AT_MOST)
                    }
                }
                super.measureChildWithMargins(child, wSpec, widthUsed, hSpec, heightUsed)
            }
        }.apply {
            orientation = if (isHoriz) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 11)
            if (isHoriz) {
                setPadding(dp(6f), dp(4f), dp(8f), dp(4f))
                minimumHeight = dp(64f)
            } else {
                setPadding(dp(4f), dp(6f), dp(4f), dp(8f))
                minimumWidth = dp(76f)
            }
        }

        val handleContainer = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Pegangan geser panel alat"
        }
        val handleView = ToolDragHandleView(this).apply {
            isVerticalLayout = !isHoriz
        }
        val handleLp = if (isHoriz) {
            FrameLayout.LayoutParams(dp(32f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
        } else {
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32f), Gravity.CENTER)
        }
        handleContainer.addView(handleView, handleLp)

        var dX = 0f
        var dY = 0f
        var isDragging = false

        handleContainer.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    dX = panel.translationX - event.rawX
                    dY = panel.translationY - event.rawY
                    isDragging = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isDragging) {
                        panel.translationX = event.rawX + dX
                        panel.translationY = event.rawY + dY
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        isDragging = false
                        snapTabletToolPanel(panel)
                    }
                    true
                }
                else -> false
            }
        }

        if (isHoriz) {
            panel.addView(handleContainer, LinearLayout.LayoutParams(dp(32f), dp(58f)))
        } else {
            panel.addView(handleContainer, LinearLayout.LayoutParams(dp(68f), dp(32f)))
        }

        val toolsRow = LinearLayout(this).apply {
            orientation = if (isHoriz) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val tools = listOf(
            Triple(Tool.PEN, Icon.PEN, "Pena"),
            Triple(Tool.MARKER, Icon.MARKER, "Spidol"),
            Triple(Tool.HIGHLIGHTER, Icon.HIGHLIGHTER, "Stabilo"),
            Triple(Tool.SHAPE, Icon.SHAPE, "Bentuk"),
            Triple(Tool.SELECT, Icon.SELECT, "Pilih"),
            Triple(Tool.ERASER, Icon.ERASER, "Hapus"),
            Triple(Tool.TEXT, Icon.TEXT, "Teks"),
            Triple(Tool.PAN, Icon.PAN, "Geser")
        )

        for ((t, ic, title) in tools) {
            val itemContainer = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = title
                background = null
            }

            val innerColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = false
                isFocusable = false
            }

            val iconV = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = ic
                tint = Palette.INK
                strokeWidthDp = 2f
                contentDescription = title
            }
            innerColumn.addView(iconV, LinearLayout.LayoutParams(dp(26f), dp(26f)))

            val labelV = TextView(this).apply {
                text = title
                setTextColor(Palette.INK)
                textSize = toolLabelSp(15f)
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                maxLines = 1
            }
            innerColumn.addView(labelV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
            })

            itemContainer.addView(innerColumn, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ))

            val dot = View(this).apply {
                val dotBg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(getColorForTool(t))
                    setStroke(dp(2f), Palette.INK)
                }
                background = dotBg
                visibility = View.GONE
            }
            val dotLp = FrameLayout.LayoutParams(dp(11f), dp(11f), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(5f), dp(5f), 0)
            }
            itemContainer.addView(dot, dotLp)

            itemContainer.setOnClickListener {
                if (activeTool == t && t == Tool.SELECT) {
                    showSelectFilterPopover(it)
                } else {
                    applyToolSelection(t)
                }
            }

            toolButtons[t] = itemContainer
            toolDots[t] = dot

            if (isHoriz) {
                toolsRow.addView(itemContainer, LinearLayout.LayoutParams(dp(64f), dp(58f)).apply {
                    marginStart = dp(2f)
                    marginEnd = dp(2f)
                })
            } else {
                toolsRow.addView(itemContainer, LinearLayout.LayoutParams(dp(68f), dp(58f)).apply {
                    topMargin = dp(2f)
                    bottomMargin = dp(2f)
                })
            }
        }

        val panelScroll = if (isHoriz) {
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(toolsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        } else {
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(toolsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        toolsScroll = panelScroll
        toolScrollView = panelScroll
        panel.addView(panelScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        applyToolSelection(activeTool)
        syncToolDots()

        return panel
    }

    private fun snapTabletToolPanel(panel: View) {
        val rootW = rootLayout.width.toFloat()
        val rootH = rootLayout.height.toFloat()
        if (rootW <= 0f || rootH <= 0f) {
            panel.translationX = 0f
            panel.translationY = 0f
            return
        }

        val location = IntArray(2)
        panel.getLocationInWindow(location)
        val rootLocation = IntArray(2)
        rootLayout.getLocationInWindow(rootLocation)

        val curLeft = (location[0] - rootLocation[0]).toFloat()
        val curTop = (location[1] - rootLocation[1]).toFloat()
        val centerX = curLeft + panel.width / 2f
        val centerY = curTop + panel.height / 2f

        val distTop = centerY
        val distBottom = rootH - centerY
        val distLeft = centerX
        val distRight = rootW - centerX

        val minDist = minOf(distTop, distBottom, distLeft, distRight)
        val targetDock = when (minDist) {
            distTop -> ToolDock.TOP
            distBottom -> ToolDock.BOTTOM
            distLeft -> ToolDock.LEFT
            else -> ToolDock.RIGHT
        }

        if (tabletToolDock != targetDock) {
            tabletToolDock = targetDock
            getSharedPreferences("tulis_prefs", MODE_PRIVATE)
                .edit()
                .putString("tool_dock", targetDock.name)
                .apply()

            rootLayout.removeView(panel)
            val newPanel = buildTabletToolPanel(targetDock)
            newPanel.alpha = 0f
            tabletToolPanel = newPanel
            rootLayout.addView(newPanel, makeTabletToolPanelLayoutParams(targetDock))
            newPanel.animate().alpha(1f).setDuration(160L).start()
            updateTabletLayout()
        } else {
            panel.animate()
                .translationX(0f)
                .translationY(0f)
                .setDuration(180L)
                .start()
        }
    }

    private fun buildTabletPageRail(m: NotebookMeta): View {
        val aside = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 8)
            setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
        }

        val headerText = TextView(this).apply {
            text = "Halaman"
            setTextColor(Palette.INK)
            textSize = 30f
            typeface = Fonts.hand(context, bold = true)
        }
        aside.addView(headerText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10f)
        })

        val list = ListView(this).apply {
            divider = ColorDrawable(0)
            dividerHeight = dp(12f)
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(12f))
            cacheColorHint = android.graphics.Color.TRANSPARENT
            adapter = RailAdapter()
            setOnItemClickListener { _, _, position, _ ->
                if (currentPageIndex != position) {
                    switchPage(position)
                }
            }
        }
        tabletRailList = list
        tabletRailPageCount = -1
        aside.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val addBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 1)
            setPadding(dp(8f), 0, dp(8f), 0)
            minimumHeight = dp(44f)
            isClickable = true
            isFocusable = true
            contentDescription = "Tambah Halaman"
            setOnClickListener {
                addNewPage()
            }
        }
        val addIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.ADD
            tint = Palette.INK
            strokeWidthDp = 2.4f
            contentDescription = "Tambah Halaman"
        }
        addBtn.addView(addIcon, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply {
            marginEnd = dp(4f)
        })
        val addText = TextView(this).apply {
            text = "Halaman"
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
        }
        addBtn.addView(addText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val delBtn = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Hapus halaman ini"
            setOnClickListener {
                confirmDeletePage()
            }
        }
        val delIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.TRASH
            tint = Palette.RED
            strokeWidthDp = 2f
            contentDescription = "Hapus halaman ini"
        }
        delBtn.addView(delIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        tabletBtnDeletePage = delBtn

        val bottomBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(addBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6f)
            })
            addView(delBtn, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        }

        aside.addView(bottomBtnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10f)
        })

        return aside
    }

    private fun refreshTabletPageRail() {
        val list = tabletRailList ?: return
        val m = meta ?: return
        if (tabletRailPageCount == m.pageCount && tabletRailGeneration == pageStructureGeneration) {
            updateTabletRailItem(tabletRailCurrentIndex, false)
            updateTabletRailItem(currentPageIndex, true)
            tabletRailCurrentIndex = currentPageIndex
            return
        }
        tabletRailPageCount = m.pageCount
        tabletRailGeneration = pageStructureGeneration
        tabletRailCurrentIndex = currentPageIndex
        (list.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private fun railRow(index: Int): View? {
        val list = tabletRailList ?: return null
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            if ((row.tag as? RailHolder)?.index == index) return row
        }
        return null
    }

    private fun railHolder(index: Int): RailHolder? = railRow(index)?.tag as? RailHolder

    private fun railRowDescription(index: Int, isCurrent: Boolean): String {
        return "Halaman ${index + 1}${if (isCurrent) ", aktif" else ""}"
    }

    private fun applyRailCurrent(holder: RailHolder, isCurrent: Boolean) {
        if (holder.current == isCurrent) return
        holder.current = isCurrent
        holder.card.background = if (isCurrent) {
            SketchDrawable(
                fill = Palette.YELLOW,
                stroke = Palette.INK,
                strokeWidthDp = 2.5f,
                shadowOffsetDp = 0f,
                cornerDp = 6f
            )
        } else {
            null
        }
        holder.card.setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        holder.sheet.strokeWidthPx = (if (isCurrent) 2f else 1.6f) * UiPrefs.systemDensity()
        holder.badge.background = if (isCurrent) {
            SketchDrawable(
                fill = Palette.YELLOW,
                stroke = Palette.INK,
                strokeWidthDp = 2f,
                shadowOffsetDp = 0f,
                cornerDp = 8f
            )
        } else {
            null
        }
        val badgePadding = if (isCurrent) dp(10f) else 0
        holder.badge.setPadding(badgePadding, 0, badgePadding, 0)
        (holder.badge.layoutParams as? LinearLayout.LayoutParams)?.topMargin = if (isCurrent) dp(4f) else dp(2f)
        holder.badge.requestLayout()
    }

    private fun createRailRow(): View {
        val landscapeThumb = meta?.orientation == PageOrientation.LANDSCAPE
        val sheet = SketchDrawable(
            fill = Palette.SHEET,
            stroke = Palette.INK,
            strokeWidthDp = 1.6f,
            shadowOffsetDp = 0f,
            cornerDp = 2f
        )
        val thumbCard = FrameLayout(this).apply {
            background = sheet
        }
        val thumbImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        thumbCard.addView(thumbImg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val numPlaceholder = TextView(this).apply {
            setTextColor(0x552B2724)
            textSize = 36f
            typeface = Fonts.hand(context, bold = true)
            gravity = Gravity.CENTER
        }
        thumbCard.addView(numPlaceholder, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))

        val cardContainer = FrameLayout(this)
        cardContainer.addView(
            thumbCard,
            FrameLayout.LayoutParams(if (landscapeThumb) dp(136f) else dp(96f), if (landscapeThumb) dp(96f) else dp(136f))
        )

        val numBadge = TextView(this).apply {
            setTextColor(Palette.INK)
            textSize = 16f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(cardContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(numBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        row.tag = RailHolder(cardContainer, sheet, thumbImg, numPlaceholder, numBadge)
        return row
    }

    private fun bindRailRow(row: View, position: Int) {
        val holder = row.tag as RailHolder
        val isCurrent = position == currentPageIndex
        holder.index = position
        holder.placeholder.text = "${position + 1}"
        holder.badge.text = "${position + 1}"
        applyRailCurrent(holder, isCurrent)
        row.contentDescription = railRowDescription(position, isCurrent)
        loadPageThumbnailAsync(position, holder.image, holder.placeholder)
    }

    private fun updateTabletRailItem(index: Int, isCurrent: Boolean) {
        if (index < 0) return
        val row = railRow(index) ?: return
        applyRailCurrent(row.tag as RailHolder, isCurrent)
        row.contentDescription = railRowDescription(index, isCurrent)
    }

    private class RailHolder(val card: FrameLayout, val sheet: SketchDrawable, val image: ImageView, val placeholder: TextView, val badge: TextView) {
        var index = -1
        var current: Boolean? = null
    }

    private inner class RailAdapter : BaseAdapter() {
        override fun getCount(): Int = tabletRailPageCount.coerceAtLeast(0)
        override fun getItem(position: Int): Any = position
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView ?: createRailRow()
            bindRailRow(row, position)
            return row
        }
    }

    private fun loadExportThumb(index: Int, imageView: ImageView, placeholder: TextView) {
        loadPageThumbnailAsync(index, imageView, placeholder) {
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val resident = pageStack?.get(index)
                if (resident != null) {
                    ensurePageThumb(index, resident)
                    loadPageThumbnailAsync(index, imageView, placeholder)
                } else {
                    repo.loadPageResult(notebookId, index) { result ->
                        if (isFinishing || isDestroyed) return@loadPageResult
                        when (result) {
                            is PageLoadResult.Loaded -> {
                                ensurePageThumb(index, result.page)
                                loadPageThumbnailAsync(index, imageView, placeholder)
                            }
                            is PageLoadResult.Failed -> Toast.makeText(this, "Gagal memuat thumbnail halaman.", Toast.LENGTH_LONG).show()
                            PageLoadResult.Skipped -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun loadPageThumbnailAsync(index: Int, imageView: ImageView, placeholder: TextView, onMissing: (() -> Unit)? = null) {
        val cacheKey = "${notebookId}_$index"
        val cached = thumbMemoryCache.get(cacheKey)
        if (cached != null) {
            imageView.tag = null
            imageView.setImageBitmap(cached)
            placeholder.visibility = View.GONE
            return
        }

        imageView.setImageBitmap(null)
        placeholder.visibility = View.VISIBLE
        val requestToken = Any()
        imageView.tag = requestToken
        val generation = pageStructureGeneration

        thumbExecutor.execute {
            if (imageView.tag !== requestToken) return@execute
            if (pageStructureGeneration != generation) return@execute
            val file = repo.pageThumbFile(notebookId, index)
            if (!file.exists() || file.length() == 0L) {
                if (pageStructureGeneration == generation) {
                    mainHandler.post {
                        if (!isFinishing && !isDestroyed && pageStructureGeneration == generation && imageView.tag === requestToken) onMissing?.invoke()
                    }
                }
                return@execute
            }

            val boundsOpts = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, boundsOpts)

            var sampleSize = 1
            while (boundsOpts.outWidth / (sampleSize * 2) >= 96 && boundsOpts.outHeight / (sampleSize * 2) >= 136) {
                sampleSize *= 2
            }

            val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = try {
                android.graphics.BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            } catch (t: Throwable) {
                null
            } ?: return@execute
            if (pageStructureGeneration != generation) return@execute

            mainHandler.post {
                if (isFinishing || isDestroyed || pageStructureGeneration != generation || imageView.tag !== requestToken) return@post
                thumbMemoryCache.put(cacheKey, bitmap)
                if (imageView.tag === requestToken) {
                    imageView.setImageBitmap(bitmap)
                    placeholder.visibility = View.GONE
                }
            }
        }
    }

    private class WavyPreviewView(context: android.content.Context) : View(context) {
        var strokeColor: Int = Palette.BLUE
            set(value) {
                field = value
                paint.color = value
                invalidate()
            }
        var strokeWidthWorld: Float = 4.5f
            set(value) {
                field = value
                paint.strokeWidth = (value * resources.displayMetrics.density).coerceIn(2f, 18f)
                invalidate()
            }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = strokeColor
            strokeWidth = 4.5f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            path.reset()
            val wF = w.toFloat()
            val hF = h.toFloat()
            path.moveTo(wF * 0.05f, hF * 0.6f)
            path.cubicTo(wF * 0.2f, hF * 0.2f, wF * 0.3f, hF * 0.9f, wF * 0.45f, hF * 0.5f)
            path.cubicTo(wF * 0.6f, hF * 0.1f, wF * 0.7f, hF * 0.85f, wF * 0.85f, hF * 0.45f)
            path.lineTo(wF * 0.95f, hF * 0.5f)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawPath(path, paint)
        }
    }

    private fun buildTabletSidePanel(m: NotebookMeta): View {
        tabletSideColorViews.clear()
        tabletSideSlider = null

        val rootContainer = FrameLayout(this)

        val fullPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 8)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            visibility = if (isPanelCollapsed) View.GONE else View.VISIBLE
        }
        tabletSidePanelFull = fullPanel

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val toolTitle = TextView(this).apply {
            text = getToolName(activeTool)
            setTextColor(Palette.INK)
            textSize = 34f
            typeface = Fonts.hand(context, bold = true)
        }
        tabletSideTitle = toolTitle
        headerRow.addView(toolTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val btnCollapse = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            contentDescription = "Lipat panel"
            setOnClickListener {
                isPanelCollapsed = true
                getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("panel_collapsed", true).apply()
                updateTabletLayout()
            }
        }
        val chevronIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            contentDescription = "Lipat panel"
            icon = Icon.NEXT
            tint = Palette.INK
            strokeWidthDp = 2f
        }
        btnCollapse.addView(chevronIcon, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        headerRow.addView(btnCollapse, LinearLayout.LayoutParams(dp(44f), dp(44f)))

        fullPanel.addView(headerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val selectChips = newSelectFilterChips().apply {
            visibility = if (activeTool == Tool.SELECT) View.VISIBLE else View.GONE
        }
        tabletSelectChips = selectChips
        fullPanel.addView(selectChips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4f)
            bottomMargin = dp(10f)
        })

        val wavy = WavyPreviewView(this).apply {
            strokeColor = getColorForTool(activeTool)
            strokeWidthWorld = activeStrokeWidth
        }
        tabletStrokePreview = wavy
        fullPanel.addView(wavy, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40f)).apply {
            topMargin = dp(6f)
            bottomMargin = dp(4f)
        })

        if (m.mode == NoteMode.INFINITE) {
            val chipRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val cChip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 4)
                setPadding(dp(10f), 0, dp(12f), 0)
                isClickable = true
                isFocusable = true
                contentDescription = "Pusatkan"
                setOnClickListener {
                    canvasView.viewport.resetCenter(canvasView.width, canvasView.height)
                    updateZoomIndicator()
                    minimapView?.refresh()
                    saveMeta()
                }
            }
            val locateIcon = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                contentDescription = "Pusatkan"
                icon = Icon.LOCATE
                tint = Palette.INK
                strokeWidthDp = 2.2f
            }
            cChip.addView(locateIcon, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply {
                marginEnd = dp(6f)
            })
            val locateText = TextView(this).apply {
                text = "Pusatkan"
                setTextColor(Palette.INK)
                textSize = 16f
                typeface = Fonts.ui(context)
            }
            cChip.addView(locateText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            chipCenter = cChip
            chipRow.addView(cChip, LinearLayout.LayoutParams(0, dp(40f), 1f))

            val zChip = TextView(this).apply {
                text = "100%"
                setTextColor(Palette.INK)
                textSize = 16f
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 5)
                setPadding(dp(10f), 0, dp(10f), 0)
                isClickable = true
                isFocusable = true
                contentDescription = "Zoom 100 persen, ketuk untuk mengatur ulang"
                setOnClickListener {
                    canvasView.viewport.zoomAt(1f / canvasView.viewport.scale, canvasView.width / 2f, canvasView.height / 2f)
                    updateZoomIndicator()
                    minimapView?.refresh()
                    saveMeta()
                }
            }
            chipZoom = zChip
            chipRow.addView(zChip, LinearLayout.LayoutParams(dp(64f), dp(40f)).apply {
                marginStart = dp(8f)
            })

            fullPanel.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
                bottomMargin = dp(4f)
            })
        }

        tabletShapePicker = buildShapeKindPicker().also {
            fullPanel.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14f)
            })
        }

        val colorLabel = TextView(this).apply {
            text = "Warna"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        fullPanel.addView(colorLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10f)
            bottomMargin = dp(8f)
        })

        val colors = listOf(
            Palette.INK,
            Palette.RED,
            Palette.BLUE,
            Palette.GREEN,
            Palette.ORANGE,
            Palette.PURPLE
        )

        val colorGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val currentToolColor = getColorForTool(activeTool)

        for (idx in colors.indices) {
            val c = colors[idx]
            val cName = when (c) {
                Palette.INK -> "Warna hitam"
                Palette.RED -> "Warna merah"
                Palette.BLUE -> "Warna biru"
                Palette.GREEN -> "Warna hijau"
                Palette.ORANGE -> "Warna oranye"
                Palette.PURPLE -> "Warna ungu"
                else -> "Warna"
            }
            val cBtn = ColorSwatchView(this).apply {
                color = c
                isSelectedSwatch = c == currentToolColor
                contentDescription = cName
                isSelected = c == currentToolColor
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    stateDescription = if (c == currentToolColor) "Dipilih" else "Tidak dipilih"
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    setColorForTool(activeTool, c)
                    activeColor = c
                    canvasView.colorArgb = c
                    syncToolDots()
                    tabletStrokePreview?.let {
                        (it as WavyPreviewView).strokeColor = c
                    }
                    for ((colorVal, btn) in tabletSideColorViews) {
                        val isSel = colorVal == c
                        (btn as? ColorSwatchView)?.let { swatch ->
                            swatch.isSelectedSwatch = isSel
                            swatch.isSelected = isSel
                            if (android.os.Build.VERSION.SDK_INT >= 30) {
                                swatch.stateDescription = if (isSel) "Dipilih" else "Tidak dipilih"
                            }
                        }
                    }
                    updateTabletCollapsedStrip()
                }
            }
            tabletSideColorViews[c] = cBtn

            val targetRow = if (idx < 3) row1 else row2
            val cLp = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
                if (idx % 3 != 0) marginStart = dp(18f)
            }
            targetRow.addView(cBtn, cLp)
        }
        colorGrid.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        colorGrid.addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12f)
        })
        fullPanel.addView(colorGrid)

        val thickLabel = TextView(this).apply {
            text = "Ketebalan"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        fullPanel.addView(thickLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(22f)
            bottomMargin = dp(8f)
        })

        val initialRange = widthRangeForTool(activeTool)
        val sideSlider = SketchSlider(
            context = this,
            min = initialRange[0],
            max = initialRange[1],
            step = initialRange[2],
            initial = getWidthForTool(activeTool),
            description = "Ketebalan",
            showButtons = true,
            compact = true,
            onChange = { v ->
                setWidthForTool(activeTool, v)
                activeStrokeWidth = v
                canvasView.widthWorld = v
                tabletStrokePreview?.let {
                    (it as WavyPreviewView).strokeWidthWorld = v
                }
                updateTabletCollapsedStrip()
            },
            onCommit = { v ->
                val key = when (activeTool) {
                    Tool.PEN -> "width_pen"
                    Tool.SHAPE -> "width_shape"
                    Tool.MARKER -> "width_marker"
                    Tool.HIGHLIGHTER -> "width_highlighter"
                    else -> null
                }
                if (key != null) {
                    getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putFloat(key, v).apply()
                }
            }
        )
        tabletSideSlider = sideSlider
        fullPanel.addView(sideSlider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val spacer = View(this)
        fullPanel.addView(spacer, LinearLayout.LayoutParams(0, 0, 1f))

        val separator = DashedSeparatorView(this)
        fullPanel.addView(separator, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14f)).apply {
            topMargin = dp(14f)
        })

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val switchLabel = TextView(this).apply {
            text = "Jari bisa menggambar"
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
        }
        switchRow.addView(switchLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10f)
        })

        val switchBtn = FrameLayout(this).apply {
            val isChecked = fingerCanDraw
            background = SketchDrawable(
                fill = if (isChecked) Palette.YELLOW else Palette.CARD,
                stroke = Palette.INK,
                variant = 6
            )
            isClickable = true
            isFocusable = true
            contentDescription = "Jari bisa menggambar"
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                stateDescription = if (isChecked) "aktif" else "nonaktif"
            }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = fingerCanDraw
                }
            }
        }
        tabletSideSwitchBtn = switchBtn

        val knob = View(this).apply {
            val knobBg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Palette.INK)
            }
            background = knobBg
        }
        tabletSideKnob = knob
        val knobLp = FrameLayout.LayoutParams(dp(22f), dp(22f)).apply {
            topMargin = dp(4f)
            if (fingerCanDraw) {
                gravity = Gravity.TOP or Gravity.END
                marginEnd = dp(4f)
            } else {
                gravity = Gravity.TOP or Gravity.START
                marginStart = dp(4f)
            }
        }
        switchBtn.addView(knob, knobLp)

        switchBtn.setOnClickListener {
            val nextState = !fingerCanDraw
            setFingerDrawState(nextState)
        }

        switchRow.addView(switchBtn, LinearLayout.LayoutParams(dp(60f), dp(34f)))
        fullPanel.addView(switchRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8f)
        })
        fullPanel.addView(buildGestureRow(18f) {
            showGestureSettingsDialog(this) {}
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8f)
        })

        rootContainer.addView(fullPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val collapsedStrip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 8)
            setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
            visibility = if (isPanelCollapsed) View.VISIBLE else View.GONE
            isClickable = true
            isFocusable = true
            contentDescription = "Buka panel opsi"
            setOnClickListener {
                isPanelCollapsed = false
                getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("panel_collapsed", false).apply()
                updateTabletLayout()
            }
        }
        tabletSidePanelStrip = collapsedStrip

        val stripSwatch = ColorSwatchView(this).apply {
            id = 301
            color = getColorForTool(activeTool)
            isSelectedSwatch = true
            isClickable = false
            isFocusable = false
        }
        collapsedStrip.addView(stripSwatch, LinearLayout.LayoutParams(dp(36f), dp(36f)).apply {
            bottomMargin = dp(16f)
        })

        val stripThickContainer = FrameLayout(this).apply {
            id = 302
            background = SketchDrawable(fill = Palette.YELLOW, stroke = Palette.INK, variant = 3)
            isClickable = false
            isFocusable = false
        }
        val stripDot = View(this).apply {
            id = 303
            val dotBg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(getColorForTool(activeTool))
            }
            background = dotBg
        }
        val curDotDp = (getWidthForTool(activeTool) * 1.2f).coerceIn(5f, 24f)
        val curDotSize = dp(curDotDp)
        stripThickContainer.addView(stripDot, FrameLayout.LayoutParams(curDotSize, curDotSize, Gravity.CENTER))
        collapsedStrip.addView(stripThickContainer, LinearLayout.LayoutParams(dp(36f), dp(36f)))

        rootContainer.addView(collapsedStrip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        return rootContainer
    }

    private fun updateTabletCollapsedStrip() {
        val strip = tabletSidePanelStrip ?: return
        val swatch = strip.findViewById<ColorSwatchView>(301)
        val curC = getColorForTool(activeTool)
        swatch?.let {
            it.color = curC
            it.invalidate()
        }
        val curDotDp = (getWidthForTool(activeTool) * 1.2f).coerceIn(5f, 24f)
        val dot = strip.findViewById<View>(303)
        dot?.let {
            (it.background as? GradientDrawable)?.setColor(curC)
            val dSize = dp(curDotDp)
            val lp = it.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.width = dSize
                lp.height = dSize
                it.layoutParams = lp
            }
        }
    }

    private fun setFingerDrawState(enabled: Boolean) {
        fingerCanDraw = enabled
        canvasView.fingerDraws = enabled
        getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("finger_draws", enabled).apply()
        updateSwitchUi(enabled)
    }

    private fun updateSwitchUi(enabled: Boolean) {
        val updateBtn = { btn: FrameLayout?, knob: View? ->
            if (btn != null && knob != null) {
                btn.background = SketchDrawable(
                    fill = if (enabled) Palette.YELLOW else Palette.CARD,
                    stroke = Palette.INK,
                    variant = 6
                )
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    btn.stateDescription = if (enabled) "aktif" else "nonaktif"
                }
                val lp = knob.layoutParams as FrameLayout.LayoutParams
                if (enabled) {
                    lp.gravity = Gravity.TOP or Gravity.END
                    lp.marginEnd = dp(4f)
                    lp.marginStart = 0
                } else {
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.marginStart = dp(4f)
                    lp.marginEnd = 0
                }
                knob.layoutParams = lp
            }
        }
        updateBtn(tabletSideSwitchBtn, tabletSideKnob)
        updateBtn(phoneSwitchBtn, phoneSwitchKnob)
    }

    private fun getToolName(t: Tool): String {
        return when (t) {
            Tool.PEN -> "Pena"
            Tool.SHAPE -> "Bentuk"
            Tool.SELECT -> "Pilih"
            Tool.MARKER -> "Spidol"
            Tool.HIGHLIGHTER -> "Stabilo"
            Tool.ERASER -> "Hapus"
            Tool.TEXT -> "Teks"
            Tool.PAN -> "Geser"
        }
    }

    private fun updateTabletSidePanel() {
        tabletSideTitle?.text = getToolName(activeTool)
        tabletSelectChips?.let { chips ->
            chips.refresh { isSelectFilterOn(it) }
            chips.visibility = if (activeTool == Tool.SELECT) View.VISIBLE else View.GONE
        }
        val currentC = getColorForTool(activeTool)
        val currentW = getWidthForTool(activeTool)

        tabletStrokePreview?.let {
            val w = it as WavyPreviewView
            w.strokeColor = currentC
            w.strokeWidthWorld = currentW
        }

        tabletSideSlider?.let { slider ->
            val range = widthRangeForTool(activeTool)
            slider.setRange(range[0], range[1], range[2])
            slider.value = currentW
        }

        tabletShapePicker?.let { picker ->
            picker.visibility = if (activeTool == Tool.SHAPE) View.VISIBLE else View.GONE
            styleShapeKindPicker(picker)
        }

        for ((colorVal, btn) in tabletSideColorViews) {
            val isSel = colorVal == currentC
            (btn as? ColorSwatchView)?.let { swatch ->
                swatch.isSelectedSwatch = isSel
                swatch.isSelected = isSel
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    swatch.stateDescription = if (isSel) "Dipilih" else "Tidak dipilih"
                }
            }
        }

        updateTabletCollapsedStrip()
    }

    private fun buildInfiniteChips(): Pair<View, TextView> {
        val locateContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 4)
            setPadding(dp(12f), 0, dp(16f), 0)
            minimumHeight = dp(44f)
            isClickable = true
            isFocusable = true
            contentDescription = "Pusatkan"
            setOnClickListener {
                canvasView.viewport.resetCenter(canvasView.width, canvasView.height)
                updateZoomIndicator()
                minimapView?.refresh()
                saveMeta()
            }
        }
        val locateIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            icon = Icon.LOCATE
            tint = Palette.INK
            strokeWidthDp = 2.2f
            contentDescription = "Pusatkan"
        }
        locateContainer.addView(locateIcon, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply {
            marginEnd = dp(8f)
        })
        val locateText = TextView(this).apply {
            text = "Pusatkan"
            setTextColor(Palette.INK)
            textSize = 17f
            typeface = Fonts.ui(context)
        }
        locateContainer.addView(locateText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val zChip = TextView(this).apply {
            text = "100%"
            setTextColor(Palette.INK)
            textSize = 17f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 5)
            setPadding(dp(14f), 0, dp(14f), 0)
            minWidth = dp(64f)
            minHeight = dp(44f)
            isClickable = true
            isFocusable = true
            contentDescription = "Zoom 100 persen, ketuk untuk mengatur ulang"
            setOnClickListener {
                canvasView.viewport.zoomAt(1f / canvasView.viewport.scale, canvasView.width / 2f, canvasView.height / 2f)
                updateZoomIndicator()
                minimapView?.refresh()
                saveMeta()
            }
        }

        return Pair(locateContainer, zChip)
    }

    private fun updateZoomIndicator() {
        val pct = (canvasView.viewport.scale * 100f).toInt()
        if (pct != lastZoomPct) {
            lastZoomPct = pct
            chipZoom?.let {
                it.text = "$pct%"
                it.contentDescription = "Zoom $pct persen, ketuk untuk mengatur ulang"
            }
        }
        if (pct != pillZoomPct) {
            tabletZoomPill?.let {
                pillZoomPct = pct
                it.text = "$pct%"
                it.contentDescription = if (meta?.mode == NoteMode.INFINITE) {
                    "Zoom $pct persen, ketuk untuk mengatur ulang"
                } else {
                    "Zoom $pct persen, ketuk untuk beralih mode pas"
                }
            }
        }
    }

    private fun updateUndoRedoState() {
        val canU: Boolean
        val canR: Boolean
        if (meta?.mode == NoteMode.PAGED) {
            canU = canvasView.canUndo()
            canR = canvasView.canRedo()
        } else {
            val page = canvasView.getPage()
            canU = page?.canUndo() == true
            canR = page?.canRedo() == true
        }
        btnUndo.alpha = if (canU) 1.0f else 0.35f
        btnUndo.parent?.let { (it as View).isEnabled = canU }
        btnRedo.alpha = if (canR) 1.0f else 0.35f
        btnRedo.parent?.let { (it as View).isEnabled = canR }
        minimapView?.refresh()
    }

    private fun buildBottomToolbar(): View {
        val isLandscape = isPhoneLandscape
        val bar = LinearLayout(this).apply {
            orientation = if (isLandscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val tools = listOf(
            Triple(Tool.PEN, Icon.PEN, "Pena"),
            Triple(Tool.MARKER, Icon.MARKER, "Spidol"),
            Triple(Tool.HIGHLIGHTER, Icon.HIGHLIGHTER, "Stabilo"),
            Triple(Tool.SHAPE, Icon.SHAPE, "Bentuk"),
            Triple(Tool.SELECT, Icon.SELECT, "Pilih"),
            Triple(Tool.ERASER, Icon.ERASER, "Hapus"),
            Triple(Tool.TEXT, Icon.TEXT, "Teks"),
            Triple(Tool.PAN, Icon.PAN, "Geser")
        )

        for ((t, ic, title) in tools) {
            val itemContainer = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = title
                background = null
                if (isLandscape) {
                    minimumHeight = dp(52f)
                } else {
                    minimumWidth = dp(56f)
                }
            }

            val innerColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = false
                isFocusable = false
                if (!isLandscape) {
                    setPadding(dp(4f), 0, dp(4f), 0)
                }
            }

            val iconV = IconView(this).apply {
                showSelection = false
                isClickable = false
                isFocusable = false
                icon = ic
                tint = Palette.INK
                strokeWidthDp = 2f
                contentDescription = title
            }
            innerColumn.addView(iconV, LinearLayout.LayoutParams(dp(24f), dp(24f)))

            val labelV = TextView(this).apply {
                text = title
                setTextColor(Palette.INK)
                textSize = toolLabelSp(13f)
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                maxLines = 1
            }
            innerColumn.addView(labelV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
            })

            itemContainer.addView(innerColumn, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ))

            val dot = View(this).apply {
                val dotBg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(getColorForTool(t))
                    setStroke(dp(2f), Palette.INK)
                }
                background = dotBg
                visibility = View.GONE
            }
            val dotLp = FrameLayout.LayoutParams(dp(11f), dp(11f), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(4f), dp(4f), 0)
            }
            itemContainer.addView(dot, dotLp)

            itemContainer.setOnClickListener {
                if (activeTool == t) {
                    if (isBrushTool(t)) {
                        showToolOptionsPopover(it, t)
                    } else if (t == Tool.SELECT) {
                        showSelectFilterPopover(it)
                    }
                } else {
                    applyToolSelection(t)
                }
            }

            toolButtons[t] = itemContainer
            toolDots[t] = dot
            if (isLandscape) {
                bar.addView(itemContainer, LinearLayout.LayoutParams(dp(58f), ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    topMargin = dp(2f)
                    bottomMargin = dp(2f)
                })
            } else {
                bar.addView(itemContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(62f), 1f))
            }
        }

        val scrollView: View = if (isLandscape) {
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        } else {
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        toolScrollView = scrollView

        return object : FrameLayout(this) {
            init {
                background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 11)
                setPadding(
                    if (isLandscape) dp(2f) else dp(4f),
                    if (isLandscape) dp(4f) else dp(2f),
                    if (isLandscape) dp(2f) else dp(4f),
                    if (isLandscape) dp(4f) else dp(2f)
                )
                if (isLandscape) {
                    minimumWidth = dp(64f)
                } else {
                    minimumHeight = dp(62f)
                }
                addView(
                    scrollView,
                    LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        if (isLandscape) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                if (isLandscape) {
                    val targetW = dp(64f)
                    val newWidthSpec = MeasureSpec.makeMeasureSpec(targetW, MeasureSpec.EXACTLY)
                    super.onMeasure(newWidthSpec, heightMeasureSpec)
                } else {
                    val maxAllowed = dp(520f)
                    val widthSize = MeasureSpec.getSize(widthMeasureSpec)
                    val widthMode = MeasureSpec.getMode(widthMeasureSpec)
                    val newWidthSpec = if (widthMode != MeasureSpec.UNSPECIFIED && widthSize > maxAllowed) {
                        MeasureSpec.makeMeasureSpec(maxAllowed, widthMode)
                    } else {
                        widthMeasureSpec
                    }
                    super.onMeasure(newWidthSpec, heightMeasureSpec)
                }
            }
        }
    }

    private fun isBrushTool(t: Tool): Boolean {
        return t == Tool.PEN || t == Tool.MARKER || t == Tool.HIGHLIGHTER || t == Tool.SHAPE
    }

    private fun hasSnapOption(t: Tool): Boolean {
        return t == Tool.PEN || t == Tool.MARKER || t == Tool.HIGHLIGHTER
    }

    private fun applyToolSelection(t: Tool) {
        if (t != activeTool) {
            previousTool = activeTool
            if (t != Tool.ERASER) eraserReturnTool = null
        }
        activeTool = t
        activeColor = getColorForTool(t)
        activeStrokeWidth = getWidthForTool(t)

        canvasView.tool = t
        canvasView.colorArgb = activeColor
        canvasView.widthWorld = activeStrokeWidth

        for ((toolType, view) in toolButtons) {
            val isSel = toolType == t
            view.isSelected = isSel
            if (isSel) {
                view.background = SketchDrawable(
                    fill = Palette.YELLOW,
                    stroke = Palette.INK,
                    shadowOffsetDp = 0f,
                    variant = 4
                )
            } else {
                view.background = null
            }
        }
        syncToolDots()
        toolButtons[t]?.let { btn ->
            btn.post {
                if (!btn.isAttachedToWindow || btn.width <= 0 || btn.height <= 0) return@post
                val sv = toolScrollView ?: return@post
                val rect = Rect(0, 0, btn.width, btn.height)
                when (sv) {
                    is HorizontalScrollView -> sv.requestChildRectangleOnScreen(btn, rect, false)
                    is ScrollView -> sv.requestChildRectangleOnScreen(btn, rect, false)
                }
            }
        }
        if (isTablet) {
            updateTabletSidePanel()
        }
    }

    private fun syncToolDots() {
        for ((toolType, dot) in toolDots) {
            if (toolType == activeTool && isBrushTool(toolType)) {
                dot.visibility = View.VISIBLE
                val c = getColorForTool(toolType)
                val dotBg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(2f), Palette.INK)
                }
                dot.background = dotBg
            } else if (toolType == Tool.SELECT && !canvasView.selectFilterFull) {
                dot.visibility = View.VISIBLE
                val dotBg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Palette.ORANGE)
                    setStroke(dp(2f), Palette.INK)
                }
                dot.background = dotBg
            } else {
                dot.visibility = View.GONE
            }
        }
    }

    private class PopoverCardView(context: android.content.Context) : LinearLayout(context) {
        private val bgDrawable = SketchDrawable(
            fill = Palette.CARD,
            stroke = Palette.INK,
            strokeWidthDp = 2.5f,
            shadowOffsetDp = 4f,
            shadowColor = Palette.SHADOW_SOFT,
            variant = 8
        )
        private val arrowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Palette.CARD
        }
        private val arrowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Palette.INK
            strokeWidth = 2.5f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val arrowPath = Path()
        var arrowCenterX: Float = 0f
        var arrowAtBottom: Boolean = true
            set(value) {
                if (field != value) {
                    field = value
                    requestLayout()
                    invalidate()
                }
            }

        init {
            setWillNotDraw(false)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val arrowH = 10f * resources.displayMetrics.density
            if (arrowAtBottom) {
                bgDrawable.setBounds(0, 0, w, (h - arrowH).toInt())
            } else {
                bgDrawable.setBounds(0, arrowH.toInt(), w, h)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val arrowH = 10f * resources.displayMetrics.density
            val arrowW = 16f * resources.displayMetrics.density
            val cardBottom = height.toFloat() - arrowH

            bgDrawable.draw(canvas)

            val cx = arrowCenterX.coerceIn(arrowW, width.toFloat() - arrowW)
            arrowPath.reset()
            if (arrowAtBottom) {
                arrowPath.moveTo(cx - arrowW * 0.5f, cardBottom - 1f)
                arrowPath.lineTo(cx, height.toFloat() - 1f)
                arrowPath.lineTo(cx + arrowW * 0.5f, cardBottom - 1f)
                arrowPath.close()

                canvas.drawPath(arrowPath, arrowFillPaint)
                canvas.drawLine(cx - arrowW * 0.5f, cardBottom - 1f, cx, height.toFloat() - 1f, arrowStrokePaint)
                canvas.drawLine(cx, height.toFloat() - 1f, cx + arrowW * 0.5f, cardBottom - 1f, arrowStrokePaint)
            } else {
                arrowPath.moveTo(cx - arrowW * 0.5f, arrowH + 1f)
                arrowPath.lineTo(cx, 1f)
                arrowPath.lineTo(cx + arrowW * 0.5f, arrowH + 1f)
                arrowPath.close()

                canvas.drawPath(arrowPath, arrowFillPaint)
                canvas.drawLine(cx - arrowW * 0.5f, arrowH + 1f, cx, 1f, arrowStrokePaint)
                canvas.drawLine(cx, 1f, cx + arrowW * 0.5f, arrowH + 1f, arrowStrokePaint)
            }

            super.onDraw(canvas)
        }
    }

    private class DashedSeparatorView(context: android.content.Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x592B2724
            strokeWidth = 2f * resources.displayMetrics.density
            pathEffect = DashPathEffect(floatArrayOf(6f * resources.displayMetrics.density, 5f * resources.displayMetrics.density), 0f)
        }
        private val linePath = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            linePath.reset()
            val y = height * 0.5f
            linePath.moveTo(0f, y)
            linePath.lineTo(width.toFloat(), y)
            canvas.drawPath(linePath, paint)
        }
    }

    private class ColorSwatchView(context: android.content.Context) : View(context) {
        var color: Int = Palette.INK
            set(value) {
                field = value
                fillPaint.color = value
                invalidate()
            }

        var isSelectedSwatch: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Palette.INK
        }

        private val innerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Palette.INK
        }

        private val gapRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Palette.CARD
        }

        private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Palette.INK
        }

        init {
            val d = resources.displayMetrics.density
            innerStrokePaint.strokeWidth = 2.5f * d
            gapRingPaint.strokeWidth = 3f * d
            outerRingPaint.strokeWidth = 2.5f * d
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = resources.displayMetrics.density
            val cx = width * 0.5f
            val cy = height * 0.5f

            val rDot = 15f * d
            canvas.drawCircle(cx, cy, rDot, fillPaint)
            canvas.drawCircle(cx, cy, rDot, innerStrokePaint)

            if (isSelectedSwatch) {
                val rGap = rDot + 1.25f * d + 1.5f * d
                canvas.drawCircle(cx, cy, rGap, gapRingPaint)
                val rOuter = rDot + 1.25f * d + 3f * d + 1.25f * d
                canvas.drawCircle(cx, cy, rOuter, outerRingPaint)
            }
        }
    }

    private fun shapeKindName(k: ShapeKind): String {
        return when (k) {
            ShapeKind.LINE -> "Garis"
            ShapeKind.ARROW -> "Panah"
            ShapeKind.RECT -> "Kotak"
            ShapeKind.ELLIPSE -> "Elips"
            ShapeKind.TRIANGLE -> "Segitiga"
        }
    }

    private fun shapeKindIcon(k: ShapeKind): Icon {
        return when (k) {
            ShapeKind.LINE -> Icon.SHAPE_LINE
            ShapeKind.ARROW -> Icon.SHAPE_ARROW
            ShapeKind.RECT -> Icon.SHAPE_RECT
            ShapeKind.ELLIPSE -> Icon.SHAPE_ELLIPSE
            ShapeKind.TRIANGLE -> Icon.SHAPE_TRIANGLE
        }
    }

    private fun buildShapeKindPicker(): LinearLayout {
        val picker = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val label = TextView(this).apply {
            text = "Bentuk"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        picker.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6f)
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(8f))
        }
        val kinds = ShapeKind.values()
        for (k in kinds) {
            val icon = IconView(this).apply {
                this.icon = shapeKindIcon(k)
                showSelection = false
                isClickable = false
                isFocusable = false
            }
            val btn = FrameLayout(this).apply {
                tag = k
                isClickable = true
                isFocusable = true
                contentDescription = shapeKindName(k)
                addView(icon, FrameLayout.LayoutParams(dp(32f), dp(32f), Gravity.CENTER))
                setOnClickListener {
                    canvasView.shapeKind = k
                    getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putString("shape_kind", k.name).apply()
                    styleShapeKindPicker(picker)
                }
            }
            row.addView(btn, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
                if (k != kinds.first()) marginStart = dp(12f)
            })
        }
        picker.addView(row)
        styleShapeKindPicker(picker)
        return picker
    }

    private fun styleShapeKindPicker(picker: LinearLayout) {
        val row = picker.getChildAt(1) as ViewGroup
        val current = canvasView.shapeKind
        for (i in 0 until row.childCount) {
            val btn = row.getChildAt(i)
            val isSel = btn.tag == current
            btn.isSelected = isSel
            btn.background = if (isSel) {
                SketchDrawable(fill = Palette.YELLOW, stroke = Palette.INK, shadowOffsetDp = 0f, variant = 4)
            } else {
                null
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                btn.stateDescription = if (isSel) "Dipilih" else "Tidak dipilih"
            }
        }
    }

    private fun buildToggleRow(label: String, initial: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val labelView = TextView(this).apply {
            text = label
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
        }
        row.addView(labelView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10f)
        })

        val track = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = label
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Palette.INK)
                }
            })
        }
        styleToggle(track, initial)
        track.setOnClickListener {
            val next = !track.isSelected
            styleToggle(track, next)
            onToggle(next)
        }
        row.addView(track, LinearLayout.LayoutParams(dp(60f), dp(34f)))
        return row
    }

    private fun styleToggle(track: FrameLayout, on: Boolean) {
        track.isSelected = on
        track.background = SketchDrawable(
            fill = if (on) Palette.YELLOW else Palette.CARD,
            stroke = Palette.INK,
            variant = 6
        )
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            track.stateDescription = if (on) "aktif" else "nonaktif"
        }
        val knobLp = FrameLayout.LayoutParams(dp(22f), dp(22f), if (on) Gravity.TOP or Gravity.END else Gravity.TOP or Gravity.START).apply {
            topMargin = dp(4f)
            if (on) marginEnd = dp(4f) else marginStart = dp(4f)
        }
        track.getChildAt(0).layoutParams = knobLp
    }

    private fun setSnapShapes(on: Boolean) {
        snapShapes = on
        canvasView.snapShapes = on
        getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putBoolean("snap_shapes", on).apply()
    }

    private fun buildGestureRow(textSizeSp: Float, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44f)
            isClickable = true
            isFocusable = true
            contentDescription = "Gestur"
            setOnClickListener { onClick() }
        }
        val label = TextView(this).apply {
            text = "Gestur"
            setTextColor(Palette.INK)
            textSize = textSizeSp
            typeface = Fonts.ui(context)
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val badge = TextView(this).apply {
            text = "Atur"
            setTextColor(Palette.INK)
            textSize = 15f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.YELLOW, stroke = Palette.INK, variant = 3)
            setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
        }
        row.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private val swatchColors = listOf(
        Palette.INK,
        Palette.RED,
        Palette.BLUE,
        Palette.GREEN,
        Palette.ORANGE,
        Palette.PURPLE
    )

    private fun swatchColorName(c: Int): String = when (c) {
        Palette.INK -> "Warna hitam"
        Palette.RED -> "Warna merah"
        Palette.BLUE -> "Warna biru"
        Palette.GREEN -> "Warna hijau"
        Palette.ORANGE -> "Warna oranye"
        Palette.PURPLE -> "Warna ungu"
        else -> "Warna"
    }

    private fun updateSwatchState(swatch: ColorSwatchView, selected: Boolean) {
        swatch.isSelectedSwatch = selected
        swatch.isSelected = selected
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            swatch.stateDescription = if (selected) "Dipilih" else "Tidak dipilih"
        }
    }

    private fun buildColorSwatchRow(
        selectedColor: Int,
        onSelect: (Int, Map<Int, ColorSwatchView>) -> Unit
    ): LinearLayout {
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(8f))
        }
        val colorViews = mutableMapOf<Int, ColorSwatchView>()
        for (c in swatchColors) {
            val cBtn = ColorSwatchView(this).apply {
                color = c
                updateSwatchState(this, c == selectedColor)
                contentDescription = swatchColorName(c)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    onSelect(c, colorViews)
                }
            }
            colorViews[c] = cBtn
            val cLp = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply {
                if (c != swatchColors.first()) marginStart = dp(12f)
            }
            colorRow.addView(cBtn, cLp)
        }
        return colorRow
    }

    private fun showSelectionColorPopover(anchorX: Float, anchorY: Float, current: Int) {
        optionsPopup?.dismiss()

        val cardView = PopoverCardView(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(14f)
            val padTop = dp(12f)
            val padBottom = dp(18f)
            setPadding(padH, padTop, padH, padBottom)
        }

        var popupRef: PopupWindow? = null
        val colorRow = buildColorSwatchRow(current) { c, _ ->
            canvasView.recolorSelection(c)
            popupRef?.dismiss()
        }
        val scrollRow = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(colorRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        cardView.addView(scrollRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val availableW = (rootLayout.width - dp(24f)).coerceAtLeast(dp(200f))
        cardView.measure(
            View.MeasureSpec.makeMeasureSpec(availableW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val targetW = cardView.measuredWidth.coerceAtMost(availableW)
        val popH = cardView.measuredHeight

        val popup = PopupWindow(
            cardView,
            targetW,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            setOnDismissListener {
                optionsPopup = null
            }
        }
        popupRef = popup
        optionsPopup = popup

        val rootLoc = IntArray(2)
        rootLayout.getLocationOnScreen(rootLoc)
        val canvasLoc = IntArray(2)
        canvasView.getLocationOnScreen(canvasLoc)

        val anchorScreenX = canvasLoc[0] + anchorX
        val anchorScreenY = canvasLoc[1] + anchorY
        val minLeft = rootLoc[0] + dp(12f)
        val maxLeft = (rootLoc[0] + rootLayout.width - targetW - dp(12f)).coerceAtLeast(minLeft)
        val popupLeft = (anchorScreenX - targetW * 0.5f).toInt().coerceIn(minLeft, maxLeft)
        cardView.arrowCenterX = anchorScreenX - popupLeft

        val minTop = rootLoc[1] + dp(8f)
        val maxTop = (rootLoc[1] + rootLayout.height - popH - dp(8f)).coerceAtLeast(minTop)
        val popupTop = (anchorScreenY.toInt() - dp(22f) - popH).coerceIn(minTop, maxTop)

        popup.showAtLocation(rootLayout, Gravity.NO_GRAVITY, popupLeft, popupTop)
    }

    private fun showToolOptionsPopover(anchor: View, t: Tool) {
        optionsPopup?.dismiss()

        val cardView = PopoverCardView(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(18f)
            val padTop = dp(16f)
            val padBottom = dp(24f)
            setPadding(padH, padTop, padH, padBottom)
        }

        if (t == Tool.SHAPE) {
            cardView.addView(buildShapeKindPicker(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14f)
            })
        }

        val colorLabel = TextView(this).apply {
            text = "Warna"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        cardView.addView(colorLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6f)
        })

        val colorRow = buildColorSwatchRow(getColorForTool(t)) { c, colorViews ->
            setColorForTool(t, c)
            activeColor = c
            canvasView.colorArgb = c
            syncToolDots()

            for ((colorVal, swatch) in colorViews) {
                updateSwatchState(swatch, colorVal == c)
            }
        }
        cardView.addView(colorRow)

        val thickLabel = TextView(this).apply {
            text = "Ketebalan"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        cardView.addView(thickLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4f)
            bottomMargin = dp(6f)
        })

        val range = widthRangeForTool(t)
        val thickSlider = SketchSlider(
            context = this,
            min = range[0],
            max = range[1],
            step = range[2],
            initial = getWidthForTool(t),
            description = "Ketebalan",
            showButtons = true,
            compact = true,
            onChange = { v ->
                setWidthForTool(t, v)
                activeStrokeWidth = v
                canvasView.widthWorld = v
                tabletStrokePreview?.let {
                    (it as WavyPreviewView).strokeWidthWorld = v
                }
            },
            onCommit = { v ->
                val key = when (t) {
                    Tool.PEN -> "width_pen"
                    Tool.SHAPE -> "width_shape"
                    Tool.MARKER -> "width_marker"
                    Tool.HIGHLIGHTER -> "width_highlighter"
                    else -> null
                }
                if (key != null) {
                    getSharedPreferences("tulis_prefs", MODE_PRIVATE).edit().putFloat(key, v).apply()
                }
            }
        )
        cardView.addView(thickSlider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (hasSnapOption(t)) {
            cardView.addView(buildToggleRow("Rapikan bentuk saat ditahan", snapShapes) { setSnapShapes(it) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14f)
            })
        }

        val separator = DashedSeparatorView(this)
        cardView.addView(separator, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14f)).apply {
            topMargin = dp(14f)
        })

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val switchLabel = TextView(this).apply {
            text = "Jari bisa menggambar"
            setTextColor(Palette.INK)
            textSize = 19f
            typeface = Fonts.ui(context)
        }
        switchRow.addView(switchLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val switchBtn = FrameLayout(this).apply {
            val isChecked = fingerCanDraw
            background = SketchDrawable(
                fill = if (isChecked) Palette.YELLOW else Palette.CARD,
                stroke = Palette.INK,
                variant = 6
            )
            isClickable = true
            isFocusable = true
            contentDescription = "Jari bisa menggambar"
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                stateDescription = if (isChecked) "aktif" else "nonaktif"
            }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = fingerCanDraw
                }
            }
        }
        phoneSwitchBtn = switchBtn

        val knob = View(this).apply {
            val knobBg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Palette.INK)
            }
            background = knobBg
        }
        phoneSwitchKnob = knob
        val knobLp = FrameLayout.LayoutParams(dp(22f), dp(22f)).apply {
            topMargin = dp(4f)
            if (fingerCanDraw) {
                gravity = Gravity.TOP or Gravity.END
                marginEnd = dp(4f)
            } else {
                gravity = Gravity.TOP or Gravity.START
                marginStart = dp(4f)
            }
        }
        switchBtn.addView(knob, knobLp)

        switchBtn.setOnClickListener {
            val nextState = !fingerCanDraw
            setFingerDrawState(nextState)
        }

        switchRow.addView(switchBtn, LinearLayout.LayoutParams(dp(60f), dp(34f)))
        cardView.addView(switchRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4f)
        })

        cardView.addView(buildGestureRow(19f) {
            optionsPopup?.dismiss()
            showGestureSettingsDialog(this) {}
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8f)
        })

        showAnchoredPopover(cardView, anchor, 520f)
    }

    private class SelectFilterChips(context: Context) : LinearLayout(context) {
        private val chips = ArrayList<Pair<Int, FrameLayout>>()
        private val dpUnit = context.resources.displayMetrics.density
        var onToggle: ((Int) -> Unit)? = null

        private fun dp(v: Float): Int = (v * dpUnit).toInt()

        init {
            orientation = VERTICAL
            gravity = Gravity.START
            val items = listOf(
                Triple(0, "Tulisan", Icon.PEN),
                Triple(1, "Teks", Icon.TEXT),
                Triple(2, "Gambar", Icon.IMAGE)
            )
            for ((kind, label, ic) in items) {
                val chip = FrameLayout(context).apply {
                    isClickable = true
                    isFocusable = true
                    contentDescription = label
                    setOnClickListener { onToggle?.invoke(kind) }
                }
                val inner = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = false
                    isFocusable = false
                    setPadding(dp(12f), 0, dp(16f), 0)
                }
                val iconV = IconView(context).apply {
                    showSelection = false
                    isClickable = false
                    isFocusable = false
                    icon = ic
                    tint = Palette.INK
                    strokeWidthDp = 2f
                    contentDescription = label
                }
                inner.addView(iconV, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply {
                    marginEnd = dp(6f)
                })
                val labelView = TextView(context).apply {
                    text = label
                    setTextColor(Palette.INK)
                    textSize = 17f
                    typeface = Fonts.ui(context)
                }
                inner.addView(labelView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                chip.addView(inner, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                ))
                addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)).apply {
                    if (kind > 0) topMargin = dp(6f)
                })
                chips.add(Pair(kind, chip))
            }
        }

        fun refresh(onOf: (Int) -> Boolean) {
            for ((kind, chip) in chips) {
                val on = onOf(kind)
                chip.background = SketchDrawable(
                    fill = if (on) Palette.YELLOW else Palette.CARD,
                    stroke = Palette.INK,
                    variant = 5
                )
                chip.alpha = if (on) 1f else 0.55f
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    chip.stateDescription = if (on) "aktif" else "nonaktif"
                }
            }
        }
    }

    private fun isSelectFilterOn(kind: Int): Boolean = when (kind) {
        0 -> canvasView.selectStrokes
        1 -> canvasView.selectTexts
        else -> canvasView.selectImages
    }

    private fun refreshSelectChips() {
        phoneSelectChips?.refresh { isSelectFilterOn(it) }
        tabletSelectChips?.refresh { isSelectFilterOn(it) }
    }

    private fun toggleSelectFilter(kind: Int) {
        val strokes = if (kind == 0) !canvasView.selectStrokes else canvasView.selectStrokes
        val texts = if (kind == 1) !canvasView.selectTexts else canvasView.selectTexts
        val images = if (kind == 2) !canvasView.selectImages else canvasView.selectImages
        if (!strokes && !texts && !images) return
        canvasView.setSelectFilters(strokes, texts, images)
        refreshSelectChips()
        syncToolDots()
    }

    private fun newSelectFilterChips(): SelectFilterChips {
        val chips = SelectFilterChips(this)
        chips.onToggle = { toggleSelectFilter(it) }
        chips.refresh { isSelectFilterOn(it) }
        return chips
    }

    private fun showSelectFilterPopover(anchor: View) {
        optionsPopup?.dismiss()

        val cardView = PopoverCardView(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(20f))
        }

        val label = TextView(this).apply {
            text = "Pilih objek"
            setTextColor(Palette.INK_SOFT)
            textSize = 16f
            typeface = Fonts.ui(context)
        }
        cardView.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8f)
        })

        val chips = newSelectFilterChips()
        phoneSelectChips = chips
        cardView.addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        showAnchoredPopover(cardView, anchor, 320f)
    }

    private fun showAnchoredPopover(cardView: PopoverCardView, anchor: View, maxWidthDp: Float) {
        val maxAllowedW = dp(maxWidthDp)
        val availableW = (rootLayout.width - dp(24f)).coerceAtLeast(dp(200f))
        val targetW = Math.min(availableW, maxAllowedW)

        val popup = PopupWindow(
            cardView,
            targetW,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            setOnDismissListener {
                phoneSwitchBtn = null
                phoneSwitchKnob = null
                phoneSelectChips = null
                optionsPopup = null
            }
        }
        optionsPopup = popup

        val rootLoc = IntArray(2)
        rootLayout.getLocationOnScreen(rootLoc)
        val anchorLoc = IntArray(2)
        anchor.getLocationOnScreen(anchorLoc)

        val anchorCenterX = anchorLoc[0] + anchor.width * 0.5f
        val popupLeft = (anchorCenterX - targetW * 0.5f).toInt()
            .coerceIn(rootLoc[0] + dp(12f), rootLoc[0] + rootLayout.width - targetW - dp(12f))

        cardView.arrowCenterX = anchorCenterX - popupLeft

        cardView.measure(
            View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popH = cardView.measuredHeight
        val anchorTop = anchorLoc[1] - rootLoc[1]
        val aboveY = anchorTop - popH - dp(6f)
        val y = if (aboveY < dp(12f)) {
            cardView.arrowAtBottom = false
            (anchorTop + anchor.height + dp(6f))
                .coerceAtMost((rootLayout.height - popH - dp(12f)).coerceAtLeast(dp(12f)))
        } else {
            aboveY
        }

        popup.showAtLocation(rootLayout, Gravity.NO_GRAVITY, popupLeft, rootLoc[1] + y)
    }

    private fun buildPageBar(m: NotebookMeta): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pillContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44f)
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            setPadding(dp(4f), 0, dp(4f), 0)
        }

        val prevBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44f)
            contentDescription = "Halaman sebelumnya"
            setOnClickListener {
                if (currentPageIndex > 0) {
                    switchPage(currentPageIndex - 1)
                }
            }
        }
        val prevIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            contentDescription = "Halaman sebelumnya"
            icon = Icon.PREV
            tint = Palette.INK
            strokeWidthDp = 2.2f
        }
        btnPrevPage = prevIcon
        prevBtn.addView(prevIcon, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        pillContainer.addView(prevBtn, LinearLayout.LayoutParams(dp(44f), ViewGroup.LayoutParams.WRAP_CONTENT))

        val indicator = TextView(this).apply {
            text = "1 / ${m.pageCount}"
            setTextColor(Palette.INK)
            textSize = 21f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            minWidth = dp(62f)
        }
        pageIndicator = indicator
        pillContainer.addView(indicator, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val nextBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44f)
            contentDescription = "Halaman berikutnya"
            setOnClickListener {
                val currentM = meta ?: return@setOnClickListener
                if (currentPageIndex < currentM.pageCount - 1) {
                    switchPage(currentPageIndex + 1)
                }
            }
        }
        val nextIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            contentDescription = "Halaman berikutnya"
            icon = Icon.NEXT
            tint = Palette.INK
            strokeWidthDp = 2.2f
        }
        btnNextPage = nextIcon
        nextBtn.addView(nextIcon, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        pillContainer.addView(nextBtn, LinearLayout.LayoutParams(dp(44f), ViewGroup.LayoutParams.WRAP_CONTENT))

        bar.addView(pillContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val spacer = View(this)
        bar.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

        val rightGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val addBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44f)
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 1)
            setPadding(dp(12f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            contentDescription = "+ Halaman"
            setOnClickListener {
                addNewPage()
            }
        }
        val addIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            contentDescription = "+ Halaman"
            icon = Icon.ADD
            tint = Palette.INK
            strokeWidthDp = 2.4f
        }
        addBtn.addView(addIcon, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply {
            marginEnd = dp(6f)
        })
        val addText = TextView(this).apply {
            text = "Halaman"
            setTextColor(Palette.INK)
            textSize = 19f
            typeface = Fonts.ui(context)
        }
        addBtn.addView(addText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        btnAddPage = addBtn
        rightGroup.addView(addBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8f)
        })

        val delBtn = FrameLayout(this).apply {
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, round = true)
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44f)
            contentDescription = "Hapus halaman ini"
            setOnClickListener {
                confirmDeletePage()
            }
        }
        val delIcon = IconView(this).apply {
            showSelection = false
            isClickable = false
            isFocusable = false
            contentDescription = "Hapus halaman ini"
            icon = Icon.TRASH
            tint = Palette.RED
            strokeWidthDp = 2f
        }
        delBtn.addView(delIcon, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        btnDeletePage = delBtn
        rightGroup.addView(delBtn, LinearLayout.LayoutParams(dp(52f), ViewGroup.LayoutParams.WRAP_CONTENT))

        bar.addView(rightGroup, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        return object : LinearLayout(this) {
            init {
                orientation = bar.orientation
                gravity = bar.gravity
                while (bar.childCount > 0) {
                    val child = bar.getChildAt(0)
                    bar.removeViewAt(0)
                    addView(child)
                }
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxAllowed = dp(520f)
                val widthSize = MeasureSpec.getSize(widthMeasureSpec)
                val widthMode = MeasureSpec.getMode(widthMeasureSpec)
                val newWidthSpec = if (widthMode != MeasureSpec.UNSPECIFIED && widthSize > maxAllowed) {
                    MeasureSpec.makeMeasureSpec(maxAllowed, widthMode)
                } else {
                    widthMeasureSpec
                }
                super.onMeasure(newWidthSpec, heightMeasureSpec)
            }
        }
    }

    private fun updatePageIndicator() {
        val m = meta ?: return
        val currentDisplay = currentPageIndex + 1
        pageIndicator?.text = "$currentDisplay / ${m.pageCount}"
        tabletPagePill?.text = "$currentDisplay / ${m.pageCount}"
        btnPrevPage?.let {
            val enabled = currentPageIndex > 0
            it.parent?.let { p -> (p as View).isEnabled = enabled }
            it.alpha = if (enabled) 1.0f else 0.35f
        }
        btnNextPage?.let {
            val enabled = currentPageIndex < m.pageCount - 1
            it.parent?.let { p -> (p as View).isEnabled = enabled }
            it.alpha = if (enabled) 1.0f else 0.35f
        }
        val canDelete = m.pageCount > 1
        btnDeletePage?.visibility = if (canDelete) View.VISIBLE else View.GONE
        tabletBtnDeletePage?.visibility = if (canDelete) View.VISIBLE else View.GONE
    }

    private fun switchPage(targetIndex: Int) {
        if (targetIndex == currentPageIndex) return
        if (meta?.mode == NoteMode.PAGED) {
            canvasView.scrollToPage(targetIndex)
            return
        }
        flushAutosave(immediateThumb = false)
        canvasView.setPage(null)
        currentPageIndex = targetIndex
        meta?.lastPage = targetIndex
        saveMeta()
        loadPage(targetIndex)
        updatePageIndicator()
        meta?.let {
            rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${it.pageCount}")
        }
        if (isTablet) {
            refreshTabletPageRail()
        }
    }

    private fun addNewPage() {
        val m = meta ?: return
        if (isPageMutationPending) return
        if (m.mode == NoteMode.PAGED) {
            val s = pageStack ?: return
            flushAutosave(immediateThumb = false)
            val newIndex = m.pageCount
            val newPage = PageContent()
            invalidatePageThumbnails()
            isPageMutationPending = true
            canvasView.isEnabled = false
            repo.insertPage(notebookId, newIndex, m.pageCount + 1, newPage) { ok ->
                isPageMutationPending = false
                canvasView.isEnabled = !isCurrentPageLoadFailed
                if (!ok || pageStack !== s || meta !== m) {
                    Toast.makeText(this, "Gagal menambah halaman.", Toast.LENGTH_LONG).show()
                    return@insertPage
                }
                invalidatePageThumbnails()
                m.pageCount += 1
                m.lastPage = newIndex
                saveMeta()
                s.insertAt(newIndex, newPage)
                canvasView.scrollToPage(newIndex)
                updatePageIndicator()
                rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${m.pageCount}")
                if (isTablet) refreshTabletPageRail()
            }
            return
        }
        flushAutosave(immediateThumb = false)
        val newIndex = m.pageCount
        m.pageCount += 1
        m.lastPage = newIndex
        saveMeta()
        canvasView.setPage(null)
        currentPageIndex = newIndex
        loadPage(newIndex)
        updatePageIndicator()
        rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${m.pageCount}")
        if (isTablet) {
            refreshTabletPageRail()
        }
    }

    private fun confirmDeletePage() {
        val m = meta ?: return
        if (m.pageCount <= 1) return

        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            val pad = dp(20f)
            setPadding(pad, pad, pad, pad)
        }
        val titleV = TextView(this).apply {
            text = "Hapus Halaman"
            setTextColor(Palette.INK)
            textSize = 24f
            typeface = Fonts.hand(context, bold = true)
        }
        dialogView.addView(titleV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12f)
        })
        val messageV = TextView(this).apply {
            text = "Hapus halaman ini?"
            setTextColor(Palette.INK_SOFT)
            textSize = 18f
            typeface = Fonts.ui(context)
        }
        dialogView.addView(messageV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(20f)
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        var dialogRef: AlertDialog? = null

        val cancelBtn = TextView(this).apply {
            text = "Batal"
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK_SOFT, variant = 2)
            setPadding(dp(16f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
            }
        }
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)).apply {
            marginEnd = dp(10f)
        })

        val deleteBtn = TextView(this).apply {
            text = "Hapus"
            setTextColor(Palette.PAPER)
            textSize = 18f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.RED, stroke = Palette.INK, variant = 3)
            setPadding(dp(16f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
                executeDeleteCurrentPage()
            }
        }
        btnRow.addView(deleteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)))

        dialogView.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialogRef = AlertDialog.Builder(this)
            .setView(dialogView)
            .show().apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
            }
    }

    private fun executeDeleteCurrentPage() {
        val m = meta ?: return
        if (m.pageCount <= 1 || isPageMutationPending) return
        if (m.mode == NoteMode.PAGED) {
            val s = pageStack ?: return
            flushAutosave(immediateThumb = false)
            val deleteIdx = currentPageIndex
            val deletedPage = s.get(deleteIdx) ?: run {
                Toast.makeText(this, "Tunggu halaman selesai dimuat.", Toast.LENGTH_SHORT).show()
                return
            }
            val deletedSnapshot = deletedPage.snapshot()
            val prevPageCount = m.pageCount
            invalidatePageThumbnails()
            isPageMutationPending = true
            canvasView.isEnabled = false
            repo.deletePage(notebookId, deleteIdx, prevPageCount) { deleted ->
                isPageMutationPending = false
                canvasView.isEnabled = !isCurrentPageLoadFailed
                if (!deleted || pageStack !== s || meta !== m) {
                    Toast.makeText(this, "Gagal menghapus halaman.", Toast.LENGTH_LONG).show()
                    return@deletePage
                }
                failedPageSaves.remove(deletedPage)
                pageSaveFailed = failedPageSaves.isNotEmpty()
                clearSaveFailureIfRecovered()
                invalidatePageThumbnails()
                m.pageCount -= 1
                s.removeAt(deleteIdx)
                val nextIdx = if (deleteIdx >= m.pageCount) m.pageCount - 1 else deleteIdx
                currentPageIndex = nextIdx
                m.lastPage = nextIdx
                saveMeta()
                canvasView.scrollToPage(nextIdx)
                updatePageIndicator()
                rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${m.pageCount}")
                if (isTablet) refreshTabletPageRail()
                UndoBar.show(rootLayout, "Halaman dihapus", onUndo = {
                    val curMeta = meta ?: return@show
                    val curStack = pageStack ?: return@show
                    if (isPageMutationPending) return@show
                    val restoredCount = curMeta.pageCount + 1
                    invalidatePageThumbnails()
                    isPageMutationPending = true
                    canvasView.isEnabled = false
                    repo.insertPage(notebookId, deleteIdx, restoredCount, deletedSnapshot) { restored ->
                        isPageMutationPending = false
                        canvasView.isEnabled = !isCurrentPageLoadFailed
                        if (!restored || pageStack !== curStack || meta !== curMeta) {
                            Toast.makeText(this, "Gagal memulihkan halaman.", Toast.LENGTH_LONG).show()
                            return@insertPage
                        }
                        invalidatePageThumbnails()
                        curStack.insertAt(deleteIdx, deletedSnapshot)
                        curMeta.pageCount = restoredCount
                        curMeta.lastPage = deleteIdx
                        saveMeta()
                        currentPageIndex = deleteIdx
                        canvasView.scrollToPage(deleteIdx)
                        updatePageIndicator()
                        rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${curMeta.pageCount}")
                        if (isTablet) refreshTabletPageRail()
                    }
                })
            }
            return
        }
        val deleteIdx = currentPageIndex
        val deletedPage = canvasView.getPage() ?: run {
            Toast.makeText(this, "Tunggu halaman selesai dimuat.", Toast.LENGTH_SHORT).show()
            return
        }
        val deletedSnapshot = deletedPage.snapshot()
        val prevPageCount = m.pageCount
        invalidatePageThumbnails()
        isPageMutationPending = true
        canvasView.isEnabled = false
        repo.deletePage(notebookId, deleteIdx, prevPageCount) { deleted ->
            isPageMutationPending = false
            canvasView.isEnabled = !isCurrentPageLoadFailed
            if (!deleted || meta !== m) {
                Toast.makeText(this, "Gagal menghapus halaman.", Toast.LENGTH_LONG).show()
                return@deletePage
            }
            failedPageSaves.remove(deletedPage)
            pageSaveFailed = failedPageSaves.isNotEmpty()
            clearSaveFailureIfRecovered()
            invalidatePageThumbnails()
            m.pageCount -= 1
            val nextIdx = if (deleteIdx >= m.pageCount) m.pageCount - 1 else deleteIdx
            currentPageIndex = nextIdx
            m.lastPage = nextIdx
            saveMeta()
            canvasView.setPage(null)
            loadPage(nextIdx)
            updatePageIndicator()
            rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${m.pageCount}")
            if (isTablet) refreshTabletPageRail()
            UndoBar.show(rootLayout, "Halaman dihapus", onUndo = {
                val curMeta = meta ?: return@show
                if (isPageMutationPending) return@show
                val restoredCount = curMeta.pageCount + 1
                invalidatePageThumbnails()
                isPageMutationPending = true
                canvasView.isEnabled = false
                repo.insertPage(notebookId, deleteIdx, restoredCount, deletedSnapshot) { restored ->
                    isPageMutationPending = false
                    canvasView.isEnabled = !isCurrentPageLoadFailed
                    if (!restored || meta !== curMeta) {
                        Toast.makeText(this, "Gagal memulihkan halaman.", Toast.LENGTH_LONG).show()
                        return@insertPage
                    }
                    invalidatePageThumbnails()
                    curMeta.pageCount = restoredCount
                    curMeta.lastPage = deleteIdx
                    saveMeta()
                    currentPageIndex = deleteIdx
                    canvasView.setPage(null)
                    loadPage(deleteIdx)
                    updatePageIndicator()
                    rootLayout.announceForAccessibility("Halaman ${currentPageIndex + 1} dari ${curMeta.pageCount}")
                    if (isTablet) refreshTabletPageRail()
                }
            })
        }
    }

    private fun requestPagedPageLoad(index: Int, stack: PageStack) {
        if (stack.get(index) != null || loadingPages.contains(index)) return
        loadingPages.add(index)
        val genAtRequest = stack.generation
        repo.loadPageResult(notebookId, index, stillWanted = { index in pageWindowFirst..pageWindowLast }) { result ->
            loadingPages.remove(index)
            if (pageStack !== stack) return@loadPageResult
            if (stack.generation != genAtRequest) {
                if (index in pageWindowFirst..pageWindowLast && index in 0 until stack.pageCount) {
                    requestPagedPageLoad(index, stack)
                }
                return@loadPageResult
            }
            when (result) {
                is PageLoadResult.Loaded -> {
                    if (stack.get(index) == null) {
                        val attached = stack.attach(index, result.page)
                        ensurePageThumb(index, attached)
                        canvasView.invalidatePages()
                    }
                }
                is PageLoadResult.Failed -> Toast.makeText(this, "Gagal memuat halaman. Data asli tetap tersimpan.", Toast.LENGTH_LONG).show()
                is PageLoadResult.Skipped -> {
                    if (index in pageWindowFirst..pageWindowLast && index in 0 until stack.pageCount) {
                        requestPagedPageLoad(index, stack)
                    }
                }
            }
        }
    }

    private fun loadPage(index: Int) {
        pageLoadToken++
        val token = pageLoadToken
        isCurrentPageLoadFailed = false
        canvasView.isEnabled = false
        repo.loadPageResult(notebookId, index) { result ->
            if (token != pageLoadToken) return@loadPageResult
            when (result) {
                is PageLoadResult.Loaded -> {
                    isCurrentPageLoadFailed = false
                    canvasView.isEnabled = true
                    lastSavedRevision = result.page.revision
                    canvasView.setPage(result.page)
                    if (meta?.mode == NoteMode.PAGED) {
                        canvasView.fitPage()
                    }
                    updateUndoRedoState()
                    minimapView?.refresh()
                }
                is PageLoadResult.Failed -> {
                    isCurrentPageLoadFailed = true
                    Toast.makeText(this, "Gagal memuat halaman. Data asli tetap tersimpan.", Toast.LENGTH_LONG).show()
                }
                PageLoadResult.Skipped -> Unit
            }
        }
    }

    private fun showTextEditDialog(item: TextItem?, wx: Float, wy: Float) {
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            val pad = dp(20f)
            setPadding(pad, pad, pad, pad)
        }

        val titleV = TextView(this).apply {
            text = if (item == null) "Tambah Teks" else "Ubah Teks"
            setTextColor(Palette.INK)
            textSize = 24f
            typeface = Fonts.hand(context, bold = true)
        }
        dialogView.addView(titleV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14f)
        })

        val editText = EditText(this).apply {
            setText(item?.text ?: "")
            setSelection(text.length)
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK_SOFT, variant = 2)
            val p = dp(12f)
            setPadding(p, p, p, p)
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        dialogView.addView(editText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(18f)
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        var dialogRef: AlertDialog? = null

        if (item != null) {
            val deleteBtn = TextView(this).apply {
                text = "Hapus"
                setTextColor(Palette.PAPER)
                textSize = 17f
                typeface = Fonts.ui(context)
                gravity = Gravity.CENTER
                background = SketchDrawable(fill = Palette.RED, stroke = Palette.INK, variant = 3)
                setPadding(dp(14f), 0, dp(14f), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialogRef?.dismiss()
                    canvasView.applyTextEdit(item, wx, wy, "")
                }
            }
            btnRow.addView(deleteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)))
        }

        val spacer = View(this)
        btnRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

        val cancelBtn = TextView(this).apply {
            text = "Batal"
            setTextColor(Palette.INK)
            textSize = 17f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK_SOFT, variant = 2)
            setPadding(dp(14f), 0, dp(14f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
            }
        }
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)).apply {
            marginEnd = dp(8f)
        })

        val saveBtn = TextView(this).apply {
            text = "Simpan"
            setTextColor(Palette.PAPER)
            textSize = 17f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.INK, stroke = Palette.INK, variant = 3)
            setPadding(dp(16f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
                val newText = editText.text.toString()
                canvasView.applyTextEdit(item, wx, wy, newText)
            }
        }
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)))

        dialogView.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialogRef = AlertDialog.Builder(this)
            .setView(dialogView)
            .show().apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
            }
    }

    private fun scheduleAutosave() {
        mainHandler.removeCallbacks(autosaveRunnable)
        isAutosavePending = true
        mainHandler.postDelayed(autosaveRunnable, 1200L)
    }

    private fun confirmOrientationChange(target: PageOrientation) {
        val m = meta ?: return
        flushAutosave(immediateThumb = true)
        val count = m.pageCount
        val newW = target.pageW
        val newH = target.pageH
        var clipped = 0
        val box = RectF()
        fun finish() {
            val msg = StringBuilder("Orientasi halaman diubah ke ${if (target == PageOrientation.LANDSCAPE) "lanskap" else "potret"}. Riwayat urungkan akan direset.")
            if (clipped > 0) {
                msg.append("\n\n$clipped halaman punya tulisan di luar batas baru. Tulisan itu tersembunyi sampai orientasi dikembalikan.")
            }
            AlertDialog.Builder(this)
                .setTitle("Ubah orientasi?")
                .setMessage(msg.toString())
                .setNegativeButton("Batal", null)
                .setPositiveButton("Ubah") { _, _ ->
                    m.orientation = target
                    m.lastPage = currentPageIndex
                    isMetaDirty = true
                    saveMeta()
                    invalidatePageThumbnails()
                    repo.deleteAllThumbsAsync(notebookId, count)
                    recreate()
                }
                .show()
        }
        fun scan(i: Int) {
            if (i >= count) {
                finish()
                return
            }
            repo.loadPageResult(notebookId, i) { result ->
                val p = when (result) {
                    is PageLoadResult.Loaded -> result.page
                    is PageLoadResult.Failed, PageLoadResult.Skipped -> {
                        Toast.makeText(this, "Gagal memeriksa orientasi halaman.", Toast.LENGTH_LONG).show()
                        return@loadPageResult
                    }
                }
                var out = false
                for (st in p.strokes) {
                    if (st.worldBounds(box) && (box.right > newW || box.bottom > newH)) {
                        out = true
                        break
                    }
                }
                if (!out) {
                    for (t in p.texts) {
                        t.worldBounds(box)
                        if (box.right > newW || box.bottom > newH) {
                            out = true
                            break
                        }
                    }
                }
                if (!out) {
                    for (img in p.images) {
                        img.worldBounds(box)
                        if (box.right > newW || box.bottom > newH) {
                            out = true
                            break
                        }
                    }
                }
                if (out) clipped++
                scan(i + 1)
            }
        }
        scan(0)
    }

    private fun ensurePageThumb(idx: Int, page: PageContent) {
        if (repo.hasPageThumb(notebookId, idx)) return
        renderAndSavePageThumbnail(idx, page.snapshot(), onlyIfMissing = true)
    }

    private fun renderAndSavePageThumbnail(index: Int, snapshot: PageContent, onlyIfMissing: Boolean) {
        val generation = pageStructureGeneration
        val token = ++nextThumbnailToken
        thumbnailTokens[index] = token
        val imageProvider = ImageStore.provider(repo.imageDir(notebookId))
        val currentMeta = meta ?: return
        val isInfinite = currentMeta.mode == NoteMode.INFINITE
        val pageW = currentMeta.orientation.pageW
        val pageH = currentMeta.orientation.pageH
        pendingThumbnailRenders++
        thumbExecutor.execute {
            val bmp = if (onlyIfMissing && repo.hasPageThumb(notebookId, index)) {
                null
            } else {
                runCatching {
                    if (isInfinite) {
                        canvasView.renderInfiniteThumbnailSnapshot(snapshot, 192, imageProvider)
                    } else {
                        canvasView.renderPageThumbnailSnapshot(snapshot, 192, imageProvider, pageW, pageH)
                    }
                }.getOrNull()
            }
            val bytes = bmp?.let { runCatching { repo.encodeThumb(it) }.getOrNull() }
            mainHandler.post {
                if (bmp != null && !isDestroyed && !skipSavingOnExit && pageStructureGeneration == generation && thumbnailTokens[index] == token) {
                    if (bytes != null) repo.savePageThumbBytesAsync(notebookId, index, bytes)
                    if (!isFinishing) {
                        thumbMemoryCache.put("${notebookId}_$index", bmp)
                        railHolder(index)?.let { h ->
                            h.image.tag = null
                            h.image.setImageBitmap(bmp)
                            h.placeholder.visibility = View.GONE
                        }
                    }
                }
                pendingThumbnailRenders = (pendingThumbnailRenders - 1).coerceAtLeast(0)
                if (isExitSavePending && pendingThumbnailRenders == 0) checkExitSaveResults()
            }
        }
    }

    private fun invalidatePageThumbnails() {
        pageStructureGeneration++
        thumbnailTokens.clear()
        thumbMemoryCache.evictAll()
    }

    private fun savePageSnapshot(index: Int, page: PageContent, stack: PageStack? = null) {
        if (index < 0) return
        val revision = page.revision
        if (inFlightPageRevisions[page] == revision) return
        inFlightPageRevisions[page] = revision
        val snapshot = page.snapshot()
        repo.savePageSnapshotAsync(notebookId, index, snapshot) { ok ->
            if (isDestroyed) return@savePageSnapshotAsync
            if (inFlightPageRevisions[page] == revision) inFlightPageRevisions.remove(page)
            if (ok) {
                failedPageSaves.remove(page)
                pageSaveFailed = failedPageSaves.isNotEmpty()
                clearSaveFailureIfRecovered()
                if ((stack?.indexOf(page) ?: -1) >= 0) stack?.markSaved(page, revision)
                if (page.revision == revision && currentPageIndex == index && meta?.mode == NoteMode.INFINITE) {
                    lastSavedRevision = revision
                }
                if (pendingPageEvictions.remove(page)) {
                    val s = pageStack
                    val currentIndex = s?.indexOf(page) ?: -1
                    if (s != null && currentIndex >= 0 && (currentIndex < pageWindowFirst || currentIndex > pageWindowLast) && page.revision == revision) {
                        s.evict(currentIndex)
                        canvasView.invalidatePages()
                    } else if (s != null && currentIndex >= 0 && page.revision != revision) {
                        if (currentIndex < pageWindowFirst || currentIndex > pageWindowLast) pendingPageEvictions.add(page)
                        savePageSnapshot(currentIndex, page, s)
                    }
                }
                if (page.revision != revision) scheduleAutosave()
            } else {
                failedPageSaves.add(page)
                pageSaveFailed = true
                showSaveFailure()
            }
        }
        renderAndSavePageThumbnail(index, snapshot, onlyIfMissing = false)
    }

    private fun showSaveFailure() {
        if (isFinishing || isDestroyed || isExitSavePending) return
        if (!saveFailureShown) {
            saveFailureShown = true
            Toast.makeText(this, "Gagal menyimpan. Tulis akan mencoba lagi.", Toast.LENGTH_LONG).show()
        }
        mainHandler.removeCallbacks(saveRetryRunnable)
        mainHandler.postDelayed(saveRetryRunnable, saveRetryDelayMs)
    }

    private fun clearSaveFailureIfRecovered() {
        if (!pageSaveFailed && !metaSaveFailed) {
            saveFailureShown = false
            saveRetryDelayMs = 1000L
            mainHandler.removeCallbacks(saveRetryRunnable)
        }
    }

    private fun flushAutosave(immediateThumb: Boolean) {
        if (isPageMutationPending) return
        canvasView.commitPendingShape()
        mainHandler.removeCallbacks(autosaveRunnable)
        isAutosavePending = false

        val m = meta ?: return
        if (m.mode == NoteMode.PAGED) {
            val s = pageStack ?: return
            val dirty = s.dirtyPages()
            if (dirty.isNotEmpty()) {
                for ((idx, p) in dirty) {
                    savePageSnapshot(idx, p, s)
                }
            }
            saveMeta()
            return
        }
        if (isCurrentPageLoadFailed) {
            saveMeta()
            return
        }
        val page = canvasView.getPage()
        val currentRev = page?.revision
        if (page != null && currentRev != null && currentRev != lastSavedRevision) {
            savePageSnapshot(currentPageIndex, page)
        }

        saveMeta()
    }


    private var pendingExport: ExportOptions? = null
    private var exportCancel: java.util.concurrent.atomic.AtomicBoolean? = null
    private var pendingImageUri: android.net.Uri? = null

    private fun startExport(opts: ExportOptions) {
        val m = meta ?: return
        if (m.mode == NoteMode.PAGED && opts.pages.isEmpty()) return
        pendingExport = opts
        val safeTitle = m.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().ifEmpty { "Tulis" }
        val isPdf = opts.format == io.github.fadhil_sabar.tulis.export.ExportFormat.PDF
        if (!isPdf && m.mode == NoteMode.PAGED && opts.pages.size > 1) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_EXPORT_DIR)
            } catch (_: Exception) {
                pendingExport = null
                Toast.makeText(this, "Tidak ada aplikasi penyimpanan file", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val suffix = if (!isPdf && m.mode == NoteMode.PAGED) "_hal${opts.pages.first() + 1}" else ""
        val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = if (isPdf) "application/pdf" else "image/png"
            putExtra(android.content.Intent.EXTRA_TITLE, safeTitle + suffix + if (isPdf) ".pdf" else ".png")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_EXPORT)
        } catch (_: Exception) {
            pendingExport = null
            Toast.makeText(this, "Tidak ada aplikasi penyimpanan file", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMAGE) {
            val uri = data?.data
            if (resultCode != RESULT_OK || uri == null) return
            insertImageFromUri(uri)
            return
        }
        if (requestCode != REQ_EXPORT && requestCode != REQ_EXPORT_DIR) return
        val opts = pendingExport
        pendingExport = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null || opts == null) return
        if (requestCode == REQ_EXPORT_DIR) runExportPngDir(uri, opts) else runExport(uri, opts)
    }

    private fun insertImageFromUri(uri: android.net.Uri) {
        Toast.makeText(this, "Memuat gambar…", Toast.LENGTH_SHORT).show()
        repo.importImageAsync(notebookId, uri) { imp, err ->
            if (isFinishing || isDestroyed) return@importImageAsync
            if (imp != null && pendingImageUri == uri) pendingImageUri = null
            if (imp != null) {
                applyToolSelection(Tool.SELECT)
                if (!canvasView.insertImage(imp.name, imp.width, imp.height)) {
                    Toast.makeText(this, "Gagal menyisipkan gambar", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, err ?: "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportSnapshots(m: NotebookMeta): Pair<Map<Int, PageContent>, PageContent?>? {
        if (m.mode != NoteMode.PAGED) return emptyMap<Int, PageContent>() to canvasView.getPage()?.snapshot()
        val s = pageStack ?: return null
        val snapshots = HashMap<Int, PageContent>()
        for (i in s.residentIndices()) {
            s.get(i)?.let { snapshots[i] = it.snapshot() }
        }
        return snapshots to null
    }

    private fun runExportPngDir(treeUri: android.net.Uri, opts: ExportOptions) {
        val m = meta ?: return
        flushAutosave(immediateThumb = false)
        val (snapshots, _) = exportSnapshots(m) ?: return
        val indices = opts.pages.distinct().sorted()
        val safeTitle = m.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().ifEmpty { "Tulis" }
        val parentUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            treeUri, android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        )
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        exportCancel = cancel
        val progressDialog = ExportProgressDialog(this) { cancel.set(true) }
        val alive = { !isFinishing && !isDestroyed }

        repo.afterPending {
            Thread {
                val created = ArrayList<android.net.Uri>()
                var error: String? = null
                try {
                    val images = ImageStore.provider(repo.imageDir(notebookId))
                    for ((n, idx) in indices.withIndex()) {
                        if (cancel.get()) throw io.github.fadhil_sabar.tulis.export.ExportCancelled()
                        mainHandler.post { if (alive()) progressDialog.update("Halaman ${n + 1} dari ${indices.size}") }
                        val docUri = android.provider.DocumentsContract.createDocument(
                            contentResolver, parentUri, "image/png", "${safeTitle}_hal${idx + 1}.png"
                        ) ?: throw java.io.IOException("Tidak bisa membuat file")
                        created.add(docUri)
                        val job = ExportJob(
                            notebookId, m.mode, m.orientation, m.paperStyle, m.paperSpacing,
                            ExportOptions(io.github.fadhil_sabar.tulis.export.ExportFormat.PNG, listOf(idx), opts.withPaper),
                            listOf(idx), snapshots, null
                        )
                        val out = contentResolver.openOutputStream(docUri, "w") ?: throw java.io.IOException("Tidak bisa menulis file")
                        out.use {
                            Exporter.run(
                                job,
                                it,
                                cancel,
                                { p -> repo.loadPageSync(notebookId, p) },
                                { _, _ -> },
                                images = images
                            )
                        }
                    }
                } catch (e: io.github.fadhil_sabar.tulis.export.ExportCancelled) {
                    error = ""
                } catch (e: Throwable) {
                    error = e.message ?: "Ekspor gagal"
                }
                val err = error
                if (err != null) {
                    for (doc in created) {
                        try {
                            android.provider.DocumentsContract.deleteDocument(contentResolver, doc)
                        } catch (_: Throwable) {
                        }
                    }
                }
                mainHandler.post {
                    exportCancel = null
                    if (!alive()) return@post
                    progressDialog.dismiss()
                    val msg = when {
                        err == null -> "Ekspor selesai: ${created.size} file"
                        err.isEmpty() -> "Ekspor dibatalkan"
                        else -> "Ekspor gagal: $err"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }

    private fun runExport(uri: android.net.Uri, opts: ExportOptions) {
        val m = meta ?: return
        flushAutosave(immediateThumb = false)

        val (snapshots, infinitePage) = exportSnapshots(m) ?: return
        val indices = if (m.mode == NoteMode.PAGED) opts.pages.distinct().sorted() else listOf(0)

        val job = ExportJob(
            notebookId, m.mode, m.orientation, m.paperStyle, m.paperSpacing,
            opts, indices, snapshots, infinitePage
        )
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        exportCancel = cancel
        val progressDialog = ExportProgressDialog(this) { cancel.set(true) }
        val alive = { !isFinishing && !isDestroyed }

        repo.afterPending {
            Thread {
                var error: String? = null
                try {
                    val out = contentResolver.openOutputStream(uri, "w") ?: throw java.io.IOException("Tidak bisa menulis file")
                    val images = ImageStore.provider(repo.imageDir(notebookId))
                    out.use {
                        Exporter.run(
                            job,
                            it,
                            cancel,
                            { idx -> repo.loadPageSync(notebookId, idx) },
                            { n, total -> mainHandler.post { if (alive()) progressDialog.update("Halaman $n dari $total") } },
                            images = images
                        )
                    }
                } catch (e: io.github.fadhil_sabar.tulis.export.ExportCancelled) {
                    error = ""
                } catch (e: Throwable) {
                    error = e.message ?: "Ekspor gagal"
                }
                val err = error
                if (err != null) {
                    try {
                        android.provider.DocumentsContract.deleteDocument(contentResolver, uri)
                    } catch (_: Throwable) {
                    }
                }
                mainHandler.post {
                    exportCancel = null
                    if (!alive()) return@post
                    progressDialog.dismiss()
                    val msg = when {
                        err == null -> "Ekspor selesai"
                        err.isEmpty() -> "Ekspor dibatalkan"
                        else -> "Ekspor gagal: $err"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }

    private fun saveMeta() {
        mainHandler.removeCallbacks(saveMetaRunnable)
        mainHandler.postDelayed(saveMetaRunnable, 300L)
    }

    private fun writeMeta() {
        if (isPageMutationPending) return
        val m = meta ?: return
        if (isMetaDirty) {
            m.updatedAt = System.currentTimeMillis()
            isMetaDirty = false
        }
        if (m.mode == NoteMode.INFINITE) {
            m.vpScale = canvasView.viewport.scale
            m.vpTx = canvasView.viewport.tx
            m.vpTy = canvasView.viewport.ty
        } else {
            m.lastPage = currentPageIndex
        }
        repo.saveMetaAsync(m) { ok ->
            if (isFinishing || isDestroyed) return@saveMetaAsync
            if (ok) {
                metaSaveFailed = false
                clearSaveFailureIfRecovered()
            } else {
                metaSaveFailed = true
                showSaveFailure()
            }
        }
    }

    private fun showRenameSketchDialog() {
        val m = meta ?: return
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK, variant = 0)
            val pad = dp(20f)
            setPadding(pad, pad, pad, pad)
        }

        val titleV = TextView(this).apply {
            text = "Ganti Nama Notebook"
            setTextColor(Palette.INK)
            textSize = 24f
            typeface = Fonts.hand(context, bold = true)
        }
        dialogView.addView(titleV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14f)
        })

        val editText = EditText(this).apply {
            setText(m.title)
            setSelection(m.title.length)
            setTextColor(Palette.INK)
            textSize = 18f
            typeface = Fonts.ui(context)
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK_SOFT, variant = 2)
            val p = dp(12f)
            setPadding(p, p, p, p)
            isSingleLine = true
        }
        dialogView.addView(editText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(18f)
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        var dialogRef: AlertDialog? = null

        val cancelBtn = TextView(this).apply {
            text = "Batal"
            setTextColor(Palette.INK)
            textSize = 17f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.CARD, stroke = Palette.INK_SOFT, variant = 2)
            setPadding(dp(16f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
            }
        }
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)).apply {
            marginEnd = dp(10f)
        })

        val saveBtn = TextView(this).apply {
            text = "Simpan"
            setTextColor(Palette.PAPER)
            textSize = 17f
            typeface = Fonts.ui(context)
            gravity = Gravity.CENTER
            background = SketchDrawable(fill = Palette.INK, stroke = Palette.INK, variant = 3)
            setPadding(dp(16f), 0, dp(16f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialogRef?.dismiss()
                val newName = editText.text.toString().trim()
                if (newName.isNotEmpty() && newName != m.title) {
                    repo.rename(notebookId, newName)
                    m.title = newName
                    titleView.text = newName
                }
            }
        }
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44f)))

        dialogView.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialogRef = AlertDialog.Builder(this)
            .setView(dialogView)
            .show().apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
            }
    }

    private fun performAction(a: TapAction) {
        if (!::canvasView.isInitialized) return
        when (a) {
            TapAction.UNDO -> {
                canvasView.undo()
                updateUndoRedoState()
            }
            TapAction.REDO -> {
                canvasView.redo()
                updateUndoRedoState()
            }
            TapAction.TOGGLE_ERASER -> {
                if (activeTool == Tool.ERASER) {
                    applyToolSelection(eraserReturnTool ?: previousTool ?: Tool.PEN)
                } else {
                    val back = activeTool
                    applyToolSelection(Tool.ERASER)
                    eraserReturnTool = back
                }
            }
            TapAction.PREVIOUS_TOOL -> {
                previousTool?.let { applyToolSelection(it) }
            }
            TapAction.TOOL_PEN -> applyToolSelection(Tool.PEN)
            TapAction.TOOL_MARKER -> applyToolSelection(Tool.MARKER)
            TapAction.TOOL_HIGHLIGHTER -> applyToolSelection(Tool.HIGHLIGHTER)
            TapAction.TOOL_ERASER -> applyToolSelection(Tool.ERASER)
            TapAction.TOOL_TEXT -> applyToolSelection(Tool.TEXT)
            TapAction.TOOL_PAN -> applyToolSelection(Tool.PAN)
            TapAction.TOOL_SHAPE -> applyToolSelection(Tool.SHAPE)
            TapAction.TOOL_SELECT -> applyToolSelection(Tool.SELECT)
            TapAction.NONE -> Unit
        }
    }

    private fun handleStylusButtonMotionEvent(ev: MotionEvent): Boolean {
        val actionMasked = ev.actionMasked
        if (actionMasked != MotionEvent.ACTION_BUTTON_PRESS &&
            actionMasked != MotionEvent.ACTION_BUTTON_RELEASE
        ) {
            return false
        }
        val forward = when (ev.actionButton) {
            MotionEvent.BUTTON_BACK,
            MotionEvent.BUTTON_STYLUS_SECONDARY -> false
            MotionEvent.BUTTON_FORWARD -> true
            else -> return false
        }
        val action = UiPrefs.stylusAction(this, forward)
        if (action == TapAction.NONE) return false
        if (actionMasked == MotionEvent.ACTION_BUTTON_PRESS) {
            performAction(action)
        }
        return true
    }

    private fun isStylusKeyEvent(event: KeyEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_STYLUS) ||
            event.isFromSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)
        ) {
            return true
        }
        val dev = event.device ?: return false
        return dev.supportsSource(InputDevice.SOURCE_STYLUS) ||
            dev.supportsSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (handleStylusButtonMotionEvent(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (handleStylusButtonMotionEvent(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val forward = when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> false
            KeyEvent.KEYCODE_FORWARD,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> true
            else -> null
        }
        if (forward != null && isStylusKeyEvent(event)) {
            val action = UiPrefs.stylusAction(this, forward)
            if (action != TapAction.NONE) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            performAction(action)
                        }
                        return true
                    }
                    KeyEvent.ACTION_UP -> return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requestExitAfterSave() {
        if (isExitSavePending || isFinishing || isDestroyed) return
        isExitSavePending = true
        canvasView.isEnabled = false
        mainHandler.removeCallbacks(saveRetryRunnable)
        repo.afterPending {
            if (!isDestroyed) beginExitSave()
        }
    }

    private fun beginExitSave() {
        if (isPageMutationPending) {
            repo.afterPending {
                if (!isDestroyed) beginExitSave()
            }
            return
        }
        mainHandler.removeCallbacks(autosaveRunnable)
        mainHandler.removeCallbacks(saveMetaRunnable)
        flushAutosave(immediateThumb = true)
        writeMeta()
        checkExitSaveResults()
    }

    private fun checkExitSaveResults() {
        if (!isExitSavePending || isDestroyed || pendingThumbnailRenders > 0 || exitBarrierScheduled) return
        exitBarrierScheduled = true
        repo.afterPending {
            exitBarrierScheduled = false
            if (!isExitSavePending || isDestroyed) return@afterPending
            if (pendingThumbnailRenders > 0) {
                checkExitSaveResults()
                return@afterPending
            }
            if (pageSaveFailed || metaSaveFailed) {
                showExitSaveFailureDialog()
            } else {
                isExitSavePending = false
                exitSaveCompleted = true
                finish()
            }
        }
    }

    private fun showExitSaveFailureDialog() {
        isExitSavePending = false
        canvasView.isEnabled = !isCurrentPageLoadFailed && !isPageMutationPending
        AlertDialog.Builder(this)
            .setTitle("Gagal menyimpan")
            .setMessage("Perubahan belum tersimpan semua. Coba lagi atau keluar tanpa menyimpan.")
            .setPositiveButton("Coba lagi") { _, _ -> requestExitAfterSave() }
            .setNeutralButton("Keluar tanpa menyimpan") { _, _ ->
                skipSavingOnExit = true
                mainHandler.removeCallbacks(saveRetryRunnable)
                finish()
            }
            .setNegativeButton("Tetap di editor") { _, _ -> scheduleAutosave() }
            .setOnCancelListener { scheduleAutosave() }
            .show()
    }

    override fun onBackPressed() {
        requestExitAfterSave()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingImageUri?.let { outState.putString(KEY_PENDING_IMAGE, it.toString()) }
    }

    override fun onPause() {
        super.onPause()
        if (!exitSaveCompleted && !skipSavingOnExit) {
            flushAutosave(immediateThumb = true)
            mainHandler.removeCallbacks(saveMetaRunnable)
            writeMeta()
        }
        if (notebookId.isNotEmpty() && !skipSavingOnExit) {
            val id = notebookId
            val appContext = applicationContext
            repo.afterPending {
                if (!isPageMutationPending && !pageSaveFailed && !metaSaveFailed) {
                    io.github.fadhil_sabar.tulis.storage.VaultSync.get(appContext).requestSync(listOf(id))
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_UI_HIDDEN) {
            ImageCache.trim()
            pageStack?.trimEvictedHistory()
            if (::canvasView.isInitialized) canvasView.trimMemory()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(autosaveRunnable)
        mainHandler.removeCallbacks(saveRetryRunnable)
        mainHandler.removeCallbacks(saveMetaRunnable)
        exportCancel?.set(true)
        optionsPopup?.dismiss()
        thumbExecutor.shutdown()
        thumbMemoryCache.evictAll()
        canvasView.release()
    }
}
