package io.github.fadhil_sabar.tulis.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PalmRejectionPolicyTest {

    private val threshold = 80f

    @Test
    fun nonFingerOrUnknownToolIsNeverRejected() {
        assertFalse(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = false,
                touchMajorPx = 500f,
                palmThresholdPx = threshold,
                eventTimeMs = 1000L,
                lastStylusEventTimeMs = 1000L,
                hasStylusEventTime = true,
                stylusActive = true
            )
        )
        assertFalse(PalmRejectionPolicy.isPalmSized(isFingerOrUnknown = false, touchMajorPx = 500f, palmThresholdPx = threshold))
    }

    @Test
    fun fingerAndUnknownRejectedWhenPalmSized() {
        assertTrue(PalmRejectionPolicy.isPalmSized(isFingerOrUnknown = true, touchMajorPx = threshold + 0.1f, palmThresholdPx = threshold))
        assertFalse(PalmRejectionPolicy.isPalmSized(isFingerOrUnknown = true, touchMajorPx = threshold, palmThresholdPx = threshold))
        assertTrue(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = true,
                touchMajorPx = threshold + 1f,
                palmThresholdPx = threshold,
                eventTimeMs = 5000L,
                lastStylusEventTimeMs = 0L,
                hasStylusEventTime = false,
                stylusActive = false
            )
        )
    }

    @Test
    fun fingerAndUnknownRejectedWhileStylusActiveOrRecent() {
        assertTrue(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = true,
                touchMajorPx = 12f,
                palmThresholdPx = threshold,
                eventTimeMs = 5000L,
                lastStylusEventTimeMs = 0L,
                hasStylusEventTime = false,
                stylusActive = true
            )
        )
        assertTrue(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = true,
                touchMajorPx = 12f,
                palmThresholdPx = threshold,
                eventTimeMs = 1500L,
                lastStylusEventTimeMs = 1000L,
                hasStylusEventTime = true,
                stylusActive = false
            )
        )
        assertFalse(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = true,
                touchMajorPx = 12f,
                palmThresholdPx = threshold,
                eventTimeMs = 1501L,
                lastStylusEventTimeMs = 1000L,
                hasStylusEventTime = true,
                stylusActive = false
            )
        )
    }

    @Test
    fun nanTouchMajorDoesNotFalsePositive() {
        assertFalse(PalmRejectionPolicy.isPalmSized(isFingerOrUnknown = true, touchMajorPx = Float.NaN, palmThresholdPx = threshold))
        assertFalse(
            PalmRejectionPolicy.shouldRejectPointer(
                isFingerOrUnknown = true,
                touchMajorPx = Float.NaN,
                palmThresholdPx = threshold,
                eventTimeMs = 2000L,
                lastStylusEventTimeMs = 0L,
                hasStylusEventTime = false,
                stylusActive = false
            )
        )
    }

    @Test
    fun stylusWindowTrackerIsMonotonicAndHandlesZeroTimestamp() {
        val tracker = StylusWindowTracker()
        assertFalse(tracker.isRecent(0L))
        tracker.record(0L)
        assertTrue(tracker.isRecent(0L))
        assertTrue(tracker.isRecent(500L))
        assertFalse(tracker.isRecent(501L))

        tracker.record(1000L)
        tracker.record(900L)
        assertEquals(1000L, tracker.lastEventTimeMs)
        assertFalse(tracker.isRecent(999L))
        assertTrue(tracker.isRecent(1200L))
    }

    @Test
    fun rollbackAppliesOnlyToRecentBoundedMutatedGesture() {
        val snap = ViewportRollbackSnapshot()
        snap.capture(eventTimeMs = 1000L, scale = 2f, tx = 10f, ty = 20f, hasUserMovedViewport = false)
        assertFalse(snap.shouldRollback(eventTimeMs = 1100L, currentScale = 2f, maxPanPx = 240f))

        snap.markMove(30f, 40f)
        assertTrue(snap.shouldRollback(eventTimeMs = 1200L, currentScale = 2f, maxPanPx = 240f))
        assertTrue(snap.shouldRollback(eventTimeMs = 1300L, currentScale = 2.6f, maxPanPx = 240f))
        assertFalse(snap.shouldRollback(eventTimeMs = 1301L, currentScale = 2f, maxPanPx = 240f))
        assertFalse(snap.shouldRollback(eventTimeMs = 1200L, currentScale = 2.8f, maxPanPx = 240f))
        assertFalse(snap.shouldRollback(eventTimeMs = 1200L, currentScale = 1.4f, maxPanPx = 240f))

        snap.markMove(200f, 0f)
        assertFalse(snap.shouldRollback(eventTimeMs = 1200L, currentScale = 2f, maxPanPx = 240f))

        snap.clear()
        assertFalse(snap.shouldRollback(eventTimeMs = 1200L, currentScale = 2f, maxPanPx = 240f))
    }

    @Test
    fun rollbackAllowsSmallZoomAndTracksFocusDrift() {
        val snap = ViewportRollbackSnapshot()
        snap.capture(eventTimeMs = 500L, scale = 1f, tx = 0f, ty = 0f, hasUserMovedViewport = true)
        snap.markMove(12f, 16f)
        assertTrue(snap.shouldRollback(eventTimeMs = 650L, currentScale = 1.2f, maxPanPx = 100f))
        assertFalse(snap.shouldRollback(eventTimeMs = 499L, currentScale = 1.2f, maxPanPx = 100f))
        snap.markMove(90f, 0f)
        assertFalse(snap.shouldRollback(eventTimeMs = 650L, currentScale = 1.2f, maxPanPx = 100f))
    }
}
