package dev.halation

import android.graphics.BitmapShader
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** How the cover fills the background. (Saved by position: add new ones at the end.) */
enum class BackdropStyle(val label: String) {
    /** The whole cover, sharp, like a print behind the window, over the colour field. */
    Poster("Poster"),
    /** Only the drifting colour field (no edges, no pixels, ever). */
    Flow("Flow"),
    /** The cover cropped to fill the screen (the original look). */
    Fill("Full cover"),
    /** The cover as the label of a turning record. */
    Vinyl("Vinyl"),
    /** Night: out-of-focus lights in the cover's colours drifting past, like a street through a wet window. */
    City("City lights"),
    /** The cover filling the screen, slowly drifting and zooming. */
    Pan("Slow pan"),
    /** A photo of the artist, slowly drifting (the cover's colours if there's none). */
    Artist("Artist photo"),
    /** Picks one of the others for each cover. */
    Auto("Auto");

    /** Shows the cover as an object in the upper part of the screen (the lyrics sit lower). */
    val framed get() = this == Poster || this == Vinyl

    companion object {
        /** The order they're offered in settings. */
        val menu = listOf(Auto, Poster, Vinyl, Flow, City, Pan, Fill, Artist)
    }
}

/**
 * Everything behind the glass except the lyric lines: drawn every glass frame,
 * so it can drift slowly. Made once per cover and screen size (off the main
 * thread), together with:
 *  - a tiny preview of itself, to judge how bright and how busy the background
 *    is behind any lyric line (for readability),
 *  - a pre-blurred copy, used as the frost haze when the phone is warm.
 *
 * Every style is plain image drawing (no extra shader), so none of them adds
 * to the glass's cost: that's where the battery goes.
 */
