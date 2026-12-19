package io.github.fadhil_sabar.tulis.storage

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

sealed class RawStrokeData {
    class V1Encoded(val bytes: ByteArray) : RawStrokeData() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is V1Encoded) return false
            return bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    class Points(
        val toolType: Int,
        val strokeUnitLengthCm: Float,
        val x: FloatArray,
        val y: FloatArray,
        val elapsedTimeMillis: LongArray,
        val pressure: FloatArray,
        val tiltRadians: FloatArray,
        val orientationRadians: FloatArray
    ) : RawStrokeData() {
        val count: Int get() = x.size

        fun repeatsPrevious(i: Int): Boolean =
            i > 0 && x[i] == x[i - 1] && y[i] == y[i - 1] && elapsedTimeMillis[i] == elapsedTimeMillis[i - 1]

        init {
            val c = x.size
            require(
                y.size == c &&
                    elapsedTimeMillis.size == c &&
                    pressure.size == c &&
                    tiltRadians.size == c &&
                    orientationRadians.size == c
            ) {
                "Point arrays must have identical length"
            }
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Points) return false
            return toolType == other.toolType &&
                strokeUnitLengthCm == other.strokeUnitLengthCm &&
                x.contentEquals(other.x) &&
                y.contentEquals(other.y) &&
                elapsedTimeMillis.contentEquals(other.elapsedTimeMillis) &&
                pressure.contentEquals(other.pressure) &&
                tiltRadians.contentEquals(other.tiltRadians) &&
                orientationRadians.contentEquals(other.orientationRadians)
        }

        override fun hashCode(): Int {
            var result = toolType
            result = 31 * result + strokeUnitLengthCm.hashCode()
            result = 31 * result + x.contentHashCode()
            result = 31 * result + y.contentHashCode()
            result = 31 * result + elapsedTimeMillis.contentHashCode()
            result = 31 * result + pressure.contentHashCode()
            result = 31 * result + tiltRadians.contentHashCode()
            result = 31 * result + orientationRadians.contentHashCode()
            return result
        }
    }
}

data class RawStroke(
    val brushOrdinal: Int,
    val colorArgb: Int,
    val sizePx: Float,
    val matrix: FloatArray,
    val data: RawStrokeData
) {
    init {
        require(matrix.size == 6) { "Matrix must have 6 elements" }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawStroke) return false
        return brushOrdinal == other.brushOrdinal &&
            colorArgb == other.colorArgb &&
            sizePx == other.sizePx &&
            matrix.contentEquals(other.matrix) &&
            data == other.data
    }

    override fun hashCode(): Int {
        var result = brushOrdinal
        result = 31 * result + colorArgb
        result = 31 * result + sizePx.hashCode()
        result = 31 * result + matrix.contentHashCode()
        result = 31 * result + data.hashCode()
        return result
    }
}

data class RawText(
    val x: Float,
    val y: Float,
    val sizeWorld: Float,
    val colorArgb: Int,
    val widthWorld: Float,
    val text: String
)

data class RawImage(
    val name: String,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rotationDeg: Float
)

data class RawPage(
    val strokes: List<RawStroke> = emptyList(),
    val texts: List<RawText> = emptyList(),
    val images: List<RawImage> = emptyList()
)

object RawPageCodec {
    const val MAGIC = 0x494E4B50
    const val VERSION_1: Byte = 1
    const val VERSION_2: Byte = 2
    const val VERSION_3: Byte = 3

    const val NO_STROKE_UNIT_LENGTH = 0.0f
    const val NO_PRESSURE = -1.0f
    const val NO_TILT = -1.0f
    const val NO_ORIENTATION = -1.0f

    const val TOOL_TYPE_UNKNOWN: Byte = 0
    const val TOOL_TYPE_MOUSE: Byte = 1
    const val TOOL_TYPE_TOUCH: Byte = 2
    const val TOOL_TYPE_STYLUS: Byte = 3

    const val MAX_STROKES = 1_000_000
    const val MAX_POINTS_PER_STROKE = 1_000_000
    const val MAX_INPUT_LEN = 16 * 1024 * 1024
    const val MAX_TEXT_LEN = 10 * 1024 * 1024
    const val MAX_TEXTS = 100_000
    const val MAX_IMAGES = 10_000
    val IMAGE_NAME = Regex("^img_[0-9a-f]{40}\\.(webp|png|jpg)$")

