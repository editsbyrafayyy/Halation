package dev.halation

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Share line": the current lyric on frosted glass over the cover, as a
 * 1080×1920 image (story size), handed to Android's share sheet.
 */
object ShareCard {
    private const val W = 1080
    private const val H = 1920

    suspend fun share(
        context: Context,
        backdrop: Backdrop?,
        screenW: Int,
        screenH: Int,
        line: CharSequence,
        track: Track?,
        typeface: Typeface,
        weight: Int,
    ) {
        val file = withContext(Dispatchers.Default) {
            val bmp = render(backdrop, screenW, screenH, line, track, typeface, weight)
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            File(dir, "halation-lyric.png").also { f -> f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share lyric").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun render(
        backdrop: Backdrop?, screenW: Int, screenH: Int, line: CharSequence, track: Track?,
        typeface: Typeface, weight: Int,
    ): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFF0B1020.toInt())

        // The background, cropped from the screen's shape to the card's.
        if (backdrop != null && screenW > 0) {
            val s = maxOf(W / screenW.toFloat(), H / screenH.toFloat())
            c.save()
            c.translate((W - screenW * s) / 2f, (H - screenH * s) / 2f)
            c.scale(s, s)
            backdrop.draw(c, screenW.toFloat(), screenH.toFloat(), 0f, 1f)
            c.restore()
        }
        // Frost: a soft blurred copy over it, plus a faint milky veil.
        val frost = CoverBlur.blur(out, width = 108, radius = 3, passes = 3)
        c.drawBitmap(frost, Rect(0, 0, frost.width, frost.height), RectF(0f, 0f, W.toFloat(), H.toFloat()),
            Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 205 })
        c.drawColor(0x14FFFFFF)

        // Light text, or dark on a bright background.
        val bright = backdrop?.brightnessAt(screenH * 0.5f) ?: 0f
        val dark = bright > 0.62f
        val ink = if (dark) 0xFF14161C.toInt() else 0xFFFFFFFF.toInt()

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            fontVariationSettings = "'wght' $weight"
            textSize = W * 0.095f
            letterSpacing = -0.02f
            color = ink
            setShadowLayer(28f, 0f, 6f, if (dark) 0x55FFFFFF else 0x66000000)
        }
        val layout = StaticLayout.Builder.obtain(line, 0, line.length, paint, (W * 0.82f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
            .build()
        c.save()
        c.translate(W * 0.09f, H * 0.5f - layout.height / 2f)
        layout.draw(c)
        c.restore()

        // Credit at the bottom.
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            fontVariationSettings = "'wght' 500"
            textSize = W * 0.03f
            color = ink
            alpha = 190
            textAlign = Paint.Align.CENTER
        }
        track?.let {
            c.drawText(listOf(it.title, it.artist).filter(String::isNotBlank).joinToString("  ·  "), W / 2f, H - 210f, small)
        }
        small.apply { textSize = W * 0.022f; letterSpacing = 0.4f; alpha = 130 }
        c.drawText("HALATION", W / 2f, H - 130f, small)
        return out
    }
}
