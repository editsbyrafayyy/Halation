package dev.halation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * One frame's worth of pictures for the shader.
 *
 * @property behind cover + the non-current lyric lines. Sits behind the glass, gets frosted.
 * @property front  only the current lyric line, on a transparent background. Sits on the
 *                  glass: stays crisp, but drops still bend it.
 * @property currentBounds where the current line's text is, in pixels (for the bulge).
 */
class Frame(val behind: Bitmap, val front: Bitmap, val currentBounds: RectF)

/**
 * Lays out the cover and lyrics at screen size.
 *
 * Temporary: lyrics are placeholder lines baked into bitmaps. Real synced lyrics
 * will re-render this whenever the current line changes.
 */
object Scene {

    // Original placeholder lines (not from any real song).
    val PLACEHOLDER_LYRICS = listOf(
        "the streetlights melt to watercolor",
        "silver light on the window",
        "every drop remembers you",
        "and the city hums your name into the rain",
        "leave the night wide open",
    )
    const val PLACEHOLDER_CURRENT = 2

    fun render(
        cover: Bitmap,
        width: Int,
        height: Int,
        lines: List<String>,
        current: Int,
        typeface: Typeface,
    ): Frame {
        val behind = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val front = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val back = Canvas(behind)
        val fore = Canvas(front)

        // Cover, scaled to fill and cropped (like CSS "object-fit: cover").
        val scale = maxOf(width.toFloat() / cover.width, height.toFloat() / cover.height)
        val w = cover.width * scale
        val h = cover.height * scale
        val dst = RectF((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        back.drawBitmap(cover, Rect(0, 0, cover.width, cover.height), dst, Paint(Paint.FILTER_BITMAP_FLAG))

        // Lyrics: centred, wrapped to the margins. Current line big and heavy,
        // the rest smaller.
        val margin = width * 0.08f
        val textWidth = (width - 2 * margin).toInt()
        val gap = width * 0.05f

        val layouts = lines.mapIndexed { i, text ->
            val isCurrent = i == current
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                // Unbounded is a variable font: weight can be any value 200..900.
                fontVariationSettings = if (isCurrent) "'wght' 800" else "'wght' 600"
                textSize = width * if (isCurrent) 0.118f else 0.074f
                letterSpacing = -0.02f
                color = if (isCurrent) 0xFFFFFFFF.toInt() else 0x8CFFFFFF.toInt()
            }
            StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
        }

        // Stack the lines around the current one, which sits a little above centre.
        val tops = FloatArray(lines.size)
        tops[current] = height * 0.45f - layouts[current].height / 2f
        var y = tops[current]
        for (i in current - 1 downTo 0) {
            y -= gap + layouts[i].height
            tops[i] = y
        }
        y = tops[current] + layouts[current].height
        for (i in current + 1 until lines.size) {
            y += gap
            tops[i] = y
            y += layouts[i].height
        }

        layouts.forEachIndexed { i, layout ->
            val canvas = if (i == current) fore else back
            canvas.save()
            canvas.translate(margin, tops[i])
            layout.draw(canvas)
            canvas.restore()
        }
        val cur = layouts[current]
        val curWidth = (0 until cur.lineCount).maxOf { cur.getLineWidth(it) }
        val left = (width - curWidth) / 2f
        val bounds = RectF(left, tops[current], left + curWidth, tops[current] + cur.height)
        return Frame(behind, front, bounds)
    }
}
