package io.github.fadhil_sabar.tulis.model

import android.graphics.RectF
import io.github.fadhil_sabar.tulis.ink.StrokeItem
import java.util.Collections
import java.util.IdentityHashMap

enum class NoteMode { INFINITE, PAGED }
enum class PaperStyle { PLAIN, DOTS, GRID, LINES }
enum class Tool { PEN, MARKER, HIGHLIGHTER, ERASER, TEXT, PAN, SHAPE, SELECT }
enum class BrushKind { PEN, MARKER, HIGHLIGHTER }

enum class PageOrientation { PORTRAIT, LANDSCAPE }
val PageOrientation.pageW: Float
    get() = if (this == PageOrientation.LANDSCAPE) 1414f else 1000f
val PageOrientation.pageH: Float
    get() = if (this == PageOrientation.LANDSCAPE) 1000f else 1414f

data class NotebookMeta(
    val id: String, var title: String, val mode: NoteMode,
    var pageCount: Int, var updatedAt: Long,
    var vpScale: Float = 1f, var vpTx: Float = 0f, var vpTy: Float = 0f,
    var lastPage: Int = 0,
    var paperStyle: PaperStyle = PaperStyle.DOTS,
    var paperSpacing: Float = 28f,
    var orientation: PageOrientation = PageOrientation.PORTRAIT,
    var folderId: String? = null
)

data class Folder(val id: String, var name: String, var parentId: String?, val createdAt: Long)

private const val SMALL_INPUT = 4

private fun <T : Any> identitySet(items: Collection<T>): MutableSet<T> {
    val set = Collections.newSetFromMap(IdentityHashMap<T, Boolean>(items.size * 2))
    set.addAll(items)
    return set
}

private fun <T : Any> List<T>.indexLookup(queries: Int): (T) -> Int {
    if (size <= SMALL_INPUT || queries <= SMALL_INPUT) return { indexOf(it) }
    val positions = IdentityHashMap<T, Int>(size * 2)
    for (i in indices) positions.putIfAbsent(this[i], i)
    return { positions[it] ?: -1 }
}

private fun <T : Any> MutableList<T>.removeIdentity(items: List<T>) {
    if (size <= SMALL_INPUT || items.size <= SMALL_INPUT) {
        removeAll(items)
        return
    }
    val set = identitySet(items)
    removeAll { it in set }
}

private fun <T : Any> MutableList<T>.insertAscending(entries: List<Pair<Int, T>>) {
    if (entries.size <= SMALL_INPUT) {
        for (i in entries.indices) {
            val entry = entries[i]
            add(entry.first.coerceIn(0, size), entry.second)
        }
        return
    }
    val original = ArrayList(this)
    val result = ArrayList<T>(original.size + entries.size)
    val pending = ArrayList<T>()
    var next = 0
    for (i in entries.indices) {
        val entry = entries[i]
        val target = entry.first.coerceIn(0, original.size + i)
        while (result.size < target) {
            result.add(if (pending.isEmpty()) original[next++] else pending.removeAt(pending.size - 1))
        }
        pending.add(entry.second)
    }
    for (i in pending.indices.reversed()) {
        result.add(pending[i])
    }
    while (next < original.size) {
        result.add(original[next++])
    }
    clear()
    addAll(result)
}

private fun <T : Any> MutableList<T>.removeAtIndices(entries: List<Pair<Int, T>>) {
    if (entries.size <= SMALL_INPUT) {
        for (i in entries.indices.reversed()) {
            val idx = entries[i].first
            if (idx in 0 until size) removeAt(idx)
        }
        return
    }
    val drop = BooleanArray(size)
    for (entry in entries) {
        if (entry.first in 0 until size) drop[entry.first] = true
    }
    val kept = ArrayList<T>(size)
    for (i in indices) {
        if (!drop[i]) kept.add(this[i])
    }
    clear()
    addAll(kept)
}

