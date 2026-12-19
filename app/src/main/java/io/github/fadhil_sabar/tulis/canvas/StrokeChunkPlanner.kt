package io.github.fadhil_sabar.tulis.canvas

import java.util.Collections
import java.util.IdentityHashMap

internal class StrokeChunk<T : Any> {
    val items = ArrayList<T>()
    var changed = true
    var payload: Any? = null
}

internal class StrokeChunkPlanner<T : Any>(private val target: Int = 48, private val max: Int = 96) {
    private val list = ArrayList<StrokeChunk<T>>()
    val chunks: List<StrokeChunk<T>> = Collections.unmodifiableList(list)

    fun reconcile(next: List<T>): List<StrokeChunk<T>> {
        if (isCurrent(next)) return emptyList()
        if (next.isEmpty()) return clear()
        val owner = IdentityHashMap<T, StrokeChunk<T>>()
        for (chunk in list) for (item in chunk.items) owner[item] = chunk
        val used = identitySet<StrokeChunk<T>>()
        val result = ArrayList<StrokeChunk<T>>()
        var runItems: ArrayList<T>? = null
        var runOwner: StrokeChunk<T>? = null
        var runLimit = target
        for (item in next) {
            val o = owner[item]
            val items = runItems
            if (items != null && o != null && o === runOwner && items.size < max) {
                items.add(item)
            } else if (o != null && used.add(o)) {
                if (items != null) result.add(closeRun(items, runOwner))
                runItems = arrayListOf(item)
                runOwner = o
                runLimit = max
            } else if (items != null && items.size < runLimit) {
                items.add(item)
            } else {
                if (items != null) result.add(closeRun(items, runOwner))
                runItems = arrayListOf(item)
                runOwner = null
                runLimit = target
            }
        }
        val last = runItems
        if (last != null) result.add(closeRun(last, runOwner))
        var i = 0
        while (i + 1 < result.size) {
            val a = result[i]
            val b = result[i + 1]
            if (a.items.size + b.items.size <= target / 2) {
                a.items.addAll(b.items)
                a.changed = true
                result.removeAt(i + 1)
            } else {
                i++
            }
        }
        val kept = identitySet<StrokeChunk<T>>()
        kept.addAll(result)
        val dropped = list.filter { !kept.contains(it) }
        list.clear()
        list.addAll(result)
        return dropped
    }

    fun clear(): List<StrokeChunk<T>> {
        val dropped = list.toList()
        list.clear()
        return dropped
    }

    private fun isCurrent(next: List<T>): Boolean {
        var n = 0
        for (chunk in list) for (item in chunk.items) {
            if (n == next.size || next[n] !== item) return false
            n++
        }
        return n == next.size
    }

    private fun closeRun(items: ArrayList<T>, owner: StrokeChunk<T>?): StrokeChunk<T> {
        if (owner == null) {
            val chunk = StrokeChunk<T>()
            chunk.items.addAll(items)
            chunk.changed = true
            return chunk
        }
        if (!sameItems(items, owner.items)) {
            owner.items.clear()
            owner.items.addAll(items)
            owner.changed = true
        }
        return owner
    }

    private fun sameItems(a: List<T>, b: List<T>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i] !== b[i]) return false
        return true
    }

    private fun <E> identitySet(): MutableSet<E> = Collections.newSetFromMap(IdentityHashMap<E, Boolean>())
}
