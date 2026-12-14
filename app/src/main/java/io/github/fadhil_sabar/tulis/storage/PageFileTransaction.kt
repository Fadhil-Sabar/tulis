package io.github.fadhil_sabar.tulis.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption

internal object PageFileTransaction {
    fun run(dir: File, affectedIndices: IntRange, action: () -> Unit) {
        begin(dir, affectedIndices)
        try {
            action()
            atomicWrite(File(File(dir, ".page_transaction"), "committed"), byteArrayOf(1))
            cleanupMarkedJournal(File(dir, ".page_transaction"), "committed")
        } catch (t: Throwable) {
            recover(dir)
            throw t
        }
    }

    fun begin(dir: File, affectedIndices: IntRange) {
        val journal = File(dir, ".page_transaction")
        if (journal.exists()) recover(dir)
        val backup = File(journal, "backup")
        if (!backup.mkdirs()) throw IOException("Gagal membuat jurnal halaman")
        val existingFiles = dir.listFiles() ?: throw IOException("Gagal membaca berkas notebook")
        val affectedNames = affectedIndices.flatMapTo(LinkedHashSet()) { index ->
            listOf(pageFileName(index), thumbFileName(index))
        }.apply { add("meta.json") }
        val snapshots = existingFiles.filter { it.name in affectedNames || it.name == "meta.json" }
        try {
            for (source in snapshots) {
                val destination = File(backup, source.name)
                try {
                    Files.createLink(destination.toPath(), source.toPath())
                } catch (linkError: Exception) {
                    FileInputStream(source).use { input ->
                        FileOutputStream(destination).use { output ->
                            input.copyTo(output)
                            output.flush()
                            output.fd.sync()
                        }
                    }
                }
            }
            val manifest = JSONObject()
            manifest.put("affected", JSONArray().apply { affectedNames.forEach(::put) })
            manifest.put("backups", JSONArray().apply { snapshots.forEach { put(it.name) } })
            atomicWrite(File(journal, "manifest.json"), manifest.toString().toByteArray(Charsets.UTF_8))
        } catch (t: Throwable) {
            journal.deleteRecursively()
            throw t
        }
    }

    fun recover(dir: File) {
        val journal = File(dir, ".page_transaction")
        if (!journal.exists()) return
        if (File(journal, "committed").isFile || File(journal, "recovered").isFile) {
            val markerName = if (File(journal, "committed").isFile) "committed" else "recovered"
            cleanupMarkedJournal(journal, markerName)
            return
        }
        val manifestFile = File(journal, "manifest.json")
        if (!manifestFile.isFile) {
            journal.deleteRecursively()
            return
        }
        val (affected, backups) = try {
            val manifest = JSONObject(manifestFile.readText())
            val affectedArray = manifest.getJSONArray("affected")
            val backupArray = manifest.getJSONArray("backups")
            val affectedNames = (0 until affectedArray.length()).map { affectedArray.getString(it) }
            val backupNames = (0 until backupArray.length()).map { backupArray.getString(it) }
            affectedNames to backupNames
        } catch (t: Throwable) {
            throw IOException("Jurnal halaman rusak", t)
        }
        val backup = File(journal, "backup")
        if (affected.any { !isValidTransactionName(it) } || backups.any { it !in affected || !isValidTransactionName(it) }) {
            throw IOException("Nama file jurnal tidak valid")
        }
        for (name in backups) {
            val source = File(backup, name)
            if (!source.isFile) throw IOException("Cadangan ${source.name} hilang")
            FileInputStream(source).use { it.read() }
        }
        for (name in backups) {
            val source = File(backup, name)
            val target = File(dir, name)
            if (target.exists() && Files.isSameFile(source.toPath(), target.toPath())) continue
            val tmp = File(dir, "$name.restore.tmp")
            try {
                if (tmp.exists()) {
                    if (Files.isSameFile(source.toPath(), tmp.toPath())) {
                        moveIntoPlace(tmp, target)
                        continue
                    }
                    if (!tmp.delete()) throw IOException("Gagal membersihkan ${tmp.name}")
                }
                try {
                    Files.createLink(tmp.toPath(), source.toPath())
                } catch (linkError: Exception) {
                    FileInputStream(source).use { input ->
                        FileOutputStream(tmp).use { output ->
                            input.copyTo(output)
                            output.flush()
                            output.fd.sync()
                        }
                    }
                }
                moveIntoPlace(tmp, target)
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
        val currentFiles = dir.listFiles() ?: throw IOException("Gagal membaca berkas notebook saat pemulihan")
        currentFiles.filter { it.name in affected && it.name !in backups }.forEach {
            if (!it.delete()) throw IOException("Gagal memulihkan ${it.name}")
        }
        atomicWrite(File(journal, "recovered"), byteArrayOf(1))
        cleanupMarkedJournal(journal, "recovered")
    }

    private fun cleanupMarkedJournal(journal: File, markerName: String) {
        val children = journal.listFiles() ?: throw IOException("Gagal membaca jurnal halaman")
        for (child in children) {
            if (child.name == markerName) continue
            if (child.isDirectory) {
                if (!child.deleteRecursively()) throw IOException("Gagal membersihkan ${child.name}")
            } else if (!child.delete()) {
                throw IOException("Gagal membersihkan ${child.name}")
            }
        }
        val marker = File(journal, markerName)
        if (marker.exists() && !marker.delete()) throw IOException("Gagal membersihkan $markerName")
        if (journal.exists() && !journal.delete()) throw IOException("Gagal membersihkan jurnal halaman")
    }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            FileOutputStream(tmp).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            moveIntoPlace(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun moveIntoPlace(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun pageFileName(index: Int): String = "page_$index.bin"

    private fun thumbFileName(index: Int): String = if (index == 0) "thumb.webp" else "thumb_$index.webp"

    private fun isValidTransactionName(name: String): Boolean =
        name == "meta.json" || name.matches(Regex("page_\\d+\\.bin")) || name.matches(Regex("thumb(?:_\\d+)?\\.webp"))
}