private fun <T : Any> MutableList<T>.replaceIdentity(pairs: List<Pair<T, T>>, reverse: Boolean) {
    val sources = pairs.map { if (reverse) it.second else it.first }
    val targets = pairs.map { if (reverse) it.first else it.second }
    val canUseIndex = size > SMALL_INPUT && sources.size > SMALL_INPUT && run {
        val sourceSet = identitySet(sources)
        sourceSet.size == sources.size && targets.none { it in sourceSet }
    }
    if (!canUseIndex) {
        for (i in sources.indices) {
            val idx = indexOf(sources[i])
            if (idx >= 0) this[idx] = targets[i]
        }
        return
    }
    val positions = IdentityHashMap<T, Int>(size * 2)
    for (i in indices) positions.putIfAbsent(this[i], i)
    for (i in sources.indices) {
        val idx = positions[sources[i]] ?: continue
        this[idx] = targets[i]
    }
}

class TextItem(
    var x: Float,
    var y: Float,
    var sizeWorld: Float,
    var colorArgb: Int,
    var widthWorld: Float,
    var text: String
) {
    fun worldBounds(out: RectF) {
        var lines = 1
        var i = 0
        val len = text.length
        while (i < len) {
            if (text[i] == '\n') {
                lines++
            }
            i++
        }
        val lineHeight = sizeWorld * 1.3f
        val heightWorld = lines * lineHeight
        out.set(x, y, x + widthWorld, y + heightWorld)
    }
}

class PageContent {
    val strokes: MutableList<StrokeItem> = ArrayList()
    val texts: MutableList<TextItem> = ArrayList()
    val images: MutableList<ImageItem> = ArrayList()
    var revision: Int = 0
    var onActionPushed: ((PageContent) -> Unit)? = null

    private val undoStack: MutableList<Action> = ArrayList()
    private val redoStack: MutableList<Action> = ArrayList()
    private var activeEraseGroup: EraseGroupAction? = null
    private var strokeIndexRevision = -1
    private var strokeIndexSize = -1
    private var strokeIndex: StrokeSpatialIndex? = null
    private var strokeIndexPositionsStale = false

    fun strokeCandidates(left: Float, top: Float, right: Float, bottom: Float): List<StrokeItem> {
        ensureStrokeIndex()
        return strokeIndex?.query(left, top, right, bottom) ?: emptyList()
    }

    fun strokeCandidateIndices(left: Float, top: Float, right: Float, bottom: Float): List<Int> {
        ensureStrokeIndex()
        if (strokeIndexPositionsStale) {
            strokeIndex?.reindex(strokes)
            strokeIndexPositionsStale = false
        }
        return strokeIndex?.queryIndices(left, top, right, bottom) ?: emptyList()
    }

    private fun ensureStrokeIndex() {
        if (strokeIndex == null || strokeIndexRevision != revision || strokeIndexSize != strokes.size) {
            strokeIndex = StrokeSpatialIndex(strokes)
            strokeIndexRevision = revision
            strokeIndexSize = strokes.size
            strokeIndexPositionsStale = false
        }
    }

    private interface Action {
        fun undo()
        fun redo()
    }

    private inner class AddStrokeAction(val stroke: StrokeItem) : Action {
        override fun undo() {
            strokes.remove(stroke)
        }
        override fun redo() {
            strokes.add(stroke)
        }
    }

    private inner class RemoveStrokesAction(val removed: List<StrokeItem>) : Action {
        override fun undo() {
            strokes.addAll(removed)
        }
        override fun redo() {
            strokes.removeIdentity(removed)
        }
    }

    private inner class EraseGroupAction : Action {
        val allRemoved: MutableList<StrokeItem> = ArrayList()

        fun addAll(items: List<StrokeItem>) {
            allRemoved.addAll(items)
        }

        override fun undo() {
            strokes.addAll(allRemoved)
        }
        override fun redo() {
            strokes.removeIdentity(allRemoved)
        }
    }

    private inner class AddTextAction(val text: TextItem) : Action {
        override fun undo() {
            texts.remove(text)
        }
        override fun redo() {
            texts.add(text)
        }
    }

    private inner class RemoveTextAction(val text: TextItem) : Action {
        override fun undo() {
            texts.add(text)
        }
        override fun redo() {
            texts.remove(text)
        }
    }

    private inner class EditTextAction(val text: TextItem, val oldVal: String, val newVal: String) : Action {
        override fun undo() {
            text.text = oldVal
        }
        override fun redo() {
            text.text = newVal
        }
    }

    private inner class AddImageAction(val image: ImageItem) : Action {
        override fun undo() {
            images.remove(image)
        }
        override fun redo() {
            images.add(image)
        }
    }