    fun write(out: OutputStream, page: RawPage) {
        val w = BulkWriter(out)
        val images = page.images
        val version = if (images.isEmpty()) VERSION_2 else VERSION_3
        w.writeInt(MAGIC)
        w.writeByte(version.toInt())

        val strokes = page.strokes
        w.writeInt(strokes.size)
        for (stroke in strokes) {
            val points = stroke.data as? RawStrokeData.Points
                ?: throw IllegalArgumentException("Cannot write v1 stroke data in v2 format")
            w.writeByte(stroke.brushOrdinal)
            w.writeInt(stroke.colorArgb)
            w.writeFloat(stroke.sizePx)
            val matrix = stroke.matrix
            for (m in 0 until 6) {
                w.writeFloat(matrix[m])
            }
            w.writeByte(points.toolType)
            w.writeFloat(points.strokeUnitLengthCm)
            val ptCount = points.count
            if (ptCount < 0 || ptCount > MAX_POINTS_PER_STROKE) {
                throw IOException("Invalid point count: $ptCount")
            }
            w.writeInt(ptCount)
            for (p in 0 until ptCount) {
                w.writePoint(
                    points.x[p],
                    points.y[p],
                    points.elapsedTimeMillis[p],
                    points.pressure[p],
                    points.tiltRadians[p],
                    points.orientationRadians[p]
                )
            }
        }

        val texts = page.texts
        w.writeInt(texts.size)
        for (item in texts) {
            w.writeFloat(item.x)
            w.writeFloat(item.y)
            w.writeFloat(item.sizeWorld)
            w.writeInt(item.colorArgb)
            w.writeFloat(item.widthWorld)
            val utf8 = item.text.toByteArray(StandardCharsets.UTF_8)
            w.writeInt(utf8.size)
            w.writeBytes(utf8)
        }

        if (images.isNotEmpty()) {
            if (images.size > MAX_IMAGES) {
                throw IOException("Invalid image count: ${images.size}")
            }
            w.writeInt(images.size)
            for (img in images) {
                if (!img.cx.isFinite() || !img.cy.isFinite() || !img.rotationDeg.isFinite()) {
                    throw IOException("Invalid image coordinates")
                }
                if (!img.w.isFinite() || img.w <= 0f || !img.h.isFinite() || img.h <= 0f) {
                    throw IOException("Invalid image dimensions")
                }
                if (!IMAGE_NAME.matches(img.name)) {
                    throw IOException("Invalid image name: ${img.name}")
                }
                val nameBytes = img.name.toByteArray(StandardCharsets.US_ASCII)
                if (nameBytes.isEmpty() || nameBytes.size > 64) {
                    throw IOException("Invalid image name length: ${nameBytes.size}")
                }
                w.writeFloat(img.cx)
                w.writeFloat(img.cy)
                w.writeFloat(img.w)
                w.writeFloat(img.h)
                w.writeFloat(img.rotationDeg)
                w.writeInt(nameBytes.size)
                w.writeBytes(nameBytes)
            }
        }
        w.flush()
    }

