package io.github.fadhil_sabar.tulis

import io.github.fadhil_sabar.tulis.model.PageContent
import io.github.fadhil_sabar.tulis.model.PageStack
import io.github.fadhil_sabar.tulis.model.TextItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageStackTest {
    @Test
    fun savedSnapshotRevisionDoesNotMarkLaterChangesAsSaved() {
        val stack = PageStack(1, 1000f, 1414f, 48f)
        val page = PageContent()
        stack.attach(0, page)
        page.addText(TextItem(0f, 0f, 20f, 0, 100f, "awal"))
        val savedRevision = page.snapshot().revision
        page.addText(TextItem(0f, 30f, 20f, 0, 100f, "baru"))

        stack.markSaved(page, savedRevision)

        assertEquals(1, stack.dirtyPages().size)
        assertTrue(stack.dirtyPages().single().second === page)
    }

    @Test
    fun savedCurrentRevisionClearsDirtyPage() {
        val stack = PageStack(1, 1000f, 1414f, 48f)
        val page = PageContent()
        stack.attach(0, page)
        page.addText(TextItem(0f, 0f, 20f, 0, 100f, "catatan"))

        stack.markSaved(page, page.revision)

        assertTrue(stack.dirtyPages().isEmpty())
    }

    @Test
    fun recentUndoHistorySurvivesPageEvictionAndRestore() {
        val stack = PageStack(1, 1000f, 1414f, 48f)
        val page = PageContent()
        stack.attach(0, page)
        page.addText(TextItem(0f, 0f, 20f, 0, 100f, "catatan"))
        stack.evict(0)

        val restored = stack.attach(0, PageContent())

        assertTrue(restored === page)
        assertTrue(stack.canUndo())
        assertTrue(stack.undo() === page)
        assertTrue(page.texts.isEmpty())
    }

    @Test
    fun undoRestoresEvictedPageInGlobalActionOrder() {
        val stack = PageStack(2, 1000f, 1414f, 48f)
        val firstPage = PageContent()
        val secondPage = PageContent()
        stack.attach(0, firstPage)
        stack.attach(1, secondPage)
        firstPage.addText(TextItem(0f, 0f, 20f, 0, 100f, "awal"))
        stack.evict(0)
        secondPage.addText(TextItem(0f, 0f, 20f, 0, 100f, "kedua"))

        assertTrue(stack.undo() === secondPage)
        assertTrue(stack.undo() === firstPage)
        assertTrue(firstPage.texts.isEmpty())
    }

    @Test
    fun residentVersionChangesOnlyWhenResidentPagesChange() {
        val stack = PageStack(1, 1000f, 1414f, 48f)
        val page = PageContent()
        val initialVersion = stack.residentVersion

        stack.attach(0, page)
        val attachedVersion = stack.residentVersion
        stack.attach(0, page)

        assertTrue(attachedVersion > initialVersion)
        assertEquals(attachedVersion, stack.residentVersion)
        stack.evict(0)
        assertTrue(stack.residentVersion > attachedVersion)
    }

    @Test
    fun memoryTrimDropsRetainedEvictedHistory() {
        val stack = PageStack(1, 1000f, 1414f, 48f)
        val page = PageContent()
        stack.attach(0, page)
        page.addText(TextItem(0f, 0f, 20f, 0, 100f, "catatan"))
        stack.evict(0)

        stack.trimEvictedHistory()

        assertTrue(!stack.canUndo())
    }
}