class Backdrop(
    source: Bitmap,
    private val width: Int,
    private val height: Int,
    style: BackdropStyle,
    /** Which song this is for, to tell a sharper copy from a new cover. */
    val key: String,
    /** True when it's the stand-in picture (the song's own cover hasn't arrived). */
    val placeholder: Boolean = false,
    /** True when the picture is the artist's photo, not the cover (so it fades in, not swaps). */
    val artistPhoto: Boolean = false,
    /** Which picture the music app sent (its fingerprint): a different one fades in, the same one sharper swaps. */
    val picture: Int? = null,
) {
    private val art = readable(source)
    val style = effectiveStyle(art, style)

    /** The cover's colours for the scene (made here, with the rest, so they arrive together). */
    val grade = Grade.of(art)

    /** Where the poster (or record) sits, if this style shows one. */
    val poster: RectF? = if (this.style.framed) posterRect(width.toFloat(), height.toFloat()) else null

    private val palette = paletteOf(art)

    /** Weather that suits this cover (for "Match each cover"). */
    val suggested: Preset = suggestFor(palette)
    private val field = ColorField(
        palette, height / width.toFloat(),
        dim = when (this.style) { BackdropStyle.Poster, BackdropStyle.Vinyl -> 0.3f; else -> 0f },
        night = this.style == BackdropStyle.City,
    )

    private val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val rect = RectF()

    /**
     * Draws the background at time `t` (seconds), at opacity `alpha`, onto a
     * canvas that is `w`×`h` in its own units (the screen, or a small preview).
     * `energy` (0..1) swells the colour field when a line starts; `tiltX/Y`
     * (-1..1) shift the layers by their depth.
     */
    fun draw(
        canvas: Canvas, w: Float, h: Float, t: Float, alpha: Float,
        energy: Float = 0f, tiltX: Float = 0f, tiltY: Float = 0f,
    ) {
        if (alpha <= 0.003f) return
        val layered = alpha < 0.997f
        if (layered) canvas.saveLayerAlpha(0f, 0f, w, h, (alpha * 255).roundToInt())
        // Depth: the far layer slides further than the glass when the phone
        // tilts, the poster less (it's nearer).
        val farX = -tiltX * w * 0.012f
        val farY = -tiltY * w * 0.012f
        val nearX = tiltX * w * 0.005f
        val nearY = tiltY * w * 0.005f
        when (style) {
            BackdropStyle.Fill -> drawCover(canvas, w, h, farX, farY, pan = 0f)
            BackdropStyle.Pan, BackdropStyle.Artist -> drawCover(canvas, w, h, farX, farY, pan = t)
            BackdropStyle.Flow, BackdropStyle.Auto -> drawField(canvas, w, h, t, energy, farX, farY)
            BackdropStyle.City -> {
                drawField(canvas, w, h, t, energy, farX, farY)
                city.draw(canvas, w, h, t, tiltX, tiltY)
            }
            BackdropStyle.Poster -> {
                drawField(canvas, w, h, t, energy, farX, farY)
                drawPoster(canvas, w, h, t, nearX, nearY)
            }
            BackdropStyle.Vinyl -> {
                drawField(canvas, w, h, t, energy, farX, farY)
                drawVinyl(canvas, w, h, t, nearX, nearY)
            }
        }
        if (layered) canvas.restore()
    }

    /** The colour field, slightly oversized so the parallax never shows an edge. */
    private fun drawField(canvas: Canvas, w: Float, h: Float, t: Float, energy: Float, dx: Float, dy: Float) {
        field.render(t, energy)
        val over = 1.06f
        rect.set(-w * (over - 1f) / 2f + dx, -h * (over - 1f) / 2f + dy, w * (1f + (over - 1f) / 2f) + dx, h * (1f + (over - 1f) / 2f) + dy)
        canvas.drawBitmap(field.bitmap, null, rect, filter)
    }

    // ---- Poster ----

    private val posterSide = posterRect(width.toFloat(), height.toFloat()).width()
    private val posterShader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val posterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = posterShader }
    /** The shadow takes the cover's own darkest colour, so it sits in the scene instead of looking cut out. */
    private val shadowColor = palette.first().let { lab ->
        val c = ColorField.toArgb(lab[0] * 0.45f, lab[1] * 0.8f, lab[2] * 0.8f, 1f)
        Color.argb(170, Color.red(c), Color.green(c), Color.blue(c))
    }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    /** Light catching the top edge, fading down the sides. */
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeWidth = max(1.5f, posterSide * 0.004f)
        shader = LinearGradient(0f, 0f, 0f, posterSide * 0.45f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
    }

    /** The whole cover, upper part of the screen, rounded, casting a soft tinted shadow, gently floating. */
    private fun drawPoster(canvas: Canvas, w: Float, h: Float, t: Float, dx: Float, dy: Float) {
        rect.set(posterRect(w, h))
        rect.offset(dx, dy + sin(t * 0.11f) * h * 0.003f)  // a gentle float
        val side = rect.width()
        val r = side * 0.035f
        shadow.setShadowLayer(side * 0.06f, 0f, side * 0.03f, shadowColor)
        canvas.drawRoundRect(rect, r, r, shadow)
        canvas.save()
        canvas.translate(rect.left, rect.top)
        val k = side / posterSide  // the same paints at any size (the preview is tiny)
        canvas.scale(k, k)
        matrix.setScale(posterSide / art.width, posterSide / art.height)
        posterShader.setLocalMatrix(matrix)
        val lr = posterSide * 0.035f
        canvas.drawRoundRect(0f, 0f, posterSide, posterSide, lr, lr, posterPaint)
        val inset = edge.strokeWidth / 2f
        canvas.drawRoundRect(inset, inset, posterSide - inset, posterSide - inset, lr, lr, edge)
        canvas.restore()
    }

    // ---- Vinyl ----

    private val disc: Bitmap? = if (this.style == BackdropStyle.Vinyl) makeDisc(posterSide.roundToInt(), key.hashCode()) else null
    private val labelShader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = labelShader }
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0B0D.toInt() }
    private val labelRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE; color = 0x40000000; strokeWidth = max(1f, posterSide * 0.004f)
    }

    /**
     * A record where the poster would be: the grooves and their sheen stay put
     * (they look the same at any angle, and the light doesn't turn), only the
     * label with the cover on it turns.
     */
    private fun drawVinyl(canvas: Canvas, w: Float, h: Float, t: Float, dx: Float, dy: Float) {
        val d = disc ?: return
        rect.set(posterRect(w, h))
        rect.offset(dx, dy)
        val side = rect.width()
        val cx = rect.centerX()
        val cy = rect.centerY()
        shadow.setShadowLayer(side * 0.05f, 0f, side * 0.025f, shadowColor)
        canvas.drawCircle(cx, cy, side / 2f - 1f, shadow)
        canvas.drawBitmap(d, null, rect, filter)
        val lr = side * 0.19f
        matrix.setScale(2f * lr / art.width, 2f * lr / art.height)
        matrix.postTranslate(cx - lr, cy - lr)
        matrix.postRotate((t * 360f / 14f) % 360f, cx, cy)  // one turn every 14 s (slower when paused)
        labelShader.setLocalMatrix(matrix)
        canvas.drawCircle(cx, cy, lr, labelPaint)
        canvas.drawCircle(cx, cy, lr, labelRim)
        canvas.drawCircle(cx, cy, lr * 0.08f, hole)
    }

    // ---- Full cover / slow pan ----

    /**
     * The cover filling the screen. Panning: slightly zoomed, drifting slowly
     * across the part that's off screen (a square cover on a tall screen has
     * plenty to either side) and breathing in and out.
     */
    private fun drawCover(canvas: Canvas, w: Float, h: Float, dx: Float, dy: Float, pan: Float) {
        val moving = style == BackdropStyle.Pan || style == BackdropStyle.Artist
        val zoom = if (moving) 1.1f + 0.05f * sin(pan * 0.031f) else 1.04f  // a little room for the parallax
        val scale = max(w / art.width, h / art.height) * zoom
        val dw = art.width * scale
        val dh = art.height * scale
        val roomX = (dw - w) / 2f
        val roomY = (dh - h) / 2f
        val px = if (moving) roomX * 0.8f * sin(pan * 0.019f) else 0f
        val py = if (moving) roomY * 0.6f * cos(pan * 0.023f) else 0f
        val ox = (w - dw) / 2f + (px + dx).coerceIn(-roomX, roomX)
        val oy = (h - dh) / 2f + (py + dy).coerceIn(-roomY, roomY)
        rect.set(ox, oy, ox + dw, oy + dh)
        canvas.drawBitmap(art, null, rect, filter)
        if (moving) canvas.drawColor(0x30000000)  // a touch darker: a whole photo is busy behind lyrics
    }

    // ---- City lights ----

    private val city by lazy { CityLights(palette, key.hashCode()) }

    companion object {
        /**
         * What a style becomes for this picture. Auto picks one from the cover;
         * only square pictures can be posters or records.
         */
        fun effectiveStyle(art: Bitmap, style: BackdropStyle): BackdropStyle {
            val s = if (style == BackdropStyle.Auto) autoStyle(art) else style
            val square = abs(art.width - art.height) <= max(art.width, art.height) * 0.08f
            return if (s.framed && !square) BackdropStyle.Fill else s
        }

        /**
         * Auto: dark covers become night streets, black-and-white ones a
         * record, very colourful ones the colour field, and the rest a poster.
         */
        private fun autoStyle(art: Bitmap): BackdropStyle {
            val tiny = Bitmap.createScaledBitmap(readable(art), 12, 12, true)
            var l = 0f
            var c = 0f
            for (y in 0 until 12) for (x in 0 until 12) {
                val lch = ColorMath.toLch(tiny.getPixel(x, y))
                l += lch.l; c += lch.c
            }
            l /= 144f; c /= 144f
            return when {
                l < 0.27f -> BackdropStyle.City
                c < 0.035f -> BackdropStyle.Vinyl
                c > 0.13f -> BackdropStyle.Flow
                else -> BackdropStyle.Poster
            }
        }

        /** The poster's place on a `w`×`h` screen: centred, in the upper part. */
        fun posterRect(w: Float, h: Float): RectF {
            if (w > h) {
                // Landscape: the cover on the left, the lyrics beside it.
                val side = minOf(h * 0.66f, w * 0.38f)
                val left = w * 0.25f - side / 2f
                val top = (h - side) / 2f
                return RectF(left, top, left + side, top + side)
            }
            val side = minOf(w * 0.74f, h * 0.36f)  // short, wide screens: keep room for lyrics
            val left = (w - side) / 2f
            val top = h * 0.085f
            return RectF(left, top, left + side, top + side)
        }

        // GPU-only ("hardware") bitmaps can't be read or drawn into a software canvas.
        private fun readable(b: Bitmap) = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b

        /** Up to five of the cover's colours in OKLab, most common first. */
        private fun paletteOf(art: Bitmap): List<FloatArray> {
            val sw = Palette.from(art).maximumColorCount(16).generate().swatches.sortedByDescending { it.population }
            val picked = mutableListOf<FloatArray>()
            for (s in sw) {
                val lab = ColorField.lab(s.rgb)
                if (picked.none { dist(it, lab) < 0.07f }) picked += lab
                if (picked.size == 5) break
            }
            if (picked.isEmpty()) picked += ColorField.lab(0xFF263248.toInt())
            // Fewer than five: lighter and darker versions of what there is.
            var i = 0
            while (picked.size < 5) {
                val b = picked[i % picked.size]
                val up = (i / picked.size) % 2 == 0
                picked += floatArrayOf((b[0] + if (up) 0.12f else -0.1f).coerceIn(0.1f, 0.85f), b[1] * 0.9f, b[2] * 0.9f)
                i++
            }
            return picked
        }

        /**
         * Dark covers get a downpour, grey ones mist, cool light ones snow,
         * warm bright ones a drizzle, and the rest rain.
         */
        private fun suggestFor(p: List<FloatArray>): Preset {
            val main = p[0]
            val chroma = sqrt(main[1] * main[1] + main[2] * main[2])
            var hue = Math.toDegrees(kotlin.math.atan2(main[2], main[1]).toDouble()).toFloat()
            if (hue < 0f) hue += 360f
            val light = p.map { it[0] }.average().toFloat()
            fun preset(name: String) = PRESETS.first { it.name == name }
            return when {
                light < 0.3f -> Preset("Downpour", Weather.Rain, 0.95f, 0.7f, false)
                chroma < 0.03f -> preset("Misted")
                hue in 190f..270f && light > 0.6f -> preset("Snowfall")
                (hue < 100f || hue > 330f) && light > 0.55f -> preset("Drizzle")
                else -> preset("Rain")
            }
        }

        private fun dist(a: FloatArray, b: FloatArray): Float {
            val d0 = a[0] - b[0]; val d1 = a[1] - b[1]; val d2 = a[2] - b[2]
            return sqrt(d0 * d0 + d1 * d1 + d2 * d2)
        }

        /** A record (grooves, sheen) without its label, `side` px across. */
        private fun makeDisc(side: Int, seed: Int): Bitmap {
            val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val r = side / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(
                r, r, r, intArrayOf(0xFF1C1C21.toInt(), 0xFF0F0F12.toInt(), 0xFF16161A.toInt()),
                floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP,
            )
            c.drawCircle(r, r, r, p)
            p.shader = null
            // Grooves: fine rings of slightly different shine, with a few gaps between tracks.
            p.style = Paint.Style.STROKE
            p.strokeWidth = max(1f, side / 650f)
            val rnd = Random(seed)
            var rr = r * 0.40f
            while (rr < r * 0.965f) {
                p.color = Color.argb(5 + rnd.nextInt(13), 255, 255, 255)
                c.drawCircle(r, r, rr, p)
                rr += p.strokeWidth * (1.7f + rnd.nextFloat()) + if (rnd.nextFloat() < 0.012f) side * 0.012f else 0f
            }
            // The sheen: light catching the grooves on two opposite sides.
            p.style = Paint.Style.FILL
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            p.shader = SweepGradient(
                r, r, intArrayOf(0, 0x26FFFFFF, 0, 0, 0x1CFFFFFF, 0),
                floatArrayOf(0f, 0.09f, 0.2f, 0.5f, 0.59f, 0.7f),
            )
            c.drawCircle(r, r, r, p)
            // A soft rim.
            p.xfermode = null
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = max(1f, side * 0.006f)
            p.color = 0x22FFFFFF
            c.drawCircle(r, r, r - p.strokeWidth, p)
            return bmp
        }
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
        blurred.prepareToDraw()
        BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(width / blurred.width.toFloat(), height / blurred.height.toFloat()) })
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }

    init {
        // Start uploading the images to the GPU now, off the main thread, so
        // the first frame that shows them (mid-transition) doesn't stutter.
        art.prepareToDraw()
        disc?.prepareToDraw()
    }
}

