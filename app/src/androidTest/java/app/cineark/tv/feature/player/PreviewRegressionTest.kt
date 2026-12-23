package app.cineark.tv.feature.player

import android.graphics.Bitmap
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.TrickplayInfo
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewRegressionTest {
    private val server = MediaServer("preview", "Preview", "https://preview.test", ServerType.JELLYFIN, "token", "user")

    private fun jpg(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, output))
        bitmap.recycle()
        return output.toByteArray()
    }

    private fun client(image: (String) -> ByteArray?) = OkHttpClient.Builder().addInterceptor { chain ->
        val bytes = image(chain.request().url.encodedPath)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (bytes != null) 200 else 404).message("preview")
            .body((bytes ?: ByteArray(0)).toResponseBody()).build()
    }.build()

    @Test
    fun chapterCacheEvictsOldestAndRejectsOversizedDecodedImage() = runBlocking {
        val calls = AtomicInteger()
        val small = jpg(80, 45)
        val large = jpg(1024, 512)
        val http = client { path ->
            if (!path.contains("/Chapter/")) null else {
                calls.incrementAndGet()
                if (path.endsWith("/13")) large else small
            }
        }
        val item = LibraryItem("chapters", "Chapters", ItemType.MOVIE,
            chapters = List(14) { MediaChapter("Chapter $it", it * 1000L, imageTag = "tag$it") })
        val session = SeekThumbnailSession(server, item, null, http)
        try {
            repeat(13) { assertEquals(80, session.thumbnailAt(it * 1000L)?.width) }
            assertEquals(45, session.thumbnailAt(12_000L)?.height)
            assertEquals(13, calls.get())
            assertEquals(80, session.thumbnailAt(0L)?.width)
            assertEquals(14, calls.get())
            assertNull(session.thumbnailAt(13_000L))
            assertNull(session.thumbnailAt(13_000L))
            assertEquals(15, calls.get())
        } finally {
            session.release()
        }
    }

    @Test
    fun twoFramesShareOneDecodedTileAndReleaseStopsRequests() = runBlocking {
        val calls = AtomicInteger()
        val tile = jpg(160, 45)
        val http = client { calls.incrementAndGet(); tile }
        val item = LibraryItem("tile", "Tile", ItemType.MOVIE,
            trickplay = mapOf("src" to TrickplayInfo(80, 45, 2, 1, 2, 1000)))
        val session = SeekThumbnailSession(server, item, "src", http)
        try {
            assertEquals(80, session.thumbnailAt(0L)?.width)
            assertEquals(45, session.thumbnailAt(1000L)?.height)
        } finally {
            session.release()
        }
        assertNull(session.thumbnailAt(0L))
        assertEquals(1, calls.get())
    }
}