    fun read(input: InputStream): RawPage {
        val r = BulkReader(input)
        val magic = r.readInt()
        if (magic != MAGIC) {
            throw IOException("Invalid magic header: $magic")
        }
        val version = r.readByte()
        if (version != VERSION_1 && version != VERSION_2 && version != VERSION_3) {
            throw IOException("Unsupported version: $version")
        }

        val strokeCount = r.readInt()
        if (strokeCount < 0 || strokeCount > MAX_STROKES) {
            throw IOException("Invalid stroke count: $strokeCount")
        }

        val strokes = ArrayList<RawStroke>(minOf(strokeCount, LIST_PREALLOC))
        if (version == VERSION_1) {
            for (i in 0 until strokeCount) {
                val kindOrdinal = r.readByte().toInt()
                val colorArgb = r.readInt()
                val sizePx = r.readFloat()
                val matrix = FloatArray(6)
                for (m in 0 until 6) {
                    matrix[m] = r.readFloat()
                }
                val inputLen = r.readInt()
                if (inputLen < 0 || inputLen > MAX_INPUT_LEN) {
                    throw IOException("Invalid inputLen: $inputLen")
                }
                strokes.add(
                    RawStroke(
                        brushOrdinal = kindOrdinal,
                        colorArgb = colorArgb,
                        sizePx = sizePx,
                        matrix = matrix,
                        data = RawStrokeData.V1Encoded(r.readBytes(inputLen))
                    )
                )
            }
        } else {
            for (i in 0 until strokeCount) {
                val kindOrdinal = r.readByte().toInt()
                val colorArgb = r.readInt()
                val sizePx = r.readFloat()
                val matrix = FloatArray(6)
                for (m in 0 until 6) {
                    matrix[m] = r.readFloat()
                }
                val toolType = r.readByte().toInt()
                val strokeUnitLengthCm = r.readFloat()
                val pointCount = r.readInt()
                if (pointCount < 0 || pointCount > MAX_POINTS_PER_STROKE) {
                    throw IOException("Invalid point count: $pointCount")
                }
                strokes.add(
                    RawStroke(
                        brushOrdinal = kindOrdinal,
                        colorArgb = colorArgb,
                        sizePx = sizePx,
                        matrix = matrix,
                        data = readPoints(r, toolType, strokeUnitLengthCm, pointCount)
                    )
                )
            }
        }

        val textCount = r.readInt()
        if (textCount < 0 || textCount > MAX_TEXTS) {
            throw IOException("Invalid text count: $textCount")
        }
        val texts = ArrayList<RawText>(minOf(textCount, LIST_PREALLOC))
        for (i in 0 until textCount) {
            val x = r.readFloat()
            val y = r.readFloat()
            val sizeWorld = r.readFloat()
            val colorArgb = r.readInt()
            val widthWorld = r.readFloat()
            val utf8Len = r.readInt()
            if (utf8Len < 0 || utf8Len > MAX_TEXT_LEN) {
                throw IOException("Invalid text length: $utf8Len")
            }
            val text = String(r.readBytes(utf8Len), StandardCharsets.UTF_8)
            texts.add(RawText(x, y, sizeWorld, colorArgb, widthWorld, text))
        }

        val images = if (version == VERSION_3) {
            val imageCount = r.readInt()
            if (imageCount < 0 || imageCount > MAX_IMAGES) {
                throw IOException("Invalid image count: $imageCount")
            }
            val list = ArrayList<RawImage>(minOf(imageCount, LIST_PREALLOC))
            for (i in 0 until imageCount) {
                val cx = r.readFloat()
                val cy = r.readFloat()
                val w = r.readFloat()
                val h = r.readFloat()
                val rotationDeg = r.readFloat()
                if (!cx.isFinite() || !cy.isFinite() || !rotationDeg.isFinite()) {
                    throw IOException("Invalid image coordinates")
                }
                if (!w.isFinite() || w <= 0f || !h.isFinite() || h <= 0f) {
                    throw IOException("Invalid image dimensions")
                }
                val nameLen = r.readInt()
                if (nameLen < 1 || nameLen > 64) {
                    throw IOException("Invalid image name length: $nameLen")
                }
                val name = String(r.readBytes(nameLen), StandardCharsets.US_ASCII)
                if (!IMAGE_NAME.matches(name)) {
                    throw IOException("Invalid image name: $name")
                }
                list.add(RawImage(name, cx, cy, w, h, rotationDeg))
            }
            list
        } else {
            emptyList()
        }

        return RawPage(strokes, texts, images)
    }