    private inner class AddItemsAction(
        val addedStrokes: List<StrokeItem>,
        val addedTexts: List<TextItem>,
        val addedImages: List<ImageItem>
    ) : Action {
        override fun undo() {
            strokes.removeIdentity(addedStrokes)
            texts.removeIdentity(addedTexts)
            images.removeIdentity(addedImages)
        }

        override fun redo() {
            strokes.addAll(addedStrokes)
            texts.addAll(addedTexts)
            images.addAll(addedImages)
        }
    }

    private class ImageStateEntry(
        val item: ImageItem,
        val oldState: FloatArray,
        val newState: FloatArray
    )

    private class TextMoveEntry(
        val item: TextItem,
        val oldX: Float,
        val oldY: Float,
        val newX: Float,
        val newY: Float,
        val hasSize: Boolean = false,
        val oldSize: Float = 0f,
        val oldWidth: Float = 0f,
        val newSize: Float = 0f,
        val newWidth: Float = 0f
    )

    private inner class RemoveItemsAction(
        val strokeEntries: List<Pair<Int, StrokeItem>>,
        val textEntries: List<Pair<Int, TextItem>>,
        val imageEntries: List<Pair<Int, ImageItem>>
    ) : Action {
        override fun undo() {
            strokes.insertAscending(strokeEntries)
            texts.insertAscending(textEntries)
            images.insertAscending(imageEntries)
        }

        override fun redo() {
            strokes.removeAtIndices(strokeEntries)
            texts.removeAtIndices(textEntries)
            images.removeAtIndices(imageEntries)
        }
    }

    private inner class ReplaceItemsAction(
        val strokePairs: List<Pair<StrokeItem, StrokeItem>>,
        val textEntries: List<TextMoveEntry>,
        val imageEntries: List<ImageStateEntry>
    ) : Action {
        override fun undo() {
            strokes.replaceIdentity(strokePairs, reverse = true)
            for (i in 0 until textEntries.size) {
                val e = textEntries[i]
                e.item.x = e.oldX
                e.item.y = e.oldY
                if (e.hasSize) {
                    e.item.sizeWorld = e.oldSize
                    e.item.widthWorld = e.oldWidth
                }
            }
            for (i in 0 until imageEntries.size) {
                val e = imageEntries[i]
                e.item.setState(e.oldState)
            }
        }

        override fun redo() {
            strokes.replaceIdentity(strokePairs, reverse = false)
            for (i in 0 until textEntries.size) {
                val e = textEntries[i]
                e.item.x = e.newX
                e.item.y = e.newY
                if (e.hasSize) {
                    e.item.sizeWorld = e.newSize
                    e.item.widthWorld = e.newWidth
                }
            }
            for (i in 0 until imageEntries.size) {
                val e = imageEntries[i]
                e.item.setState(e.newState)
            }
        }
    }

    private class TextColorEntry(
        val item: TextItem,
        val oldColor: Int,
        val newColor: Int
    )

    private inner class RecolorItemsAction(
        val strokePairs: List<Pair<StrokeItem, StrokeItem>>,
        val textEntries: List<TextColorEntry>
    ) : Action {
        override fun undo() {
            strokes.replaceIdentity(strokePairs, reverse = true)
            for (i in 0 until textEntries.size) {
                val e = textEntries[i]
                e.item.colorArgb = e.oldColor
            }
        }

        override fun redo() {
            strokes.replaceIdentity(strokePairs, reverse = false)
            for (i in 0 until textEntries.size) {
                val e = textEntries[i]
                e.item.colorArgb = e.newColor
            }
        }
    }

    private fun pushAction(action: Action) {
        if (undoStack.size >= 100) {
            undoStack.removeAt(0)
        }
        undoStack.add(action)
        redoStack.clear()
        revision++
        onActionPushed?.invoke(this)
    }

    fun addStroke(s: StrokeItem) {
        val index = strokeIndex?.takeIf {
            !strokeIndexPositionsStale && strokeIndexRevision == revision && strokeIndexSize == strokes.size
        }
        strokes.add(s)
        pushAction(AddStrokeAction(s))
        if (index != null) {
            index.add(s, strokes.size - 1)
            strokeIndexRevision = revision
            strokeIndexSize = strokes.size
        }
    }

