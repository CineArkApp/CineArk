package app.cineark.tv.core.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.Dimension
import app.cineark.tv.core.auth.model.AccountAvatarPresets

/**
 * Coil 3 自定义 Fetcher：将 `cineark-emoji://avatar?character=...&color=...` 渲染为圆形底色 + 居中 Emoji 位图。
 * 供任意使用 `AsyncImage(model = account.avatarUrl)` 的界面与取色器无缝复用。
 */
class EmojiAvatarFetcher(
    private val character: String,
    private val backgroundArgb: Int,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val widthPx = (options.size.width as? Dimension.Pixels)?.px ?: 256
        val heightPx = (options.size.height as? Dimension.Pixels)?.px ?: 256
        val sizePx = maxOf(widthPx, heightPx).coerceIn(48, 512)
        val bitmap = createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(backgroundArgb)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = sizePx * 0.53f
        }
        val fm = paint.fontMetrics
        val baseline = (sizePx - fm.ascent - fm.descent) / 2f
        Canvas(bitmap).drawText(character, sizePx / 2f, baseline, paint)
        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = false,
            dataSource = DataSource.MEMORY,
        )
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (!data.scheme.equals(AccountAvatarPresets.EMOJI_SCHEME, ignoreCase = true)) return null
            val parsed = AccountAvatarPresets.parseEmojiAvatarUri(data.toString()) ?: return null
            return EmojiAvatarFetcher(parsed.first, parsed.second, options)
        }
    }
}