    fun readImageNames(input: InputStream): List<String> {
        val r = BulkReader(input)
        val magic = r.readInt()
        if (magic != MAGIC) {
            throw IOException("Invalid magic header: $magic")
        }
        val version = r.readByte()
        if (version != VERSION_1 && version != VERSION_2 && version != VERSION_3) {
            throw IOException("Unsupported version: $version")
        }
        if (version != VERSION_3) {
            return emptyList()
        }

        val strokeCount = r.readInt()
        if (strokeCount < 0 || strokeCount > MAX_STROKES) {
            throw IOException("Invalid stroke count: $strokeCount")
        }
        for (i in 0 until strokeCount) {
            r.readByte()
            r.readInt()
            r.readFloat()
            for (m in 0 until 6) {
                r.readFloat()
            }
            r.readByte()
            r.readFloat()
            val pointCount = r.readInt()
            if (pointCount < 0 || pointCount > MAX_POINTS_PER_STROKE) {
                throw IOException("Invalid point count: $pointCount")
            }
            r.skip(pointCount.toLong() * POINT_BYTES)
        }

        val textCount = r.readInt()
        if (textCount < 0 || textCount > MAX_TEXTS) {
            throw IOException("Invalid text count: $textCount")
        }
        for (i in 0 until textCount) {
            r.readFloat()
            r.readFloat()
            r.readFloat()
            r.readInt()
            r.readFloat()
            val utf8Len = r.readInt()
            if (utf8Len < 0 || utf8Len > MAX_TEXT_LEN) {
                throw IOException("Invalid text length: $utf8Len")
            }
            r.skip(utf8Len.toLong())
        }

        val imageCount = r.readInt()
        if (imageCount < 0 || imageCount > MAX_IMAGES) {
            throw IOException("Invalid image count: $imageCount")
        }
        val names = ArrayList<String>(minOf(imageCount, LIST_PREALLOC))
        for (i in 0 until imageCount) {
            val cx = r.readFloat()
            val cy = r.readFloat()
            val w = r.readFloat()
            val h = r.readFloat()
            val rotationDeg = r.readFloat()
            if (!cx.isFinite() || !cy.isFinite() || !rotationDeg.isFinite()) {
                throw IOException("Invalid image coordinates")
            }
            if (!w.isFinite() || w <= 0f || !h.isFinite() || h <= 0f) {
                throw IOException("Invalid image dimensions")
            }
            val nameLen = r.readInt()
            if (nameLen < 1 || nameLen > 64) {
                throw IOException("Invalid image name length: $nameLen")
            }
            val name = String(r.readBytes(nameLen), StandardCharsets.US_ASCII)
            if (!IMAGE_NAME.matches(name)) {
                throw IOException("Invalid image name: $name")
            }
            names.add(name)
        }
        return names
    }
}

private const val BUFFER_SIZE = 64 * 1024
private const val POINT_BYTES = 28
private const val POINT_PREALLOC = 65536
private const val LIST_PREALLOC = 4096

private fun putInt(b: ByteArray, i: Int, v: Int) {
    b[i] = (v ushr 24).toByte()
    b[i + 1] = (v ushr 16).toByte()
    b[i + 2] = (v ushr 8).toByte()
    b[i + 3] = v.toByte()
}

private fun putLong(b: ByteArray, i: Int, v: Long) {
    putInt(b, i, (v ushr 32).toInt())
    putInt(b, i + 4, v.toInt())
}

private fun getInt(b: ByteArray, i: Int): Int =
    ((b[i].toInt() and 0xFF) shl 24) or
        ((b[i + 1].toInt() and 0xFF) shl 16) or
        ((b[i + 2].toInt() and 0xFF) shl 8) or
        (b[i + 3].toInt() and 0xFF)

private fun getLong(b: ByteArray, i: Int): Long =
    (getInt(b, i).toLong() shl 32) or (getInt(b, i + 4).toLong() and 0xFFFFFFFFL)

private fun readPoints(r: BulkReader, toolType: Int, strokeUnitLengthCm: Float, count: Int): RawStrokeData.Points {
    var cap = minOf(count, POINT_PREALLOC)
    var xs = FloatArray(cap)
    var ys = FloatArray(cap)
    var times = LongArray(cap)
    var pressures = FloatArray(cap)
    var tilts = FloatArray(cap)
    var orientations = FloatArray(cap)
    for (p in 0 until count) {
        if (p == cap) {
            cap = minOf(count, cap * 2)
            xs = xs.copyOf(cap)
            ys = ys.copyOf(cap)
            times = times.copyOf(cap)
            pressures = pressures.copyOf(cap)
            tilts = tilts.copyOf(cap)
            orientations = orientations.copyOf(cap)
        }
        r.ensure(POINT_BYTES)
        val b = r.buf
        val i = r.pos
        xs[p] = java.lang.Float.intBitsToFloat(getInt(b, i))
        ys[p] = java.lang.Float.intBitsToFloat(getInt(b, i + 4))
        times[p] = getLong(b, i + 8)
        pressures[p] = java.lang.Float.intBitsToFloat(getInt(b, i + 16))
        tilts[p] = java.lang.Float.intBitsToFloat(getInt(b, i + 20))
        orientations[p] = java.lang.Float.intBitsToFloat(getInt(b, i + 24))
        r.pos = i + POINT_BYTES
    }
    return RawStrokeData.Points(
        toolType = toolType,
        strokeUnitLengthCm = strokeUnitLengthCm,
        x = xs,
        y = ys,
        elapsedTimeMillis = times,
        pressure = pressures,
        tiltRadians = tilts,
        orientationRadians = orientations
    )
}

