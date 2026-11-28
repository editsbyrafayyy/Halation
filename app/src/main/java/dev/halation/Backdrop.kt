package dev.halation

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** How the cover fills the background. */
enum class BackdropStyle(val label: String) {
    /** The whole cover, sharp, like a print behind the window, over a drifting colour field. */
    Poster("Poster"),
    /** Only the drifting colour field (no edges, no pixels, ever). */
    Flow("Flow"),
    /** The cover cropped to fill the screen (the original look). */
    Fill("Full cover"),
}

/**
 * Everything behind the glass except the lyric lines: drawn every glass frame,
 * so it can drift slowly. Made once per cover and screen size (off the main
 * thread), together with:
 *  - a tiny preview of itself, to judge how bright and how busy the background
 *    is behind any lyric line (for readability),
 *  - a pre-blurred copy, used as the frost haze when the phone is warm.
 *
 * Square covers get the chosen style; other images (the fallback) always fill.
 */
class Backdrop(
    source: Bitmap,
    private val width: Int,
    private val height: Int,
    style: BackdropStyle,
    /** Which picture this is (the song), to tell a sharper copy from a new cover. */
    val key: String,
) {
    private val art = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    private val square = abs(art.width - art.height) <= max(art.width, art.height) * 0.08f
    val style = if (square) style else BackdropStyle.Fill

    /** Very soft, tiny copy of the cover: the colour field is made of this, stretched huge. */
    private val ambient = CoverBlur.blur(art, width = 64, radius = 5, passes = 3)

    private val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val matrix = Matrix()
    private val rect = RectF()
    private val clip = Path()

    /**
     * Draws the background at time `t` (seconds), at opacity `alpha`, onto a
     * canvas that is `w`×`h` in its own units (the screen, or a small preview).
     */
    fun draw(canvas: Canvas, w: Float, h: Float, t: Float, alpha: Float) {
        if (alpha <= 0.003f) return
        val layered = alpha < 0.997f
        if (layered) canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255).roundToInt())
        when (style) {
            BackdropStyle.Fill -> drawFill(canvas, art, w, h)
            BackdropStyle.Flow -> drawFlow(canvas, w, h, t, dim = 0)
            BackdropStyle.Poster -> {
                drawFlow(canvas, w, h, t, dim = 80)
                drawPoster(canvas, w, h, t)
            }
        }
        if (layered) canvas.restore()
    }

    /** Three huge, slowly turning copies of the soft cover, layered: a drifting field of its colours. */
    private fun drawFlow(canvas: Canvas, w: Float, h: Float, t: Float, dim: Int) {
        val big = max(w, h) * 1.25f  // big enough that rotating never shows a corner
        layer(canvas, w * 0.5f, h * 0.45f, big, 10f * sin(t * 0.05f), 255)
        layer(canvas, w * 0.35f, h * 0.78f, big * 1.1f, 180f - 15f * sin(t * 0.037f + 1f), 150)
        layer(canvas, w * 0.7f, h * 0.2f, big * 0.9f, 90f + 12f * sin(t * 0.043f + 2f), 110)
        if (dim > 0) canvas.drawColor(dim shl 24)  // let the poster stand forward
    }

    private fun layer(canvas: Canvas, cx: Float, cy: Float, size: Float, degrees: Float, alpha: Int) {
        matrix.reset()
        matrix.setScale(size / ambient.width, size / ambient.height)
        matrix.postTranslate(cx - size / 2f, cy - size / 2f)
        matrix.postRotate(degrees, cx, cy)
        filter.alpha = alpha
        canvas.drawBitmap(ambient, matrix, filter)
        filter.alpha = 255
    }

    /** The whole cover, upper part of the screen, rounded, casting a soft shadow, gently floating. */
    private fun drawPoster(canvas: Canvas, w: Float, h: Float, t: Float) {
        val side = w * 0.74f
        val drift = sin(t * 0.11f) * h * 0.003f
        val left = (w - side) / 2f
        val top = h * 0.085f + drift
        rect.set(left, top, left + side, top + side)
        val r = side * 0.035f
        shadow.setShadowLayer(side * 0.05f, 0f, side * 0.025f, 0x99000000.toInt())
        canvas.drawRoundRect(rect, r, r, shadow)
        canvas.save()
        clip.reset()
        clip.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.drawBitmap(art, null, rect, filter)
        canvas.restore()
    }

    private fun drawFill(canvas: Canvas, img: Bitmap, w: Float, h: Float) {
        val scale = max(w / img.width, h / img.height)
        val dw = img.width * scale
        val dh = img.height * scale
        rect.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
        canvas.drawBitmap(img, null, rect, filter)
    }

    // ---- Readability: how bright / busy is the background behind a spot? ----

    private val pw = 36
    private val ph = (pw * height / width.toFloat()).roundToInt().coerceAtLeast(1)
    private val lum = FloatArray(pw * ph).also { out ->
        val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(pw / width.toFloat(), ph / height.toFloat())
        draw(c, width.toFloat(), height.toFloat(), 0f, 1f)
        val px = IntArray(pw * ph)
        bmp.getPixels(px, 0, pw, 0, 0, pw, ph)
        for (i in px.indices) {
            val p = px[i]
            out[i] = (0.2126f * ((p shr 16) and 0xFF) + 0.7152f * ((p shr 8) and 0xFF) + 0.0722f * (p and 0xFF)) / 255f
        }
    }

    /**
     * Brightness (0..1) and busyness (0..~0.5, the spread of brightness) of the
     * background in a box around (cx, cy), in screen pixels.
     */
    fun measure(cx: Float, cy: Float, halfW: Float, halfH: Float, out: FloatArray) {
        val x0 = ((cx - halfW * 1.1f) / width * pw).toInt().coerceIn(0, pw - 1)
        val x1 = ((cx + halfW * 1.1f) / width * pw).toInt().coerceIn(0, pw - 1)
        val y0 = ((cy - halfH * 1.2f) / height * ph).toInt().coerceIn(0, ph - 1)
        val y1 = ((cy + halfH * 1.2f) / height * ph).toInt().coerceIn(0, ph - 1)
        var sum = 0f
        var sq = 0f
        var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val v = lum[y * pw + x]
            sum += v; sq += v * v; n++
        }
        val mean = sum / n
        out[0] = mean
        out[1] = sqrt((sq / n - mean * mean).coerceAtLeast(0f))
    }

    /** Average brightness across the middle of the screen at height `y` (for the lines behind the glass). */
    fun brightnessAt(y: Float): Float {
        val row = (y / height * ph).toInt().coerceIn(0, ph - 1)
        var sum = 0f
        for (x in pw / 8 until pw - pw / 8) sum += lum[row * pw + x]
        return sum / (pw - 2 * (pw / 8))
    }

    // ---- Pre-blurred copy for the warm-phone frost ----

    /**
     * The background, blurred like the frost haze, at 1/6 size (stretched back
     * up by the shader). Made here, off the main thread, like the preview.
     */
    val haze: BitmapShader = run {
        val step = 6
        val bmp = Bitmap.createBitmap(width / step + 1, height / step + 1, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(1f / step, 1f / step)
        draw(c, width.toFloat(), height.toFloat(), 0f, 1f)
        val blurred = CoverBlur.blur(bmp, width = bmp.width, radius = 4, passes = 3)
        BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(width / blurred.width.toFloat(), height / blurred.height.toFloat()) })
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }
}
