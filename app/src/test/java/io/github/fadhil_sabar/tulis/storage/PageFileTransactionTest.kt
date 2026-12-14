package io.github.fadhil_sabar.tulis.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

class PageFileTransactionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun recoverRestoresOnlyAffectedPagesAndMetadata() {
        val dir = tmp.newFolder("notebook")
        File(dir, "page_0.bin").writeText("page0")
        File(dir, "page_1.bin").writeText("page1")
        File(dir, "page_2.bin").writeText("page2")
        File(dir, "thumb.webp").writeText("thumb0")
        File(dir, "thumb_1.webp").writeText("thumb1")
        File(dir, "meta.json").writeText("meta")

        PageFileTransaction.begin(dir, 0..1)
        File(dir, "page_0.bin").delete()
        File(dir, "page_0.bin").writeText("changed")
        File(dir, "page_1.bin").delete()
        File(dir, "thumb.webp").delete()
        File(dir, "thumb_1.webp").delete()
        File(dir, "thumb_1.webp").writeText("changed")
        File(dir, "meta.json").delete()
        File(dir, "meta.json").writeText("changed")

        PageFileTransaction.recover(dir)

        assertEquals("page0", File(dir, "page_0.bin").readText())
        assertEquals("page1", File(dir, "page_1.bin").readText())
        assertEquals("page2", File(dir, "page_2.bin").readText())
        assertEquals("thumb0", File(dir, "thumb.webp").readText())
        assertEquals("thumb1", File(dir, "thumb_1.webp").readText())
        assertEquals("meta", File(dir, "meta.json").readText())
        assertFalse(File(dir, ".page_transaction").exists())
    }

    @Test
    fun failedBackupLeavesNotebookUntouched() {
        val dir = tmp.newFolder("notebook")
        val unreadablePage = File(dir, "page_0.bin")
        assertTrue(unreadablePage.mkdir())

        try {
            PageFileTransaction.begin(dir, 0..0)
            throw AssertionError("Expected backup to fail")
        } catch (e: IOException) {
            assertTrue(unreadablePage.isDirectory)
            assertFalse(File(dir, ".page_transaction").exists())
        }
    }

    @Test
    fun successfulCommitKeepsChangesAndRemovesJournal() {
        val dir = tmp.newFolder("notebook")
        File(dir, "page_0.bin").writeText("before")

        PageFileTransaction.run(dir, 0..0) {
            replace(File(dir, "page_0.bin"), "after")
        }

        assertEquals("after", File(dir, "page_0.bin").readText())
        assertFalse(File(dir, ".page_transaction").exists())
    }

    @Test
    fun failedActionRollsBackChanges() {
        val dir = tmp.newFolder("notebook")
        File(dir, "page_0.bin").writeText("page0")
        File(dir, "page_1.bin").writeText("page1")

        try {
            PageFileTransaction.run(dir, 0..1) {
                File(dir, "page_0.bin").delete()
                File(dir, "page_1.bin").delete()
                throw IOException("simulated failure")
            }
            throw AssertionError("Expected operation to fail")
        } catch (e: IOException) {
            assertEquals("page0", File(dir, "page_0.bin").readText())
            assertEquals("page1", File(dir, "page_1.bin").readText())
            assertFalse(File(dir, ".page_transaction").exists())
        }
    }

    @Test
    fun committedMarkerSurvivesRestartCleanup() {
        val dir = tmp.newFolder("notebook")
        File(dir, "page_0.bin").writeText("committed")
        val journal = File(dir, ".page_transaction")
        val backup = File(journal, "backup")
        assertTrue(backup.mkdirs())
        File(backup, "page_0.bin").writeText("old")
        val manifest = JSONObject()
            .put("affected", JSONArray().put("page_0.bin").put("meta.json"))
            .put("backups", JSONArray().put("page_0.bin"))
        File(journal, "manifest.json").writeText(manifest.toString())
        File(journal, "committed").writeText("1")

        PageFileTransaction.recover(dir)

        assertEquals("committed", File(dir, "page_0.bin").readText())
        assertFalse(journal.exists())
    }

    @Test
    fun invalidManifestDoesNotDeleteNotebookFiles() {
        val dir = tmp.newFolder("notebook")
        val page = File(dir, "page_0.bin")
        page.writeText("preserve")
        val journal = File(dir, ".page_transaction")
        assertTrue(journal.mkdirs())
        File(journal, "manifest.json").writeText("invalid")

        try {
            PageFileTransaction.recover(dir)
            throw AssertionError("Expected invalid manifest to fail")
        } catch (e: IOException) {
            assertEquals("preserve", page.readText())
            assertTrue(journal.exists())
        }
    }

    @Test
    fun missingBackupDoesNotDeleteAffectedFiles() {
        val dir = tmp.newFolder("notebook")
        val page = File(dir, "page_0.bin")
        page.writeText("before")
        PageFileTransaction.begin(dir, 0..0)
        File(dir, ".page_transaction/backup/page_0.bin").delete()
        replace(page, "current")

        try {
            PageFileTransaction.recover(dir)
            throw AssertionError("Expected missing backup to fail")
        } catch (e: IOException) {
            assertEquals("current", page.readText())
            assertTrue(File(dir, ".page_transaction").exists())
        }
    }

    private fun replace(file: File, value: String) {
        assertTrue(file.delete())
        file.writeText(value)
    }
}