private class BulkWriter(private val out: OutputStream) {
    private val buf = ByteArray(BUFFER_SIZE)
    private var pos = 0

    private fun reserve(n: Int) {
        if (buf.size - pos < n) drain()
    }

    private fun drain() {
        if (pos > 0) {
            out.write(buf, 0, pos)
            pos = 0
        }
    }

    fun writeByte(v: Int) {
        reserve(1)
        buf[pos++] = v.toByte()
    }

    fun writeInt(v: Int) {
        reserve(4)
        putInt(buf, pos, v)
        pos += 4
    }

    fun writeFloat(v: Float) {
        writeInt(java.lang.Float.floatToIntBits(v))
    }

    fun writePoint(x: Float, y: Float, t: Long, pressure: Float, tilt: Float, orientation: Float) {
        reserve(POINT_BYTES)
        val i = pos
        putInt(buf, i, java.lang.Float.floatToIntBits(x))
        putInt(buf, i + 4, java.lang.Float.floatToIntBits(y))
        putLong(buf, i + 8, t)
        putInt(buf, i + 16, java.lang.Float.floatToIntBits(pressure))
        putInt(buf, i + 20, java.lang.Float.floatToIntBits(tilt))
        putInt(buf, i + 24, java.lang.Float.floatToIntBits(orientation))
        pos = i + POINT_BYTES
    }

    fun writeBytes(b: ByteArray) {
        if (b.size > BUFFER_SIZE) {
            drain()
            out.write(b)
        } else {
            reserve(b.size)
            System.arraycopy(b, 0, buf, pos, b.size)
            pos += b.size
        }
    }

    fun flush() {
        drain()
        out.flush()
    }
}

private class BulkReader(private val input: InputStream) {
    val buf = ByteArray(BUFFER_SIZE)
    var pos = 0
    private var limit = 0

    fun ensure(n: Int) {
        if (limit - pos >= n) return
        if (pos > 0) {
            System.arraycopy(buf, pos, buf, 0, limit - pos)
            limit -= pos
            pos = 0
        }
        while (limit < n) {
            val got = input.read(buf, limit, buf.size - limit)
            if (got < 0) throw EOFException()
            limit += got
        }
    }

    fun readByte(): Byte {
        ensure(1)
        return buf[pos++]
    }

    fun readInt(): Int {
        ensure(4)
        val v = getInt(buf, pos)
        pos += 4
        return v
    }

    fun readFloat(): Float = java.lang.Float.intBitsToFloat(readInt())

    fun readBytes(n: Int): ByteArray {
        val out = ByteArray(n)
        if (n <= BUFFER_SIZE) {
            ensure(n)
            System.arraycopy(buf, pos, out, 0, n)
            pos += n
            return out
        }
        val fromBuf = minOf(limit - pos, n)
        System.arraycopy(buf, pos, out, 0, fromBuf)
        pos += fromBuf
        var off = fromBuf
        while (off < n) {
            val got = input.read(out, off, n - off)
            if (got < 0) throw EOFException()
            off += got
        }
        return out
    }

    fun skip(total: Long) {
        var remaining = total
        val fromBuf = minOf(remaining, (limit - pos).toLong()).toInt()
        pos += fromBuf
        remaining -= fromBuf
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                if (input.read() < 0) throw EOFException()
                remaining--
            }
        }
    }
}