/**
 * The living colour field: soft blobs of the cover's colours drifting past
 * each other over a dark base, mixed in OKLab (blends stay clean: no muddy
 * grey between two colours). Two songs' fields move identically, so
 * crossfading from one to the next reads as the colours morphing.
 *
 * Worked out small on the CPU (a couple of thousand pixels) and stretched to
 * the screen: behind frosted glass nobody can tell, and the GPU only draws one
 * plain image.
 */
private class ColorField(palette: List<FloatArray>, aspect: Float, private val dim: Float, night: Boolean) {
    private val w = 32
    private val h = (w * aspect).roundToInt().coerceIn(16, 96)
    val bitmap: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val px = IntArray(w * h)
    private val rowWarp = FloatArray(h)
    private val colWarp = FloatArray(w)
    private var at = Float.NaN
    private var atEnergy = -1f

    // Colours: the cover's (moody: nothing glaring), over its darkest one made darker.
    private val blobs: Array<FloatArray> = Array(5) { i ->
        val c = palette[i]
        val l = if (night) c[0] * 0.42f else c[0].coerceIn(0.2f, 0.8f)
        floatArrayOf(l, c[1], c[2])
    }
    private val base: FloatArray = palette.minBy { it[0] }.let {
        floatArrayOf((it[0] * if (night) 0.3f else 0.6f).coerceIn(0.06f, 0.35f), it[1] * 0.8f, it[2] * 0.8f)
    }
    private val radius = floatArrayOf(0.55f, 0.42f, 0.36f, 0.30f, 0.24f)
    private val cx = FloatArray(5)
    private val cy = FloatArray(5)
    private val mul = (1f - dim).pow(2.2f)  // dim, in linear light