    fun removeStrokes(list: List<StrokeItem>) {
        if (list.isEmpty()) return
        strokes.removeIdentity(list)
        strokeIndex?.remove(list)
        val group = activeEraseGroup
        if (group != null) {
            group.addAll(list)
            revision++
            strokeIndexRevision = revision
            strokeIndexSize = strokes.size
            strokeIndexPositionsStale = true
        } else {
            pushAction(RemoveStrokesAction(ArrayList(list)))
        }
    }

    fun addText(t: TextItem) {
        texts.add(t)
        pushAction(AddTextAction(t))
    }

    fun removeText(t: TextItem) {
        if (texts.remove(t)) {
            pushAction(RemoveTextAction(t))
        }
    }

    fun editText(t: TextItem, newText: String) {
        val old = t.text
        if (old == newText) return
        t.text = newText
        pushAction(EditTextAction(t, old, newText))
    }

    fun addImage(img: ImageItem) {
        images.add(img)
        pushAction(AddImageAction(img))
    }

    fun addItems(
        strokes: List<StrokeItem>,
        texts: List<TextItem>,
        images: List<ImageItem>
    ) {
        if (strokes.isEmpty() && texts.isEmpty() && images.isEmpty()) return
        val action = AddItemsAction(ArrayList(strokes), ArrayList(texts), ArrayList(images))
        action.redo()
        pushAction(action)
    }

    fun removeItems(
        strokes: List<StrokeItem>,
        texts: List<TextItem>,
        images: List<ImageItem> = emptyList()
    ) {
        val strokeIndexOf = this.strokes.indexLookup(strokes.size)
        val strokeEntries = ArrayList<Pair<Int, StrokeItem>>()
        val seenStrokeIdx = HashSet<Int>()
        for (i in 0 until strokes.size) {
            val s = strokes[i]
            val idx = strokeIndexOf(s)
            if (idx >= 0 && seenStrokeIdx.add(idx)) {
                strokeEntries.add(Pair(idx, s))
            }
        }
        strokeEntries.sortBy { it.first }

        val textIndexOf = this.texts.indexLookup(texts.size)
        val textEntries = ArrayList<Pair<Int, TextItem>>()
        val seenTextIdx = HashSet<Int>()
        for (i in 0 until texts.size) {
            val t = texts[i]
            val idx = textIndexOf(t)
            if (idx >= 0 && seenTextIdx.add(idx)) {
                textEntries.add(Pair(idx, t))
            }
        }
        textEntries.sortBy { it.first }

        val imageIndexOf = this.images.indexLookup(images.size)
        val imageEntries = ArrayList<Pair<Int, ImageItem>>()
        val seenImageIdx = HashSet<Int>()
        for (i in 0 until images.size) {
            val img = images[i]
            val idx = imageIndexOf(img)
            if (idx >= 0 && seenImageIdx.add(idx)) {
                imageEntries.add(Pair(idx, img))
            }
        }
        imageEntries.sortBy { it.first }

        if (strokeEntries.isEmpty() && textEntries.isEmpty() && imageEntries.isEmpty()) return
        val action = RemoveItemsAction(strokeEntries, textEntries, imageEntries)
        action.redo()
        pushAction(action)
    }

