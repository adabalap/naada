package com.adabala.naada.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import coil.imageLoader
import coil.request.ImageRequest
import com.adabala.naada.R
import com.adabala.naada.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A picture to send on WhatsApp/Instagram: the cover, the song, one line of its
 * lyrics (Telugu script stays as it is), on a background made from the cover's colours.
 */
object SongCard {
    /** A memorable line: the most repeated lyric line (usually the hook), else one from the middle. */
    fun pickLine(lyrics: String): String? {
        val lines = lyrics.lines().map { it.replace(Regex("^\\[[^]]*]"), "").trim() }
            .filter { it.length in 8..70 && !it.startsWith("(") }
        if (lines.isEmpty()) return null
        val counts = lines.groupingBy { it.lowercase() }.eachCount()
        val top = counts.maxByOrNull { it.value }
        return if (top != null && top.value > 1) lines.first { it.lowercase() == top.key } else lines[lines.size / 2]
    }

    suspend fun make(context: Context, song: Song, line: String?): File = withContext(Dispatchers.Default) {
        val w = 1080; val h = 1350
        val cover = runCatching {
            val req = ImageRequest.Builder(context).data(song.image.replace("http://", "https://").replace("150x150", "500x500"))
                .allowHardware(false).size(900).build()
            (context.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
        val pal = cover?.let { androidx.palette.graphics.Palette.from(it).generate() }
        val c1 = pal?.getDarkVibrantColor(pal.getDarkMutedColor(0xFF2B1B4A.toInt())) ?: 0xFF2B1B4A.toInt()
        val c2 = pal?.getVibrantColor(pal.getMutedColor(0xFF7A3B2E.toInt())) ?: 0xFF7A3B2E.toInt()

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c2, c1, Shader.TileMode.CLAMP)
        })
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = 0x55000000 })

        // Cover, rounded, with a soft shadow.
        val size = 700f
        val left = (w - size) / 2f; val top = 130f
        val rect = RectF(left, top, left + size, top + size)
        cv.drawRoundRect(RectF(rect.left + 6, rect.top + 18, rect.right + 6, rect.bottom + 18), 48f, 48f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
        if (cover != null) {
            val save = cv.save()
            cv.clipPath(android.graphics.Path().apply { addRoundRect(rect, 48f, 48f, android.graphics.Path.Direction.CW) })
            cv.drawBitmap(cover, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
            cv.restoreToCount(save)
        } else cv.drawRoundRect(rect, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c2 })

        val sora = runCatching { ResourcesCompat.getFont(context, R.font.sora) }.getOrNull()
        fun paint(sizePx: Float, alpha: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(alpha, 255, 255, 255)
            textSize = sizePx
            typeface = if (bold && sora != null) android.graphics.Typeface.create(sora, android.graphics.Typeface.BOLD) else android.graphics.Typeface.DEFAULT
        }
        fun block(text: String, p: TextPaint, y: Float, maxLines: Int): Float {
            val l = StaticLayout.Builder.obtain(text, 0, text.length, p, w - 160)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(maxLines)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            cv.save(); cv.translate(80f, y); l.draw(cv); cv.restore()
            return y + l.height
        }
        var y = top + size + 70f
        y = block(song.title, paint(62f, 255, true), y, 2) + 12f
        y = block(song.artist, paint(40f, 200, false), y, 1) + 44f
        if (!line.isNullOrBlank()) block("“$line”", paint(44f, 235, false).apply { textSkewX = -0.12f }, y, 3)
        block("♪ Naada · నాద", paint(34f, 170, true), h - 90f, 1)

        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "naada-${song.id.takeLast(12)}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f
    }

    fun share(context: Context, file: File, text: String, pkg: String? = null): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (pkg != null) setPackage(pkg)
        }
        return runCatching { context.startActivity(if (pkg == null) Intent.createChooser(i, "Share song card") else i); true }.getOrDefault(false)
    }
}