    fun render(t: Float, energy: Float) {
        if (t == at && abs(energy - atEnergy) < 0.01f) return
        at = t; atEnergy = energy
        // Where each blob is (centred units, screen height = 1): slow drifts
        // of a minute or two, never in step with each other.
        cx[0] = 0.25f * sin(t * 0.042f); cy[0] = 0.30f * cos(t * 0.034f)
        cx[1] = 0.35f * sin(t * 0.058f + 1.7f); cy[1] = 0.35f * cos(t * 0.046f + 0.4f)
        cx[2] = 0.30f * sin(t * 0.038f + 3.1f); cy[2] = 0.40f * cos(t * 0.062f + 2.2f)
        cx[3] = 0.40f * sin(t * 0.074f + 4.4f); cy[3] = 0.30f * cos(t * 0.054f + 5.1f)
        cx[4] = 0.30f * sin(t * 0.050f + 0.9f); cy[4] = 0.35f * cos(t * 0.082f + 3.7f)
        val swell = 1f + 0.12f * energy  // a new line: the colours breathe out a little
        val inv = FloatArray(5) { 1f / (radius[it] * radius[it] * swell * swell) }
        // A slow warp, so the blobs are organic shapes, not circles (rows and
        // columns each get one offset, so it costs nothing per pixel).
        for (y in 0 until h) rowWarp[y] = 0.06f * sin(((y + 0.5f) - h / 2f) / h * 2.7f + t * 0.09f)
        for (x in 0 until w) colWarp[x] = 0.06f * cos(((x + 0.5f) - w / 2f) / h * 2.3f - t * 0.07f)
        val lift = 0.025f * energy
        var k = 0
        for (y in 0 until h) {
            val uy0 = ((y + 0.5f) - h / 2f) / h
            for (x in 0 until w) {
                val ux = ((x + 0.5f) - w / 2f) / h + rowWarp[y]
                val uy = uy0 + colWarp[x]
                var wsum = 0.08f
                var l = base[0] * 0.08f
                var a = base[1] * 0.08f
                var b = base[2] * 0.08f
                for (i in 0 until 5) {
                    val dx = ux - cx[i]
                    val dy = uy - cy[i]
                    val wt = exp(-(dx * dx + dy * dy) * inv[i])
                    val c = blobs[i]
                    wsum += wt; l += c[0] * wt; a += c[1] * wt; b += c[2] * wt
                }
                px[k++] = toArgb(l / wsum + lift, a / wsum, b / wsum, mul)
            }
        }
        bitmap.setPixels(px, 0, w, 0, 0, w, h)
    }

