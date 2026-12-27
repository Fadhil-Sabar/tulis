package io.github.fadhil_sabar.tulis.ui

import kotlin.math.abs
import kotlin.math.max

internal data class WorldRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean
        get() = !left.isFinite() ||
            !top.isFinite() ||
            !right.isFinite() ||
            !bottom.isFinite() ||
            right <= left ||
            bottom <= top

    fun contains(other: WorldRect): Boolean {
        if (isEmpty || other.isEmpty) return false
        return other.left >= left &&
            other.top >= top &&
            other.right <= right &&
            other.bottom <= bottom
    }

    fun union(other: WorldRect): WorldRect {
        if (isEmpty) return other
        if (other.isEmpty) return this
        return WorldRect(
            left = minOf(left, other.left),
            top = minOf(top, other.top),
            right = maxOf(right, other.right),
            bottom = maxOf(bottom, other.bottom)
        )
    }

    fun inset(dx: Float, dy: Float): WorldRect {
        return WorldRect(left + dx, top + dy, right - dx, bottom - dy)
    }
}

internal data class MinimapProjection(
    val world: WorldRect,
    val mapLeft: Float,
    val mapTop: Float,
    val mapW: Int,
    val mapH: Int,
    val scale: Float,
    val bitmapOx: Float,
    val bitmapOy: Float
) {
    val mapRight: Float get() = mapLeft + mapW
    val mapBottom: Float get() = mapTop + mapH
    val viewOx: Float get() = mapLeft + bitmapOx
    val viewOy: Float get() = mapTop + bitmapOy

    fun worldToBitmapX(wx: Float): Float = wx * scale + bitmapOx
    fun worldToBitmapY(wy: Float): Float = wy * scale + bitmapOy

    fun worldToViewX(wx: Float): Float = wx * scale + viewOx
    fun worldToViewY(wy: Float): Float = wy * scale + viewOy

    fun viewToWorldX(vx: Float): Float = (vx - viewOx) / scale
    fun viewToWorldY(vy: Float): Float = (vy - viewOy) / scale

    fun clampViewX(vx: Float): Float = vx.coerceIn(mapLeft, mapRight)
    fun clampViewY(vy: Float): Float = vy.coerceIn(mapTop, mapBottom)

    fun clampWorldX(wx: Float): Float = wx.coerceIn(world.left, world.right)
    fun clampWorldY(wy: Float): Float = wy.coerceIn(world.top, world.bottom)

    fun viewToClampedWorldX(vx: Float): Float = clampWorldX(viewToWorldX(clampViewX(vx)))
    fun viewToClampedWorldY(vy: Float): Float = clampWorldY(viewToWorldY(clampViewY(vy)))

    companion object {
        private const val SIGNIFICANT_CHANGE_RATIO = 0.02f
        private const val OVERSIZED_SHRINK_RATIO = 0.50f
        private const val MIN_WORLD_PAD = 20f
        private const val WORLD_PAD_RATIO = 0.10f

        fun create(
            world: WorldRect,
            mapLeft: Float,
            mapTop: Float,
            mapW: Int,
            mapH: Int
        ): MinimapProjection? {
            if (world.isEmpty || mapW <= 0 || mapH <= 0) return null
            if (!mapLeft.isFinite() || !mapTop.isFinite()) return null
            val rw = max(1f, world.width)
            val rh = max(1f, world.height)
            if (!rw.isFinite() || !rh.isFinite()) return null
            val scale = minOf(mapW.toFloat() / rw, mapH.toFloat() / rh)
            if (scale <= 0f || !scale.isFinite()) return null
            val scaledW = rw * scale
            val scaledH = rh * scale
            val bitmapOx = (mapW - scaledW) * 0.5f - world.left * scale
            val bitmapOy = (mapH - scaledH) * 0.5f - world.top * scale
            return MinimapProjection(world, mapLeft, mapTop, mapW, mapH, scale, bitmapOx, bitmapOy)
        }

        fun padWorldRect(rect: WorldRect): WorldRect {
            val w = max(0f, rect.width)
            val h = max(0f, rect.height)
            val pad = max(MIN_WORLD_PAD, max(w * WORLD_PAD_RATIO, h * WORLD_PAD_RATIO))
            return rect.inset(-pad, -pad)
        }

        fun hasWorldBoundsChangedSignificantly(old: WorldRect, new: WorldRect): Boolean {
            if (old.isEmpty || new.isEmpty) return true
            val denomW = max(1f, old.width)
            val denomH = max(1f, old.height)
            val dw = abs(new.width - old.width) / denomW
            val dh = abs(new.height - old.height) / denomH
            val dl = abs(new.left - old.left) / denomW
            val dt = abs(new.top - old.top) / denomH
            return dw > SIGNIFICANT_CHANGE_RATIO ||
                dh > SIGNIFICANT_CHANGE_RATIO ||
                dl > SIGNIFICANT_CHANGE_RATIO ||
                dt > SIGNIFICANT_CHANGE_RATIO
        }

        fun isExcessivelyOversized(previous: WorldRect, tight: WorldRect): Boolean {
            if (previous.isEmpty || tight.isEmpty) return false
            return tight.width < previous.width * OVERSIZED_SHRINK_RATIO ||
                tight.height < previous.height * OVERSIZED_SHRINK_RATIO
        }

        fun computeTargetWorldBounds(
            previousWorld: WorldRect?,
            contentBounds: WorldRect?,
            viewportRect: WorldRect,
            pageChanged: Boolean,
            contentShrank: Boolean,
            layoutChanged: Boolean
        ): WorldRect {
            val base = if (contentBounds != null && !contentBounds.isEmpty) {
                contentBounds.union(viewportRect)
            } else {
                viewportRect
            }
            val tight = padWorldRect(base)

            if (previousWorld == null || previousWorld.isEmpty || pageChanged) {
                return tight
            }
            if (!previousWorld.contains(viewportRect)) {
                return tight
            }
            if (contentBounds != null && !contentBounds.isEmpty && !previousWorld.contains(contentBounds)) {
                return tight
            }
            if ((contentShrank || layoutChanged) && hasWorldBoundsChangedSignificantly(previousWorld, tight)) {
                return tight
            }
            if (isExcessivelyOversized(previousWorld, tight)) {
                return tight
            }
            return previousWorld
        }
    }
}
