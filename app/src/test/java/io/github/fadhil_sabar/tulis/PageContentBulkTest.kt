package io.github.fadhil_sabar.tulis

import io.github.fadhil_sabar.tulis.model.ImageItem
import io.github.fadhil_sabar.tulis.model.PageContent
import io.github.fadhil_sabar.tulis.model.TextItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.random.Random

class PageContentBulkTest {
    private fun text(i: Int) = TextItem(i.toFloat(), 0f, 20f, 0, 100f, "t$i")

    private fun image(i: Int) = ImageItem("img$i", i.toFloat(), 0f, 10f, 10f, 0f)

    private fun <T> without(items: List<T>, removed: Collection<T>): List<T> {
        val set = Collections.newSetFromMap(IdentityHashMap<T, Boolean>())
        set.addAll(removed)
        return items.filterNot { it in set }
    }

    @Test
    fun removingScatteredTextsRestoresOriginalOrderOnUndo() {
        val page = PageContent()
        val texts = (0 until 3000).map { text(it) }
        page.addItems(emptyList(), texts, emptyList())
        val removed = texts.filterIndexed { i, _ -> i % 7 == 3 || i % 11 == 0 }
        val expectedAfter = without(texts, removed)

        page.removeItems(emptyList(), removed)
        assertEquals(expectedAfter, page.texts)

        assertTrue(page.undo())
        assertEquals(texts, page.texts)

        assertTrue(page.redo())
        assertEquals(expectedAfter, page.texts)
    }

    @Test
    fun undoAndRedoOfAddItemsKeepOrder() {
        val page = PageContent()
        val texts = (0 until 50).map { text(it) }
        val images = (0 until 6).map { image(it) }
        page.addItems(emptyList(), texts, images)
        assertEquals(texts, page.texts)
        assertEquals(images, page.images)

        assertTrue(page.undo())
        assertTrue(page.texts.isEmpty())
        assertTrue(page.images.isEmpty())

        assertTrue(page.redo())
        assertEquals(texts, page.texts)
        assertEquals(images, page.images)
    }

    @Test
    fun removeItemsSkipsForeignAndDuplicateEntries() {
        val page = PageContent()
        val texts = (0 until 20).map { text(it) }
        page.addItems(emptyList(), texts, emptyList())
        val foreign = text(999)
        val request = listOf(texts[5], foreign, texts[5], texts[2], texts[19], foreign)

        page.removeItems(emptyList(), request)
        assertEquals(without(texts, listOf(texts[2], texts[5], texts[19])), page.texts)

        assertTrue(page.undo())
        assertEquals(texts, page.texts)
    }

    @Test
    fun recolorTextsSkipsItemsNotOnPage() {
        val page = PageContent()
        val texts = (0 until 200).map { text(it) }
        page.addItems(emptyList(), texts, emptyList())
        val foreign = text(999)
        val selected = texts.filterIndexed { i, _ -> i % 3 == 0 } + foreign
        val colors = IntArray(selected.size) { 0xff0000 + it }

        page.recolorItems(emptyList(), emptyList(), selected, colors)

        for (i in texts.indices) {
            assertEquals(if (i % 3 == 0) 0xff0000 + i / 3 else 0, texts[i].colorArgb)
        }
        assertEquals(0, foreign.colorArgb)

        assertTrue(page.undo())
        assertTrue(texts.all { it.colorArgb == 0 })
    }

    @Test
    fun undoHistoryKeepsOnlyLatestHundredActions() {
        val page = PageContent()
        val texts = (0 until 120).map { text(it) }
        for (t in texts) {
            page.addItems(emptyList(), listOf(t), emptyList())
        }
        var undone = 0
        while (page.undo()) {
            undone++
        }

        assertEquals(100, undone)
        assertEquals(texts.take(20), page.texts)
    }

    @Test
    fun randomBulkOperationsMatchNaiveModel() {
        val random = Random(42)
        val page = PageContent()
        var texts: List<TextItem> = emptyList()
        var images: List<ImageItem> = emptyList()
        val undoStates = ArrayList<Pair<List<TextItem>, List<ImageItem>>>()
        val redoStates = ArrayList<Pair<List<TextItem>, List<ImageItem>>>()
        var serial = 0

        fun remember(state: Pair<List<TextItem>, List<ImageItem>>) {
            if (undoStates.size >= 100) undoStates.removeAt(0)
            undoStates.add(state)
        }

        repeat(600) {
            when (random.nextInt(10)) {
                0, 1, 2 -> {
                    val newTexts = List(1 + random.nextInt(5)) { text(serial++) }
                    val newImages = List(random.nextInt(4)) { image(serial++) }
                    page.addItems(emptyList(), newTexts, newImages)
                    remember(texts to images)
                    texts = texts + newTexts
                    images = images + newImages
                    redoStates.clear()
                }
                3, 4, 5 -> {
                    val chosenTexts = texts.filter { random.nextInt(5) == 0 } +
                        texts.filter { random.nextInt(40) == 0 } +
                        text(serial++)
                    val chosenImages = images.filter { random.nextInt(3) == 0 } + image(serial++)
                    val nextTexts = without(texts, chosenTexts)
                    val nextImages = without(images, chosenImages)
                    val changed = nextTexts.size != texts.size || nextImages.size != images.size
                    page.removeItems(emptyList(), chosenTexts, chosenImages)
                    if (changed) {
                        remember(texts to images)
                        texts = nextTexts
                        images = nextImages
                        redoStates.clear()
                    }
                }
                6, 7 -> {
                    val expected = undoStates.isNotEmpty()
                    assertEquals(expected, page.undo())
                    if (expected) {
                        redoStates.add(texts to images)
                        val prev = undoStates.removeAt(undoStates.size - 1)
                        texts = prev.first
                        images = prev.second
                    }
                }
                else -> {
                    val expected = redoStates.isNotEmpty()
                    assertEquals(expected, page.redo())
                    if (expected) {
                        undoStates.add(texts to images)
                        val next = redoStates.removeAt(redoStates.size - 1)
                        texts = next.first
                        images = next.second
                    }
                }
            }
            assertEquals(texts, page.texts)
            assertEquals(images, page.images)
        }
        assertFalse(texts.isEmpty())
    }
}
