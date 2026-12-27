package io.github.fadhil_sabar.tulis.canvas

import android.view.MotionEvent
import kotlin.math.hypot

internal object PalmRejectionPolicy {
    const val PALM_MAJOR_THRESHOLD_DP = 40f
    const val STYLUS_WINDOW_MS = 500L
    const val ROLLBACK_MAX_DURATION_MS = 300L
    const val ROLLBACK_MAX_DISTANCE_DP = 120f
    const val ROLLBACK_MAX_SCALE_RATIO = 1.35f

    fun isFingerOrUnknownTool(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_FINGER || toolType == MotionEvent.TOOL_TYPE_UNKNOWN

    fun isPalmSized(
        isFingerOrUnknown: Boolean,
        touchMajorPx: Float,
        palmThresholdPx: Float
    ): Boolean = isFingerOrUnknown && touchMajorPx > palmThresholdPx

    fun isWithinStylusWindow(
        eventTimeMs: Long,
        lastStylusEventTimeMs: Long,
        hasStylusEventTime: Boolean
    ): Boolean {
        if (!hasStylusEventTime) return false
        return (eventTimeMs - lastStylusEventTimeMs) in 0L..STYLUS_WINDOW_MS
    }

    fun shouldRejectPointer(
        isFingerOrUnknown: Boolean,
        touchMajorPx: Float,
        palmThresholdPx: Float,
        eventTimeMs: Long,
        lastStylusEventTimeMs: Long,
        hasStylusEventTime: Boolean,
        stylusActive: Boolean
    ): Boolean {
        if (!isFingerOrUnknown) return false
        if (touchMajorPx > palmThresholdPx) return true
        if (stylusActive) return true
        return isWithinStylusWindow(eventTimeMs, lastStylusEventTimeMs, hasStylusEventTime)
    }
}

internal class StylusWindowTracker {
    var lastEventTimeMs: Long = 0L
        private set
    var hasEventTime: Boolean = false
        private set

    fun record(eventTimeMs: Long) {
        if (!hasEventTime || eventTimeMs >= lastEventTimeMs) {
            lastEventTimeMs = eventTimeMs
            hasEventTime = true
        }
    }

    fun isRecent(eventTimeMs: Long): Boolean =
        PalmRejectionPolicy.isWithinStylusWindow(eventTimeMs, lastEventTimeMs, hasEventTime)
}

internal class ViewportRollbackSnapshot {
    var active: Boolean = false
        private set
    var scale: Float = 1f
        private set
    var tx: Float = 0f
        private set
    var ty: Float = 0f
        private set
    var hasUserMovedViewport: Boolean = false
        private set
    private var startTimeMs: Long = 0L
    private var mutated: Boolean = false
    private var totalPanPx: Float = 0f

    fun capture(
        eventTimeMs: Long,
        scale: Float,
        tx: Float,
        ty: Float,
        hasUserMovedViewport: Boolean
    ) {
        active = true
        startTimeMs = eventTimeMs
        this.scale = scale
        this.tx = tx
        this.ty = ty
        this.hasUserMovedViewport = hasUserMovedViewport
        mutated = false
        totalPanPx = 0f
    }

    fun markMove(dx: Float, dy: Float) {
        if (!active) return
        mutated = true
        totalPanPx += hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    fun shouldRollback(
        eventTimeMs: Long,
        currentScale: Float,
        maxPanPx: Float
    ): Boolean {
        if (!active || !mutated) return false
        if (eventTimeMs - startTimeMs !in 0L..PalmRejectionPolicy.ROLLBACK_MAX_DURATION_MS) return false
        if (totalPanPx > maxPanPx) return false
        if (scale <= 0f || currentScale <= 0f) return false
        val ratio = if (currentScale >= scale) currentScale / scale else scale / currentScale
        return ratio <= PalmRejectionPolicy.ROLLBACK_MAX_SCALE_RATIO
    }

    fun clear() {
        active = false
        mutated = false
        totalPanPx = 0f
    }
}
