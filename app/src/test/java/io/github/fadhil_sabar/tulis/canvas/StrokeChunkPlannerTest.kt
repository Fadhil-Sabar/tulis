package io.github.fadhil_sabar.tulis.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.IdentityHashMap
import kotlin.random.Random

private class Item(val id: Int)

private fun makeItems(count: Int, start: Int = 0): List<Item> = List(count) { Item(start + it) }

private fun sizes(planner: StrokeChunkPlanner<Item>): List<Int> = planner.chunks.map { it.items.size }

private fun StrokeChunkPlanner<Item>.settle() = chunks.forEach { it.changed = false }

private fun sameIdentity(a: List<Item>, b: List<Item>): Boolean =
    a.size == b.size && a.indices.all { a[it] === b[it] }

private fun assertFlat(planner: StrokeChunkPlanner<Item>, expected: List<Item>) {
    val flat = planner.chunks.flatMap { it.items }
    assertEquals(expected.size, flat.size)
    assertTrue(sameIdentity(expected, flat))
}

private fun assertKept(planner: StrokeChunkPlanner<Item>, chunk: StrokeChunk<Item>) {
    assertTrue(planner.chunks.any { it === chunk })
    assertFalse(chunk.changed)
}

class StrokeChunkPlannerTest {

    @Test
    fun initialBuildSplitsIntoTargetSizedChunks() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        val dropped = planner.reconcile(items)
        assertTrue(dropped.isEmpty())
        assertEquals(listOf(48, 48, 4), sizes(planner))
        assertTrue(planner.chunks.all { it.changed })
        assertFlat(planner, items)
    }

    @Test
    fun appendChangesOnlyLastChunk() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val next = items + Item(100)
        val dropped = planner.reconcile(next)
        assertTrue(dropped.isEmpty())
        assertEquals(3, planner.chunks.size)
        assertSame(before[0], planner.chunks[0])
        assertSame(before[1], planner.chunks[1])
        assertSame(before[2], planner.chunks[2])
        assertFalse(before[0].changed)
        assertFalse(before[1].changed)
        assertTrue(before[2].changed)
        assertEquals(listOf(48, 48, 5), sizes(planner))
        assertFlat(planner, next)
    }

    @Test
    fun removingOneItemChangesOnlyItsChunk() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val next = items.toMutableList().apply { removeAt(60) }
        val dropped = planner.reconcile(next)
        assertTrue(dropped.isEmpty())
        assertEquals(3, planner.chunks.size)
        assertSame(before[0], planner.chunks[0])
        assertFalse(before[0].changed)
        assertSame(before[1], planner.chunks[1])
        assertTrue(before[1].changed)
        assertSame(before[2], planner.chunks[2])
        assertFalse(before[2].changed)
        assertEquals(listOf(48, 47, 4), sizes(planner))
        assertFlat(planner, next)
    }

    @Test
    fun replacingOneItemInMiddleChangesAtMostTwoChunksAndStaysBounded() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val first = items.toMutableList().apply { set(60, Item(1000)) }
        planner.reconcile(first)
        assertTrue(planner.chunks.count { it.changed } <= 2)
        assertSame(before[0], planner.chunks[0])
        assertFalse(before[0].changed)
        assertSame(before[2], planner.chunks[2])
        assertFalse(before[2].changed)
        assertFlat(planner, first)
        planner.settle()
        var current: List<Item> = first
        for (step in 0 until 300) {
            val next = current.toMutableList().apply { set(50 + step % 40, Item(2000 + step)) }
            planner.reconcile(next)
            assertTrue(planner.chunks.count { it.changed } <= 2)
            assertEquals(3, planner.chunks.size)
            assertTrue(planner.chunks.all { it.items.size <= 96 })
            assertFlat(planner, next)
            planner.settle()
            current = next
        }
    }

    @Test
    fun replacingRunOf150ItemsKeepsUntouchedChunks() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(300)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val next = items.toMutableList()
        for (i in 50 until 200) next[i] = Item(3000 + i)
        val dropped = planner.reconcile(next)
        assertFlat(planner, next)
        assertTrue(planner.chunks.all { it.items.size in 1..96 })
        assertKept(planner, before[0])
        assertKept(planner, before[5])
        assertKept(planner, before[6])
        assertTrue(dropped.all { d -> planner.chunks.none { it === d } })
    }

    @Test
    fun moveFirstItemToEndLikeUndoOfErase() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val next = items.drop(1) + items[0]
        val dropped = planner.reconcile(next)
        assertTrue(dropped.isEmpty())
        assertEquals(3, planner.chunks.size)
        assertSame(before[0], planner.chunks[0])
        assertTrue(before[0].changed)
        assertSame(before[1], planner.chunks[1])
        assertFalse(before[1].changed)
        assertSame(before[2], planner.chunks[2])
        assertTrue(before[2].changed)
        assertEquals(listOf(47, 48, 5), sizes(planner))
        assertFlat(planner, next)
    }

    @Test
    fun chunkSizeNeverExceedsMax() {
        val planner = StrokeChunkPlanner<Item>()
        val big = makeItems(1000)
        planner.reconcile(big)
        assertTrue(planner.chunks.all { it.items.size <= 96 })
        val grown = makeItems(200, 2000) + big
        planner.reconcile(grown)
        assertTrue(planner.chunks.all { it.items.size in 1..96 })
        assertFlat(planner, grown)
        val shrunk = grown.filterIndexed { i, _ -> i % 3 != 0 }
        planner.reconcile(shrunk)
        assertTrue(planner.chunks.all { it.items.size in 1..96 })
        assertFlat(planner, shrunk)
    }

    @Test
    fun duplicateItemsKeepOrder() {
        val planner = StrokeChunkPlanner<Item>()
        val x = Item(0)
        val y = Item(1)
        val first = listOf(x, x, y)
        planner.reconcile(first)
        assertFlat(planner, first)
        planner.settle()
        val second = listOf(x, y, x, x)
        planner.reconcile(second)
        assertFlat(planner, second)
        val third = List(200) { x } + List(100) { y } + List(150) { x }
        planner.reconcile(third)
        assertTrue(planner.chunks.all { it.items.size in 1..96 })
        assertFlat(planner, third)
        val fourth = List(120) { x }
        planner.reconcile(fourth)
        assertFlat(planner, fourth)
    }

    @Test
    fun clearAndEmptyNextDropEverything() {
        val planner = StrokeChunkPlanner<Item>()
        planner.reconcile(makeItems(100))
        planner.settle()
        val before = planner.chunks.toList()
        val dropped = planner.reconcile(emptyList())
        assertEquals(before.size, dropped.size)
        before.forEachIndexed { i, chunk -> assertSame(chunk, dropped[i]) }
        assertTrue(planner.chunks.isEmpty())
        planner.reconcile(makeItems(10))
        planner.settle()
        val cleared = planner.clear()
        assertEquals(1, cleared.size)
        assertTrue(planner.chunks.isEmpty())
        assertTrue(planner.clear().isEmpty())
    }

    @Test
    fun identicalNextReturnsEmptyWithoutTouchingChunks() {
        val planner = StrokeChunkPlanner<Item>()
        val items = makeItems(100)
        planner.reconcile(items)
        planner.settle()
        val before = planner.chunks.toList()
        val dropped = planner.reconcile(items.toList())
        assertTrue(dropped.isEmpty())
        assertTrue(planner.chunks.none { it.changed })
        before.forEachIndexed { i, chunk -> assertSame(chunk, planner.chunks[i]) }
    }

    @Test
    fun randomOperationsKeepInvariants() {
        val planner = StrokeChunkPlanner<Item>()
        val random = Random(42)
        val recorded = IdentityHashMap<StrokeChunk<Item>, List<Item>>()
        val everDropped = IdentityHashMap<StrokeChunk<Item>, Boolean>()
        var current: List<Item> = emptyList()
        var nextId = 0
        for (step in 0 until 2000) {
            val next = current.toMutableList()
            var op = random.nextInt(100)
            if (op < 25 && next.size > 1200) op = 30
            val dropped: List<StrokeChunk<Item>>
            if (op < 2) {
                dropped = planner.clear()
                next.clear()
            } else {
                when {
                    op < 25 -> {
                        val at = random.nextInt(next.size + 1)
                        val count = if (random.nextInt(10) == 0) 60 + random.nextInt(150) else 1 + random.nextInt(5)
                        next.addAll(at, List(count) { Item(nextId++) })
                    }
                    op < 45 -> if (next.isNotEmpty()) {
                        val from = random.nextInt(next.size)
                        val count = minOf(next.size - from, 1 + random.nextInt(if (random.nextInt(10) == 0) 150 else 4))
                        repeat(count) { next.removeAt(from) }
                    }
                    op < 75 -> if (next.isNotEmpty()) {
                        val from = random.nextInt(next.size)
                        val count = minOf(next.size - from, 1 + random.nextInt(if (random.nextInt(10) == 0) 150 else 2))
                        for (i in from until from + count) next[i] = Item(nextId++)
                    }
                    op < 95 -> repeat(1 + random.nextInt(8)) { next.add(Item(nextId++)) }
                }
                val unchanged = sameIdentity(current, next)
                dropped = planner.reconcile(next)
                if (unchanged) {
                    assertTrue(dropped.isEmpty())
                    assertTrue(planner.chunks.none { it.changed })
                }
            }
            assertFlat(planner, next)
            assertTrue(planner.chunks.all { it.items.size in 1..96 })
            assertFalse(planner.chunks.any { everDropped.containsKey(it) })
            val seen = IdentityHashMap<StrokeChunk<Item>, Boolean>()
            for (chunk in planner.chunks) assertTrue(seen.put(chunk, true) == null)
            for (chunk in planner.chunks) {
                if (!chunk.changed) {
                    val rec = recorded[chunk]
                    assertTrue(rec != null && sameIdentity(rec, chunk.items))
                }
            }
            for (chunk in dropped) {
                assertFalse(planner.chunks.any { it === chunk })
                recorded.remove(chunk)
                everDropped[chunk] = true
            }
            for (chunk in planner.chunks) {
                if (chunk.changed) {
                    recorded[chunk] = chunk.items.toList()
                    chunk.changed = false
                }
            }
            current = next.toList()
        }
    }
}