    companion object {
        fun lab(argb: Int): FloatArray {
            val c = ColorMath.toLch(argb)
            val rad = Math.toRadians(c.h.toDouble())
            return floatArrayOf(c.l, c.c * cos(rad).toFloat(), c.c * sin(rad).toFloat())
        }

        /** OKLab to an opaque colour, scaled by `mul` in linear light. */
        fun toArgb(l0: Float, a: Float, b: Float, mul: Float): Int {
            val l1 = l0 + 0.3963377774f * a + 0.2158037573f * b
            val m1 = l0 - 0.1055613458f * a - 0.0638541728f * b
            val s1 = l0 - 0.0894841775f * a - 1.2914855480f * b
            val l = l1 * l1 * l1
            val m = m1 * m1 * m1
            val s = s1 * s1 * s1
            val r = (4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s) * mul
            val g = (-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s) * mul
            val bl = (-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s) * mul
            return (0xFF shl 24) or (gamma(r) shl 16) or (gamma(g) shl 8) or gamma(bl)
        }

        // Linear light to sRGB, by table (thousands of pixels a frame).
        private val GAMMA = IntArray(4097) { i ->
            val c = i / 4096f
            val v = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
            (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
        private fun gamma(c: Float) = GAMMA[(c.coerceIn(0f, 1f) * 4096f).toInt()]
    }
}

/**
 * Out-of-focus lights drifting past at three depths, in the cover's colours,
 * added on top of the (night) colour field. A few dozen small sprites: cheap.
 */
private class CityLights(palette: List<FloatArray>, seed: Int) {
    private class Light(val depth: Int, val x: Float, val y: Float, val size: Float, val speed: Float, val phase: Float, val paint: Paint)

    private val lights: List<Light> = run {
        val rnd = Random(seed)
        List(30) {
            val depth = when { it < 12 -> 0; it < 22 -> 1; else -> 2 }
            val c = palette[rnd.nextInt(palette.size)]
            // Lights are bright: lift the colour, keep its hue.
            val argb = ColorField.toArgb(max(c[0], 0.74f), c[1] * 1.3f, c[2] * 1.3f, 1f)
            val alpha = floatArrayOf(0.5f, 0.38f, 0.26f)[depth] * (0.7f + 0.3f * rnd.nextFloat())
            Light(
                depth, rnd.nextFloat() * 1.3f, 0.12f + rnd.nextFloat() * 0.82f,
                floatArrayOf(0.035f, 0.07f, 0.12f)[depth] * (0.75f + 0.5f * rnd.nextFloat()),
                (0.0025f + rnd.nextFloat() * 0.002f) * (depth + 1) * (if (rnd.nextBoolean()) 1f else -1f),
                rnd.nextFloat() * 6.28f,
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(argb, PorterDuff.Mode.MULTIPLY)
                    blendMode = BlendMode.PLUS
                    this.alpha = (alpha * 255).roundToInt()
                },
            )
        }
    }
    private val rect = RectF()

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float, tiltX: Float, tiltY: Float) {
        for (l in lights) {
            // Drifting sideways, wrapping round; nearer ones faster, and shifted more by the tilt.
            val x = (((l.x + t * l.speed) % 1.3f) + 1.3f) % 1.3f - 0.15f
            val shift = (l.depth - 1) * 0.008f
            val cx = (x - tiltX * shift) * w
            val cy = (l.y + 0.004f * sin(t * 0.4f + l.phase) - tiltY * shift) * h
            val r = l.size * w
            val base = l.paint.alpha
            l.paint.alpha = (base * (0.82f + 0.18f * sin(t * 0.7f + l.phase))).roundToInt()
            rect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawBitmap(BOKEH, null, rect, l.paint)
            l.paint.alpha = base
        }
    }

    private companion object {
        /** One soft disc with a brighter rim, like a lens's out-of-focus light. White: tinted per light. */
        val BOKEH: Bitmap by lazy {
            val n = 64
            val px = IntArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                val dx = (x + 0.5f - n / 2f) / (n / 2f - 1f)
                val dy = (y + 0.5f - n / 2f) / (n / 2f - 1f)
                val d = sqrt(dx * dx + dy * dy)
                val body = smoothstep(1f, 0.86f, d)
                val rim = smoothstep(0.55f, 0.95f, d) * body
                val a = (body * (0.55f + 0.45f * rim) * 255f).roundToInt().coerceIn(0, 255)
                px[y * n + x] = (a shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        }
    }
}
