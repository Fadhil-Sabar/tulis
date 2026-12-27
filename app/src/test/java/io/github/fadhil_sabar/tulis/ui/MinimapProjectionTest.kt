package io.github.fadhil_sabar.tulis.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinimapProjectionTest {

    @Test
    fun roundTripAndBitmapOverlayAlignment() {
        val world = WorldRect(-350f, -120f, 950f, 640f)
        val proj = MinimapProjection.create(
            world = world,
            mapLeft = 16f,
            mapTop = 16f,
            mapW = 448,
            mapH = 304
        )
        assertNotNull(proj)
        proj!!

        val points = listOf(
            -350f to -120f,
            950f to 640f,
            0f to 0f,
            312.75f to 204.25f,
            -800f to 1500f
        )
        for ((wx, wy) in points) {
            val vx = proj.worldToViewX(wx)
            val vy = proj.worldToViewY(wy)
            assertEquals(proj.mapLeft + proj.worldToBitmapX(wx), vx, 1e-4f)
            assertEquals(proj.mapTop + proj.worldToBitmapY(wy), vy, 1e-4f)
            assertEquals(wx, proj.viewToWorldX(vx), 1e-3f)
            assertEquals(wy, proj.viewToWorldY(vy), 1e-3f)
        }
    }

    @Test
    fun frozenProjectionMapsRepeatedMoveAtFixedPixelToStationaryWorldPoint() {
        val initialViewport = WorldRect(0f, 0f, 1000f, 700f)
        val initialWorld = MinimapProjection.computeTargetWorldBounds(
            previousWorld = null,
            contentBounds = null,
            viewportRect = initialViewport,
            pageChanged = true,
            contentShrank = false,
            layoutChanged = false
        )
        val frozen = MinimapProjection.create(initialWorld, 12f, 12f, 300, 210)!!
        val fixedX = 240f
        val fixedY = 160f

        val targetWx = frozen.viewToWorldX(frozen.clampViewX(fixedX))
        val targetWy = frozen.viewToWorldY(frozen.clampViewY(fixedY))

        repeat(25) {
            val moveWx = frozen.viewToWorldX(frozen.clampViewX(fixedX))
            val moveWy = frozen.viewToWorldY(frozen.clampViewY(fixedY))
            assertEquals(targetWx, moveWx, 0f)
            assertEquals(targetWy, moveWy, 0f)
        }
    }

    @Test
    fun ordinaryPanAndSmallZoomWithinExtentKeepWorldStable() {
        val content = WorldRect(0f, 0f, 1000f, 800f)
        val viewport = WorldRect(0f, 0f, 1000f, 800f)
        val initial = MinimapProjection.computeTargetWorldBounds(
            previousWorld = null,
            contentBounds = content,
            viewportRect = viewport,
            pageChanged = true,
            contentShrank = false,
            layoutChanged = false
        )

        val pannedInside = WorldRect(60f, 40f, 1060f, 840f)
        val afterPan = MinimapProjection.computeTargetWorldBounds(
            previousWorld = initial,
            contentBounds = content,
            viewportRect = pannedInside,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = false
        )
        assertEquals(initial, afterPan)

        val zoomedInside = WorldRect(150f, 120f, 850f, 680f)
        val afterZoom = MinimapProjection.computeTargetWorldBounds(
            previousWorld = initial,
            contentBounds = content,
            viewportRect = zoomedInside,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = false
        )
        assertEquals(initial, afterZoom)
    }

    @Test
    fun panOutsideReframesAndReturningDoesNotRetainUnboundedHistory() {
        val content = WorldRect(0f, 0f, 1000f, 800f)
        val homeViewport = WorldRect(0f, 0f, 1000f, 800f)
        val initial = MinimapProjection.computeTargetWorldBounds(
            previousWorld = null,
            contentBounds = content,
            viewportRect = homeViewport,
            pageChanged = true,
            contentShrank = false,
            layoutChanged = false
        )

        val farViewport = WorldRect(8000f, 0f, 9000f, 800f)
        val expanded = MinimapProjection.computeTargetWorldBounds(
            previousWorld = initial,
            contentBounds = content,
            viewportRect = farViewport,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = false
        )
        assertTrue(expanded.contains(farViewport))
        assertTrue(expanded.contains(content))
        assertNotEquals(initial, expanded)

        val returned = MinimapProjection.computeTargetWorldBounds(
            previousWorld = expanded,
            contentBounds = content,
            viewportRect = homeViewport,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = false
        )
        assertEquals(initial, returned)
    }

    @Test
    fun contentGrowthInsideKeepsFrameWhileOutsideOrShrinkOrLayoutReframes() {
        val initialContent = WorldRect(0f, 0f, 500f, 500f)
        val viewport = WorldRect(0f, 0f, 1000f, 800f)
        val initial = MinimapProjection.computeTargetWorldBounds(
            previousWorld = null,
            contentBounds = initialContent,
            viewportRect = viewport,
            pageChanged = true,
            contentShrank = false,
            layoutChanged = false
        )

        val appendedInside = WorldRect(0f, 0f, 700f, 600f)
        assertEquals(
            initial,
            MinimapProjection.computeTargetWorldBounds(
                previousWorld = initial,
                contentBounds = appendedInside,
                viewportRect = viewport,
                pageChanged = false,
                contentShrank = false,
                layoutChanged = false
            )
        )

        val appendedOutside = WorldRect(0f, 0f, 2000f, 1000f)
        val grown = MinimapProjection.computeTargetWorldBounds(
            previousWorld = initial,
            contentBounds = appendedOutside,
            viewportRect = viewport,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = false
        )
        assertTrue(grown.contains(appendedOutside))

        val shrunk = MinimapProjection.computeTargetWorldBounds(
            previousWorld = grown,
            contentBounds = initialContent,
            viewportRect = viewport,
            pageChanged = false,
            contentShrank = true,
            layoutChanged = false
        )
        assertEquals(initial, shrunk)

        val resizedViewport = WorldRect(0f, 0f, 750f, 600f)
        val afterLayout = MinimapProjection.computeTargetWorldBounds(
            previousWorld = initial,
            contentBounds = null,
            viewportRect = resizedViewport,
            pageChanged = false,
            contentShrank = false,
            layoutChanged = true
        )
        assertNotEquals(initial, afterLayout)
        assertTrue(afterLayout.contains(resizedViewport))
    }

    @Test
    fun invalidInputsReturnNull() {
        assertNull(MinimapProjection.create(WorldRect(10f, 10f, 10f, 20f), 0f, 0f, 100, 100))
        assertNull(MinimapProjection.create(WorldRect(0f, 0f, 100f, 100f), 0f, 0f, 0, 100))
        assertNull(MinimapProjection.create(WorldRect(Float.NaN, 0f, 100f, 100f), 0f, 0f, 100, 100))
    }

    @Test
    fun clampViewKeepsTouchInsideMapArea() {
        val proj = MinimapProjection.create(WorldRect(0f, 0f, 200f, 100f), 10f, 12f, 200, 100)!!
        assertEquals(10f, proj.clampViewX(-50f), 0f)
        assertEquals(210f, proj.clampViewX(500f), 0f)
        assertEquals(12f, proj.clampViewY(-10f), 0f)
        assertEquals(112f, proj.clampViewY(300f), 0f)
    }

    @Test
    fun letterboxClickInExtremeTallMapClampsToRepresentedWorld() {
        val world = WorldRect(100f, 50f, 5100f, 150f)
        val proj = MinimapProjection.create(world, mapLeft = 10f, mapTop = 12f, mapW = 200, mapH = 200)!!

        assertTrue(proj.viewToWorldY(proj.clampViewY(proj.mapTop)) < world.top - 1000f)
        assertTrue(proj.viewToWorldY(proj.clampViewY(proj.mapBottom)) > world.bottom + 1000f)

        assertEquals(world.top, proj.viewToClampedWorldY(proj.mapTop), 0f)
        assertEquals(world.bottom, proj.viewToClampedWorldY(proj.mapBottom), 0f)
        assertEquals(world.top, proj.viewToClampedWorldY(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(world.bottom, proj.viewToClampedWorldY(Float.POSITIVE_INFINITY), 0f)
        assertEquals(100f, proj.viewToClampedWorldY(proj.worldToViewY(100f)), 1e-3f)
        assertEquals(world.left, proj.viewToClampedWorldX(proj.mapLeft - 100f), 0f)
        assertEquals(world.right, proj.viewToClampedWorldX(proj.mapRight + 100f), 0f)
        assertEquals(2600f, proj.viewToClampedWorldX(proj.worldToViewX(2600f)), 1e-2f)
    }

    @Test
    fun letterboxClickInExtremeWideMapClampsToRepresentedWorld() {
        val world = WorldRect(20f, -1000f, 120f, 4000f)
        val proj = MinimapProjection.create(world, mapLeft = 8f, mapTop = 6f, mapW = 400, mapH = 100)!!

        assertTrue(proj.viewToWorldX(proj.clampViewX(proj.mapLeft)) < world.left - 1000f)
        assertTrue(proj.viewToWorldX(proj.clampViewX(proj.mapRight)) > world.right + 1000f)

        assertEquals(world.left, proj.viewToClampedWorldX(proj.mapLeft), 0f)
        assertEquals(world.right, proj.viewToClampedWorldX(proj.mapRight), 0f)
        assertEquals(world.left, proj.viewToClampedWorldX(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(world.right, proj.viewToClampedWorldX(Float.POSITIVE_INFINITY), 0f)
        assertEquals(70f, proj.viewToClampedWorldX(proj.worldToViewX(70f)), 1e-3f)
        assertEquals(world.top, proj.viewToClampedWorldY(proj.mapTop - 100f), 0f)
        assertEquals(world.bottom, proj.viewToClampedWorldY(proj.mapBottom + 100f), 0f)
        assertEquals(1500f, proj.viewToClampedWorldY(proj.worldToViewY(1500f)), 1e-2f)
    }

    @Test
    fun subUnitWorldAndClampWorldHelpersStayStrictlyInsideWorld() {
        val world = WorldRect(10f, 20f, 10.2f, 20.4f)
        val proj = MinimapProjection.create(world, mapLeft = 0f, mapTop = 0f, mapW = 100, mapH = 100)!!

        assertEquals(world.left, proj.clampWorldX(9.5f), 0f)
        assertEquals(world.right, proj.clampWorldX(10.8f), 0f)
        assertEquals(world.top, proj.clampWorldY(19.5f), 0f)
        assertEquals(world.bottom, proj.clampWorldY(21.0f), 0f)

        assertEquals(world.left, proj.viewToClampedWorldX(0f), 0f)
        assertEquals(world.right, proj.viewToClampedWorldX(100f), 0f)
        assertEquals(world.top, proj.viewToClampedWorldY(0f), 0f)
        assertEquals(world.bottom, proj.viewToClampedWorldY(100f), 0f)
    }
}
