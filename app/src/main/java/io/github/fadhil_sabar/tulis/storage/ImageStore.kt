package io.github.fadhil_sabar.tulis.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import io.github.fadhil_sabar.tulis.model.ImageProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max

object ImageStore {
    private const val MAX_PIXELS = 100_000_000L
    private const val MAX_SIDE_PX = 2048

    class Imported(val name: String, val width: Int, val height: Int)

    fun importFromUri(ctx: Context, uri: Uri, dir: File): Imported {
        val staged = File(ctx.cacheDir, "img_import_${System.nanoTime()}.tmp")
        try {
            copyUriOnce(ctx, uri, staged)
            return importFromFile(staged, uriMime(ctx, uri), dir)
        } finally {
            staged.delete()
        }
    }

    private fun copyUriOnce(ctx: Context, uri: Uri, target: File) {
        val opened = try {
            ctx.contentResolver.openInputStream(uri)
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            throw IOException("Gambar tidak bisa dibaca", e)
        } ?: throw IOException("Gambar tidak bisa dibaca")
        try {
            opened.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, 64 * 1024)
                    output.flush()
                }
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            throw IOException("Gambar tidak bisa dibaca", e)
        }
        if (target.length() <= 0L) throw IOException("Gambar tidak bisa dibaca")
    }

    private fun uriMime(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.getType(uri)
    } catch (e: Exception) {
        null
    }

    private fun importFromFile(work: File, mime: String?, dir: File): Imported {
        var origW = 0
        var origH = 0
        var boundsMime: String? = null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(work.absolutePath, boundsOpts)
            origW = boundsOpts.outWidth
            origH = boundsOpts.outHeight
            boundsMime = boundsOpts.outMimeType
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            origW = 0
            origH = 0
        }

        var current: Bitmap? = null
        if (origW > 0 && origH > 0) {
            val sample = maxOf(
                ImageSizing.sampleSizeFor(origW, origH, MAX_SIDE_PX),
                ImageSizing.sampleSizeForPixels(origW, origH, MAX_PIXELS)
            )
            current = decodeWithBitmapFactory(work, sample)
        }
        if (current == null) {
            current = decodeWithImageDecoder(work)
        }
        if (current == null) {
            throw IOException("Gambar tidak bisa dibaca")
        }

        val orientation = try {
            ExifInterface(work.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = exifMatrix(orientation)

        val outW: Int
        val outH: Int
        var bestBytes: ByteArray? = null
        var bestExt: String? = null

        try {
            val fit = ImageSizing.fitWithin(current.width, current.height, MAX_SIDE_PX)
            if (fit[0] != current.width || fit[1] != current.height) {
                val scaled = Bitmap.createScaledBitmap(current, fit[0], fit[1], true)
                if (scaled !== current) {
                    current.recycle()
                    current = scaled
                }
            }

            if (matrix != null) {
                val transformed = Bitmap.createBitmap(
                    current,
                    0,
                    0,
                    current.width,
                    current.height,
                    matrix,
                    true
                )
                if (transformed !== current) {
                    current.recycle()
                    current = transformed
                }
            }

            outW = current.width
            outH = current.height

            fun consider(bytes: ByteArray?, ext: String, preferEqual: Boolean = false) {
                if (bytes == null || bytes.isEmpty()) return
                val cur = bestBytes
                if (cur == null || bytes.size < cur.size || (preferEqual && bytes.size == cur.size)) {
                    bestBytes = bytes
                    bestExt = ext
                }
            }

            if (current.hasAlpha()) {
                consider(encodeBitmap(current, Bitmap.CompressFormat.PNG, 100), ".png")
                if (Build.VERSION.SDK_INT >= 30) {
                    consider(encodeBitmap(current, Bitmap.CompressFormat.WEBP_LOSSLESS, 100), ".webp")
                }
            } else {
                consider(encodeBitmap(current, Bitmap.CompressFormat.JPEG, 88), ".jpg")
                val webpFormat = if (Build.VERSION.SDK_INT >= 30) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                consider(encodeBitmap(current, webpFormat, 85), ".webp")
            }

            val needsScale = origW <= 0 || origH <= 0 || max(origW, origH) > MAX_SIDE_PX
            val rawExt = rawExtForMime(boundsMime ?: mime)
            if (!needsScale && matrix == null && rawExt != null) {
                val rawBytes = try {
                    work.readBytes()
                } catch (e: Exception) {
                    null
                }
                consider(rawBytes, rawExt, preferEqual = true)
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } finally {
            if (!current.isRecycled) {
                current.recycle()
            }
        }

        val finalBytes = bestBytes ?: throw IOException("Gambar tidak bisa dibaca")
        val finalExt = bestExt ?: throw IOException("Gambar tidak bisa dibaca")
        val name = "img_" + ImageRefs.sha1Hex(finalBytes) + finalExt

        if (!dir.exists()) {
            dir.mkdirs()
        }
        val target = File(dir, name)
        if (!target.exists()) {
            val tmp = File(dir, "$name.tmp")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(finalBytes)
                    fos.flush()
                    fos.fd.sync()
                }
                if (!tmp.renameTo(target)) {
                    if (target.exists()) {
                        tmp.delete()
                    } else {
                        throw IOException("Gagal menyimpan gambar")
                    }
                }
            } catch (e: IOException) {
                tmp.delete()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                throw IOException("Gagal menyimpan gambar", e)
            }
        }

        return Imported(name, outW, outH)
    }

    private fun decodeWithBitmapFactory(file: File, sample: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeWithImageDecoder(file: File): Bitmap? {
        if (Build.VERSION.SDK_INT < 28) return null
        return try {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val sample = ImageSizing.sampleSizeFor(
                    info.size.width,
                    info.size.height,
                    MAX_SIDE_PX
                )
                if (sample > 1) {
                    decoder.setTargetSampleSize(sample)
                }
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            null
        }
    }

    fun decode(file: File, maxSidePx: Int): Bitmap? {
        if (!file.exists() || !file.isFile) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        } catch (e: Throwable) {
            return null
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) {
            return decodeWithImageDecoder(file)
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageSizing.sampleSizeFor(origW, origH, maxSidePx)
        }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (e: Throwable) {
            null
        }
    }

    fun provider(dir: File): ImageProvider {
        val cache = HashMap<String, Bitmap>()
        val requestedMax = HashMap<String, Int>()
        val failed = HashSet<String>()
        val lock = Any()
        return ImageProvider { name, maxSidePx ->
            if (!ImageRefs.isValidName(name)) return@ImageProvider null
            val target = maxSidePx.coerceIn(1, MAX_SIDE_PX)
            synchronized(lock) {
                if (failed.contains(name)) return@ImageProvider null
                val existing = cache[name]
                val prevTarget = requestedMax[name] ?: 0
                if (existing != null && !existing.isRecycled) {
                    val existingMax = max(existing.width, existing.height)
                    val atFullRes = existingMax < prevTarget
                    if (prevTarget >= target || existingMax >= target || atFullRes) {
                        return@ImageProvider existing
                    }
                }
                val decoded = decode(File(dir, name), target)
                if (decoded == null) {
                    if (existing != null && !existing.isRecycled) {
                        return@ImageProvider existing
                    }
                    failed.add(name)
                    return@ImageProvider null
                }
                cache[name] = decoded
                requestedMax[name] = max(prevTarget, target)
                decoded
            }
        }
    }

    private fun encodeBitmap(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        return try {
            if (bitmap.compress(format, quality, out)) out.toByteArray() else null
        } catch (e: OutOfMemoryError) {
            throw IOException("Gambar terlalu besar", e)
        } catch (e: Exception) {
            null
        }
    }

    private fun rawExtForMime(mime: String?): String? = when (mime?.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        else -> null
    }

    private fun exifMatrix(orientation: Int): Matrix? {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.setRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.setRotate(270f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(270f)
            else -> return null
        }
        return m
    }
}
