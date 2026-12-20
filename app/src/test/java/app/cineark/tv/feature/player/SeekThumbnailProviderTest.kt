package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.TrickplayInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class SeekThumbnailProviderTest {

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun buildSampleBif(frames: List<Pair<Int, ByteArray>>, multiplierMs: Int = 1000): ByteArray {
        val out = ByteArrayOutputStream()
        // 8-byte Roku/Emby BIF magic
        out.write(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
        writeIntLE(out, 0) // version
        writeIntLE(out, frames.size) // count
        writeIntLE(out, multiplierMs) // timestamp multiplier
        repeat(64 - 20) { out.write(0) } // reserved padding to byte 64

        val indexSize = (frames.size + 1) * 8
        var dataOffset = 64 + indexSize
        for ((ts, payload) in frames) {
            writeIntLE(out, ts)
            writeIntLE(out, dataOffset)
            dataOffset += payload.size
        }
        // Sentinel entry
        writeIntLE(out, -1)
        writeIntLE(out, dataOffset)
        for ((_, payload) in frames) {
            out.write(payload)
        }
        return out.toByteArray()
    }

    @Test
    fun bifIndexParsesAndFindsNearestFrameByBinarySearch() {
        val f0 = byteArrayOf(0x01, 0x02, 0x03)
        val f1 = byteArrayOf(0x0A, 0x0B)
        val f2 = byteArrayOf(0x11, 0x12, 0x13, 0x14)
        val raw = buildSampleBif(listOf(0 to f0, 10 to f1, 20 to f2), multiplierMs = 1000)

        val idx = BifIndex.parse(raw)
        assertNotNull(idx)
        assertEquals(3, idx!!.frameCount)
        assertArrayEquals(f0, idx.frameBytesAt(0L))
        assertArrayEquals(f0, idx.frameBytesAt(9_999L))
        assertArrayEquals(f1, idx.frameBytesAt(10_000L))
        assertArrayEquals(f1, idx.frameBytesAt(18_500L))
        assertArrayEquals(f2, idx.frameBytesAt(25_000L))
        assertNull(BifIndex.parse(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun trickplayTileCoordMapsAcrossMultipleSheets() {
        val info = TrickplayInfo(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 250,
            intervalMs = 10_000,
        )
        assertEquals(TrickplayTileCoord(tileIndex = 0, col = 0, row = 0), info.tileCoordFor(0L))
        assertEquals(TrickplayTileCoord(tileIndex = 0, col = 5, row = 2), info.tileCoordFor(250_000L))
        assertEquals(TrickplayTileCoord(tileIndex = 1, col = 3, row = 0), info.tileCoordFor(1_030_000L))
        // 超出总时长应限幅到最后一帧（index 249）
        assertEquals(TrickplayTileCoord(tileIndex = 2, col = 9, row = 4), info.tileCoordFor(9_999_000L))
    }

    @Test
    fun findChapterImageIndexSkipsTaglessChaptersAndPicksNearest() {
        val chapters = listOf(
            MediaChapter(name = "Intro", startMs = 0L, imageTag = "tag0"),
            MediaChapter(name = "NoImg", startMs = 60_000L, imageTag = null),
            MediaChapter(name = "Act 2", startMs = 300_000L, imageTag = "tag2"),
        )
        assertEquals(0 to "tag0", findChapterImageIndex(chapters, 120_000L))
        assertEquals(2 to "tag2", findChapterImageIndex(chapters, 310_000L))
        assertNull(findChapterImageIndex(listOf(MediaChapter("x", 0L, null)), 10_000L))
    }
}
