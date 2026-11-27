package dev.halation

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.abs
import kotlin.math.roundToInt

// Original placeholder lines (not from any real song).
val PLACEHOLDER_LYRICS = listOf(
    "the streetlights melt to watercolor",
    "silver light on the window",
    "every drop remembers you",
    "and the city hums your name into the rain",
    "we were never meant to stay dry",
    "so leave the night wide open",
    "let it pour",
    "let it pour on us",
)

/**
 * The current line as it appears ON the glass: a padded bitmap plus two blurred
 * masks (wide glow, tight shadow). All three are shaders in the bitmap's own
 * pixel space; the shader places them with `lyricOrigin`.
 */
class FrontLine(val bitmap: Bitmap, glow: Bitmap, shadow: Bitmap, val textWidth: Float, val textHeight: Float) {
    val textShader = decal(bitmap, bitmap)
    val glowShader = decal(glow, bitmap)
    val shadowShader = decal(shadow, bitmap)
}

/** A shader for `src`, stretched to `target`'s size, transparent outside it. */
private fun decal(src: Bitmap, target: Bitmap) =
    BitmapShader(src, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply {
        setLocalMatrix(Matrix().apply {
            setScale(target.width / src.width.toFloat(), target.height / src.height.toFloat())
        })
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

/**
 * Lays out the lyric lines for one screen size and moves them.
 *
 * `pos` is a continuous, ever-increasing line counter: 2.0 = line 2 is current,
 * 2.5 = halfway to line 3. Lines loop, so 10.0 with 8 lines = line 2 again.
 * From `pos` we derive each line's distance `d` from the focus (negative =
 * above, already sung), and from `d` its size, fade, and whether it's on the glass.
 *
 * Each line has ONE layout, drawn at full size on the glass and scaled down
 * behind it, so a line growing into place never changes shape.
 *
 * Positions don't snap to their targets: each line follows on its own spring,
 * lines further below a little lazier, so a scroll ripples down the list.
 *
 * Heavy (renders every front line up front): build it off the main thread.
 */
class LyricSheet(texts: List<String>, private val width: Int, height: Int, typeface: Typeface) {
    private val textWidth = (width * 0.84f).toInt()
    private val gap = width * 0.05f

    /** The focus: where the current line's centre sits. */
    val focusY = height * 0.45f

    private val paints = texts.map { paint(typeface) }
    private val layouts = texts.mapIndexed { i, t -> layout(t, paints[i]) }
    val front = layouts.map(::renderFront)
    val size = texts.size

    // Spring state: displayed centre y and velocity per line.
    private val ys = FloatArray(size) { Float.NaN }
    private val vs = FloatArray(size)

    private fun paint(typeface: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        fontVariationSettings = "'wght' 800"  // Unbounded is variable: 200..900
        textSize = width * 0.118f
        letterSpacing = -0.02f
        color = 0xFFFFFFFF.toInt()
    }

    private fun layout(text: String, paint: TextPaint) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            // Balanced: lines of similar length, no single word left alone.
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(false)
            .build()

    private fun renderFront(layout: StaticLayout): FrontLine {
        val pad = (width * 0.12f).roundToInt()  // room for the glow around the text
        val bmp = Bitmap.createBitmap(layout.width + 2 * pad, layout.height + 2 * pad, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { translate(pad.toFloat(), pad.toFloat()); layout.draw(this) }
        val glow = CoverBlur.blur(bmp, width = bmp.width / 5, radius = 4)
        val shadow = CoverBlur.blur(bmp, width = bmp.width / 3, radius = 2)
        val widest = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        return FrontLine(bmp, glow, shadow, widest, layout.height.toFloat())
    }

    /** Distance of line `i` from the focus, wrapped into -size/2 ..< size/2. */
    fun distance(pos: Float, i: Int): Float {
        var d = (i - pos) % size
        if (d < -size / 2f) d += size
        if (d >= size / 2f) d -= size
        return d
    }

    /** The line that is (or is becoming) the one on the glass. */
    fun frontIndex(pos: Float) = ((pos.roundToInt() % size) + size) % size

    /**
     * 1 = fully on the glass, 0 = fully behind it. The old line sinks before the
     * new one rises: a short beat with everything in the frost, like a focus pull.
     */
    fun frontness(d: Float) = smoothstep(0.5f, 0.1f, abs(d))

    /** 0 = next to the focus, 1 = far away. */
    private fun depth(d: Float) = ((abs(d) - 1f) / 2.5f).coerceIn(0f, 1f)

    /** Size relative to full: 1 at the focus, 0.63 one line away, smaller further out. */
    fun scale(d: Float) = lerp(1f, 0.63f, smoothstep(0f, 1f, abs(d))) * lerp(1f, 0.85f, depth(d))

    /** Where each line's centre should be at `pos`: stacked by size, focus at focusY. */
    private fun targets(pos: Float): FloatArray {
        val ds = FloatArray(size) { distance(pos, it) }
        val order = (0 until size).sortedBy { ds[it] }
        val centers = FloatArray(size)
        var y = 0f
        for (i in order) {
            val s = scale(ds[i])
            val h = layouts[i].height * s
            centers[i] = y + h / 2f
            y += h + gap * s
        }
        // The focus lies between the last line above it and the first below it.
        val a = order.last { ds[it] <= 0f }
        val b = order.firstOrNull { ds[it] > 0f } ?: a
        val f = if (a == b) centers[a] else lerp(centers[a], centers[b], -ds[a] / (ds[b] - ds[a]))
        for (i in 0 until size) centers[i] += focusY - f
        return centers
    }

    /** Advances the springs by `dt` seconds. Returns true while anything is still moving. */
    fun step(pos: Float, dt: Float): Boolean {
        val target = targets(pos)
        var moving = false
        for (i in 0 until size) {
            val far = abs(target[i] - ys[i]) > layouts[i].height * 2f
            if (ys[i].isNaN() || far) {  // first frame, or wrapped round the loop (invisible)
                ys[i] = target[i]; vs[i] = 0f; moving = true; continue
            }
            val d = distance(pos, i)
            // Critically damped spring; lines below the focus a bit lazier.
            val w = if (d > 0f) 14f / (1f + 0.35f * d) else 14f / (1f + 0.15f * -d)
            vs[i] += (w * w * (target[i] - ys[i]) - 2f * w * vs[i]) * dt
            ys[i] += vs[i] * dt
            if (abs(target[i] - ys[i]) > 0.25f || abs(vs[i]) > 0.25f) moving = true
        }
        return moving
    }

    /** Current (sprung) centre of line `i`. */
    fun centerY(i: Int) = if (ys[i].isNaN()) focusY else ys[i]

    /** Draws every line that is behind the glass: further away = smaller, dimmer. */
    fun drawBehind(canvas: Canvas, pos: Float) {
        for (i in 0 until size) {
            val d = distance(pos, i)
            val alpha = lerp(0.85f, 0.15f, depth(d)) *
                (1f - frontness(d)) *
                (1f - smoothstep(3f, 3.6f, abs(d)))  // fade out before looping round
            if (alpha < 0.01f) continue
            val layout = layouts[i]
            val s = scale(d)
            paints[i].alpha = (alpha * 255).roundToInt()
            canvas.save()
            canvas.translate(width / 2f, centerY(i))
            canvas.scale(s, s)
            canvas.translate(-layout.width / 2f, -layout.height / 2f)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 0 -> 1 with a small overshoot past 1 near the end: the dome "pops" as it swells. */
fun easeOutBack(x: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val u = x - 1f
    return 1f + c3 * u * u * u + c1 * u * u
}