    fun replaceItems(
        oldStrokes: List<StrokeItem>,
        newStrokes: List<StrokeItem>,
        texts: List<TextItem>,
        oldTextXY: List<FloatArray>,
        newTextXY: List<FloatArray>,
        images: List<ImageItem> = emptyList(),
        oldImg: List<FloatArray> = emptyList(),
        newImg: List<FloatArray> = emptyList()
    ) {
        val strokePairs = ArrayList<Pair<StrokeItem, StrokeItem>>()
        val strokeCount = minOf(oldStrokes.size, newStrokes.size)
        val strokeIndexOf = this.strokes.indexLookup(strokeCount)
        for (i in 0 until strokeCount) {
            val oldS = oldStrokes[i]
            val newS = newStrokes[i]
            if (oldS !== newS && strokeIndexOf(oldS) >= 0) {
                strokePairs.add(Pair(oldS, newS))
            }
        }

        val textEntries = ArrayList<TextMoveEntry>()
        val textCount = minOf(texts.size, oldTextXY.size, newTextXY.size)
        for (i in 0 until textCount) {
            val oldXY = oldTextXY[i]
            val newXY = newTextXY[i]
            if (oldXY.size >= 2 && newXY.size >= 2) {
                val hasSize = oldXY.size >= 4 && newXY.size >= 4
                val changed = oldXY[0] != newXY[0] || oldXY[1] != newXY[1] ||
                    (hasSize && (oldXY[2] != newXY[2] || oldXY[3] != newXY[3]))
                if (changed) {
                    textEntries.add(
                        if (hasSize) {
                            TextMoveEntry(
                                texts[i],
                                oldXY[0], oldXY[1], newXY[0], newXY[1],
                                true, oldXY[2], oldXY[3], newXY[2], newXY[3]
                            )
                        } else {
                            TextMoveEntry(texts[i], oldXY[0], oldXY[1], newXY[0], newXY[1])
                        }
                    )
                }
            }
        }

        val imageEntries = ArrayList<ImageStateEntry>()
        val imageCount = minOf(images.size, oldImg.size, newImg.size)
        for (i in 0 until imageCount) {
            val oldS = oldImg[i]
            val newS = newImg[i]
            if (oldS.size >= 5 && newS.size >= 5) {
                val changed = oldS[0] != newS[0] ||
                    oldS[1] != newS[1] ||
                    oldS[2] != newS[2] ||
                    oldS[3] != newS[3] ||
                    oldS[4] != newS[4]
                if (changed) {
                    imageEntries.add(ImageStateEntry(images[i], oldS.copyOf(5), newS.copyOf(5)))
                }
            }
        }

        if (strokePairs.isEmpty() && textEntries.isEmpty() && imageEntries.isEmpty()) return
        val action = ReplaceItemsAction(strokePairs, textEntries, imageEntries)
        action.redo()
        pushAction(action)
    }

    fun recolorItems(
        oldStrokes: List<StrokeItem>,
        newStrokes: List<StrokeItem>,
        texts: List<TextItem>,
        newTextColors: IntArray
    ) {
        val strokePairs = ArrayList<Pair<StrokeItem, StrokeItem>>()
        val strokeCount = minOf(oldStrokes.size, newStrokes.size)
        val strokeIndexOf = this.strokes.indexLookup(strokeCount)
        for (i in 0 until strokeCount) {
            val oldS = oldStrokes[i]
            val newS = newStrokes[i]
            if (oldS !== newS && strokeIndexOf(oldS) >= 0) {
                strokePairs.add(Pair(oldS, newS))
            }
        }

        val textEntries = ArrayList<TextColorEntry>()
        val textCount = minOf(texts.size, newTextColors.size)
        val textIndexOf = this.texts.indexLookup(textCount)
        for (i in 0 until textCount) {
            val t = texts[i]
            val newColor = newTextColors[i]
            if (textIndexOf(t) >= 0 && t.colorArgb != newColor) {
                textEntries.add(TextColorEntry(t, t.colorArgb, newColor))
            }
        }

        if (strokePairs.isEmpty() && textEntries.isEmpty()) return
        val action = RecolorItemsAction(strokePairs, textEntries)
        action.redo()
        pushAction(action)
    }

    fun beginEraseGroup() {
        if (activeEraseGroup == null) {
            activeEraseGroup = EraseGroupAction()
        }
    }

    fun endEraseGroup() {
        val group = activeEraseGroup ?: return
        activeEraseGroup = null
        if (group.allRemoved.isNotEmpty()) {
            if (undoStack.size >= 100) {
                undoStack.removeAt(0)
            }
            undoStack.add(group)
            redoStack.clear()
            onActionPushed?.invoke(this)
        }
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val action = undoStack.removeAt(undoStack.size - 1)
        action.undo()
        redoStack.add(action)
        revision++
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val action = redoStack.removeAt(redoStack.size - 1)
        action.redo()
        undoStack.add(action)
        revision++
        return true
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun clearRedo() {
        redoStack.clear()
    }

    fun snapshot(): PageContent {
        val copy = PageContent()
        copy.strokes.addAll(strokes)
        for (i in 0 until texts.size) {
            val t = texts[i]
            copy.texts.add(TextItem(t.x, t.y, t.sizeWorld, t.colorArgb, t.widthWorld, t.text))
        }
        for (i in 0 until images.size) {
            copy.images.add(images[i].copy())
        }
        copy.revision = revision
        return copy
    }
}
