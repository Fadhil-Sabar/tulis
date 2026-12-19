package io.github.fadhil_sabar.tulis.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Random

class RawPageCodecBulkTest {
    private val imageNamePattern = Regex("^img_[0-9a-f]{40}\\.(webp|png|jpg)$")

    private class TrickleInputStream(private val data: ByteArray, private val chunk: Int) : InputStream() {
        private var pos = 0

        override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= data.size) return -1
            val n = minOf(len, chunk, data.size - pos)
            System.arraycopy(data, pos, b, off, n)
            pos += n
            return n
        }
    }

    private fun hexImageName(rnd: Random, ext: String): String {
        val sb = StringBuilder("img_")
        repeat(40) { sb.append("0123456789abcdef"[rnd.nextInt(16)]) }
        return sb.append('.').append(ext).toString()
    }

    private fun bigPage(): RawPage {
        val rnd = Random(42L)
        val strokes = ArrayList<RawStroke>()
        for (s in 0 until 400) {
            val count = if (s == 0) 0 else 1 + rnd.nextInt(80)
            val pressures = FloatArray(count) { if (s == 5 && it == 0) Float.NaN else rnd.nextFloat() }
            strokes.add(
                RawStroke(
                    brushOrdinal = rnd.nextInt(5),
                    colorArgb = rnd.nextInt(),
                    sizePx = 1f + rnd.nextFloat() * 30f,
                    matrix = FloatArray(6) { rnd.nextFloat() * 3f },
                    data = RawStrokeData.Points(
                        toolType = rnd.nextInt(4),
                        strokeUnitLengthCm = rnd.nextFloat(),
                        x = FloatArray(count) { rnd.nextFloat() * 2000f },
                        y = FloatArray(count) { rnd.nextFloat() * 2000f },
                        elapsedTimeMillis = LongArray(count) { rnd.nextLong() ushr 1 },
                        pressure = pressures,
                        tiltRadians = FloatArray(count) { rnd.nextFloat() },
                        orientationRadians = FloatArray(count) { rnd.nextFloat() * 6f }
                    )
                )
            )
        }
        val texts = listOf(
            RawText(10f, 20f, 16f, 0xFF112233.toInt(), 120f, "Catatan rapat"),
            RawText(30f, 40f, 12f, 0xFFFFFFFF.toInt(), 80f, "héllo wörld"),
            RawText(50f, 60f, 18f, 0xFF000000.toInt(), 200f, "日本語テキスト 🎉🚀"),
            RawText(0f, 0f, 14f, 0, 0f, ""),
            RawText(70f, 80f, 14f, 0xFF00AA55.toInt(), 5000f, "ä日".repeat(40_000))
        )
        val images = listOf(
            RawImage(hexImageName(rnd, "webp"), 100f, 200f, 300f, 150f, 0f),
            RawImage(hexImageName(rnd, "png"), -40f, 500.5f, 64f, 64f, 33.3f),
            RawImage(hexImageName(rnd, "jpg"), 0f, 0f, 1f, 1f, -90f)
        )
        return RawPage(strokes, texts, images)
    }

    private fun encodeBytes(page: RawPage): ByteArray {
        val buffer = ByteArrayOutputStream()
        RawPageCodec.write(buffer, page)
        return buffer.toByteArray()
    }

    private fun encodeReference(page: RawPage): ByteArray {
        val buffer = ByteArrayOutputStream()
        val dos = DataOutputStream(buffer)
        val version = if (page.images.isEmpty()) RawPageCodec.VERSION_2 else RawPageCodec.VERSION_3
        dos.writeInt(RawPageCodec.MAGIC)
        dos.writeByte(version.toInt())
        dos.writeInt(page.strokes.size)
        for (stroke in page.strokes) {
            val points = stroke.data as RawStrokeData.Points
            dos.writeByte(stroke.brushOrdinal)
            dos.writeInt(stroke.colorArgb)
            dos.writeFloat(stroke.sizePx)
            for (m in 0 until 6) {
                dos.writeFloat(stroke.matrix[m])
            }
            dos.writeByte(points.toolType)
            dos.writeFloat(points.strokeUnitLengthCm)
            dos.writeInt(points.count)
            for (p in 0 until points.count) {
                dos.writeFloat(points.x[p])
                dos.writeFloat(points.y[p])
                dos.writeLong(points.elapsedTimeMillis[p])
                dos.writeFloat(points.pressure[p])
                dos.writeFloat(points.tiltRadians[p])
                dos.writeFloat(points.orientationRadians[p])
            }
        }
        dos.writeInt(page.texts.size)
        for (item in page.texts) {
            dos.writeFloat(item.x)
            dos.writeFloat(item.y)
            dos.writeFloat(item.sizeWorld)
            dos.writeInt(item.colorArgb)
            dos.writeFloat(item.widthWorld)
            val utf8 = item.text.toByteArray(StandardCharsets.UTF_8)
            dos.writeInt(utf8.size)
            dos.write(utf8)
        }
        if (page.images.isNotEmpty()) {
            dos.writeInt(page.images.size)
            for (img in page.images) {
                dos.writeFloat(img.cx)
                dos.writeFloat(img.cy)
                dos.writeFloat(img.w)
                dos.writeFloat(img.h)
                dos.writeFloat(img.rotationDeg)
                val name = img.name.toByteArray(StandardCharsets.US_ASCII)
                dos.writeInt(name.size)
                dos.write(name)
            }
        }
        dos.flush()
        return buffer.toByteArray()
    }

    @Test
    fun writeMatchesReferenceEncoderByteForByte() {
        val page = bigPage()
        val expected = encodeReference(page)
        assertTrue(expected.size > 600_000)
        assertArrayEquals(expected, encodeBytes(page))
    }

    @Test
    fun writeMatchesReferenceEncoderForV2() {
        val page = bigPage().copy(images = emptyList())
        assertArrayEquals(encodeReference(page), encodeBytes(page))
    }

    @Test
    fun readRoundTripsBigPage() {
        val page = bigPage()
        assertEquals(page, RawPageCodec.read(ByteArrayInputStream(encodeBytes(page))))
        val v2 = page.copy(images = emptyList())
        assertEquals(v2, RawPageCodec.read(ByteArrayInputStream(encodeBytes(v2))))
    }

    @Test
    fun parsesWhenInputReturnsSevenBytesPerRead() {
        val page = bigPage()
        val bytes = encodeBytes(page)
        assertEquals(page, RawPageCodec.read(TrickleInputStream(bytes, 7)))
        assertEquals(
            page.images.map { it.name },
            RawPageCodec.readImageNames(TrickleInputStream(bytes, 7))
        )
    }

    @Test
    fun truncatedPagesAlwaysThrow() {
        val bytes = encodeBytes(bigPage())
        var offset = 0
        while (offset < bytes.size) {
            val prefix = bytes.copyOf(offset)
            try {
                RawPageCodec.read(ByteArrayInputStream(prefix))
                fail("read returned for prefix of $offset bytes")
            } catch (e: IOException) {
            }
            try {
                RawPageCodec.readImageNames(ByteArrayInputStream(prefix))
                fail("readImageNames returned for prefix of $offset bytes")
            } catch (e: IOException) {
            }
            offset += 997
        }
    }

    @Test
    fun readImageNamesMatchesReadForV3() {
        val page = bigPage()
        val bytes = encodeBytes(page)
        val names = RawPageCodec.readImageNames(ByteArrayInputStream(bytes))
        assertEquals(RawPageCodec.read(ByteArrayInputStream(bytes)).images.map { it.name }, names)
        assertEquals(3, names.size)
        names.forEach { assertTrue(imageNamePattern.matches(it)) }
    }

    @Test
    fun readImageNamesEmptyForV2() {
        val bytes = encodeBytes(bigPage().copy(images = emptyList()))
        assertEquals(RawPageCodec.VERSION_2, bytes[4])
        assertEquals(emptyList<String>(), RawPageCodec.readImageNames(ByteArrayInputStream(bytes)))
    }

    @Test
    fun readImageNamesThrowsForTruncatedV3() {
        val bytes = encodeBytes(bigPage())
        assertEquals(RawPageCodec.VERSION_3, bytes[4])
        for (cut in listOf(bytes.size - 1, bytes.size - 30, bytes.size / 2)) {
            try {
                RawPageCodec.readImageNames(ByteArrayInputStream(bytes.copyOf(cut)))
                fail("readImageNames returned for $cut bytes")
            } catch (e: IOException) {
            }
        }
    }

    @Test
    fun readImageNamesThrowsForBadMagic() {
        val bytes = encodeBytes(bigPage())
        bytes[0] = 0
        try {
            RawPageCodec.readImageNames(ByteArrayInputStream(bytes))
            fail("readImageNames accepted bad magic")
        } catch (e: IOException) {
            assertTrue(e.message!!.startsWith("Invalid magic header"))
        }
    }
}
