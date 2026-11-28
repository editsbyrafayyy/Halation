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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.floor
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
 * pixel space; the shader places them with `lyricOrigin`. The layout is kept so
 * the word highlight can find where each character sits.
 */
class FrontLine(
    val bitmap: Bitmap,
    glow: Bitmap,
    shadow: Bitmap,
    val layout: StaticLayout?,
    val pad: Float,
    val textWidth: Float,
    val textHeight: Float,
) {
    val textShader = decal(bitmap, bitmap)
    val glowShader = decal(glow, bitmap)
    val shadowShader = decal(shadow, bitmap)

    /** Bottom edge of each of the first four rows, in bitmap pixels (huge = no such row). */
    val rowEdges = FloatArray(4) { r ->
        if (layout != null && r < layout.lineCount - 1) layout.getLineBottom(r) + pad else 1e5f
    }

    /**
     * Where the "sung so far" edge is for a fractional character offset:
     * (row, x in bitmap pixels). Row -1 = nothing sung yet, 99 = all sung.
     */
    fun sweepAt(char: Float): Pair<Float, Float> {
        val l = layout ?: return 99f to 0f
        if (char < 0f) return -1f to 0f
        if (char >= l.text.length) return 99f to 0f
        val c = floor(char).toInt()
        val row = l.getLineForOffset(c)
        val x0 = l.getPrimaryHorizontal(c)
        val x1 = if (c + 1 < l.getLineEnd(row)) l.getPrimaryHorizontal(c + 1) else l.getLineRight(row)
        return row.toFloat() to (x0 + (x1 - x0) * (char - c)) + pad
    }

    /**
     * The box around characters [start, end) (a word), in bitmap pixels:
     * centre x, centre y, half width, half height (a little padded).
     * Words that wrap use their first row.
     */
    fun wordBox(start: Int, end: Int, out: FloatArray) {
        val l = layout
        if (l == null || l.text.isEmpty()) { out.fill(0f); return }
        val s = start.coerceIn(0, l.text.length - 1)
        val row = l.getLineForOffset(s)
        val rowEnd = l.getLineEnd(row)
        val e = end.coerceIn(s + 1, rowEnd.coerceAtLeast(s + 1))
        val x0 = l.getPrimaryHorizontal(s)
        val x1 = if (e < rowEnd) l.getPrimaryHorizontal(e) else l.getLineRight(row)
        val top = l.getLineTop(row).toFloat()
        val bottom = l.getLineBottom(row).toFloat()
        out[0] = (x0 + x1) / 2f + pad
        out[1] = (top + bottom) / 2f + pad
        out[2] = abs(x1 - x0) / 2f + 14f
        out[3] = (bottom - top) / 2f + 10f
    }

    companion object {
        /** Stand-in while a line's real front is still being rendered. */
        val EMPTY by lazy {
            val b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            FrontLine(b, b, b, null, 0f, 1f, 1f)
        }
    }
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
 * `pos` is a continuous line counter: 2.0 = line 2 is current, 2.5 = halfway
 * to line 3. With `loop` (the idle demo) it keeps increasing and lines wrap
 * round, so 10.0 with 8 lines = line 2 again. Songs don't loop.
 * From `pos` we derive each line's distance `d` from the focus (negative =
 * above, already sung), and from `d` its size, fade, and whether it's on the glass.
 *
 * Each line has ONE layout, drawn at full size on the glass and scaled down
 * behind it, so a line growing into place never changes shape.
 *
 * Positions don't snap to their targets: each line follows on its own spring,
 * lines further below a little lazier, so a scroll ripples down the list.
 *
 * Images are rendered only near the current line: call prepare() off the main
 * thread, then keepOnly().
 */
class LyricSheet(
    private val texts: List<CharSequence>,
    private val width: Int,
    height: Int,
    private val typeface: Typeface,
    private val weight: Int,
    val loop: Boolean,
    /** Text size relative to the default (a setting). */
    private val sizeScale: Float = 1f,
    /** Where the current line's centre sits (height). */
    private val focusAt: Float = height * 0.45f,
    /** If set, a title card at line 0 hangs from here while it's in focus (under the poster). */
    private val cardTop: Float? = null,
    /** Lyrics flush left instead of centred (title cards stay centred). */
    private val leftAlign: Boolean = false,
    /** Where the column of lyrics starts (screen x); `width` is the column's width. Landscape puts it beside the cover. */
    private val x0: Float = 0f,
) {
    private val textWidth = (width * 0.84f).toInt()

    /** The middle of the lyrics column (screen x). */
    val centerX = x0 + width / 2f

    /** Where left-aligned lines start (screen x). */
    val left = x0 + (width - textWidth) / 2f

    /** Line `i` sits flush left (it pivots on its left edge as it grows and shrinks). */
    fun alignedLeft(i: Int) = leftAlign && !isCard(i)
    private val gap = width * 0.05f

    private val layouts = texts.map { layout(it, paint()) }  // main thread only
    val size = texts.size

    private val cardFocus = cardTop?.takeIf { texts.firstOrNull()?.let(::isTitleCard) == true }
        ?.let { it + layouts[0].height / 2f }

    /**
     * The focus: where the current line's centre sits at `pos`. A title card
     * at the start hangs under the poster; as the first lyric arrives the
     * focus glides down to where the lyrics sit.
     */
    fun focusY(pos: Float): Float {
        val c = cardFocus ?: return focusAt
        return lerp(c, focusAt, smoothstep(0f, 1f, pos))
    }

    /** True if the sheet is only a title card (no lyrics to show). */
    val cardOnly = size == 1 && texts.firstOrNull()?.let(::isTitleCard) == true

    private val fronts = ConcurrentHashMap<Int, FrontLine>()
    private val behinds = ConcurrentHashMap<Int, Bitmap>()   // alpha-only text images
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFFFFFFFF.toInt() }

    // Spring state and per-frame scratch arrays (reused: no allocation per frame).
    private val ys = FloatArray(size) { Float.NaN }
    private val vs = FloatArray(size)
    private val ds = FloatArray(size)
    private val targets = FloatArray(size)
    private val order = IntArray(size) { it }

    private fun paint() = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        fontVariationSettings = "'wght' $weight"  // Unbounded is variable: 200..900
        textSize = width * 0.118f * sizeScale
        letterSpacing = -0.02f
        color = 0xFFFFFFFF.toInt()
    }

    /**
     * Lays out one line. A title card's title shrinks until it fits in two
     * rows, so a long title never grows into a tall block.
     */
    private fun layout(text: CharSequence, paint: TextPaint): StaticLayout {
        var l = build(text, paint)
        val span = (text as? Spanned)?.getSpans(0, text.length, TitleSize::class.java)?.firstOrNull() ?: return l
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        var scale = span.scale
        while (end > start && l.getLineForOffset(end - 1) > 1 && scale > 0.42f) {
            scale *= 0.9f
            val copy = SpannableStringBuilder(text)
            copy.removeSpan(span)
            copy.setSpan(TitleSize(scale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            l = build(copy, paint)
        }
        return l
    }

    private fun build(text: CharSequence, paint: TextPaint) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(if (leftAlign && !isTitleCard(text)) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
            // Balanced: lines of similar length, no single word left alone.
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(false)
            .build()

    /** True if line `i` is a title card (shown flat on the glass, never as a lyric). */
    fun isCard(i: Int) = texts.getOrNull(i)?.let(::isTitleCard) == true

    // ---- Images near the current line ----

    /** The on-glass version of line `i`, if it has been prepared. */
    fun frontOrNull(i: Int): FrontLine? = fronts[i]

    private fun wrapIndex(i: Int) = if (loop) ((i % size) + size) % size else i

    /** Renders line `i`'s behind-glass image, and on-glass version if `front`. Slow: call off the main thread. */
    fun prepare(i: Int, front: Boolean) {
        val k = wrapIndex(i)
        if (k !in 0 until size) return
        // Fresh paint + layout: the main thread may be drawing the shared ones.
        if (front && !fronts.containsKey(k)) fronts[k] = renderFront(layout(texts[k], paint()))
        if (!behinds.containsKey(k)) behinds[k] = renderBehind(layout(texts[k], paint()))
    }

    /** Frees images of lines outside these ranges. */
    fun keepOnly(frontRange: IntRange, behindRange: IntRange) {
        val keepFront = frontRange.map(::wrapIndex).toSet()
        val keepBehind = behindRange.map(::wrapIndex).toSet()
        fronts.keys.retainAll(keepFront)
        behinds.keys.retainAll(keepBehind)
    }

    private fun renderFront(layout: StaticLayout): FrontLine {
        val pad = (width * 0.12f).roundToInt()  // room for the glow around the text
        val bmp = Bitmap.createBitmap(layout.width + 2 * pad, layout.height + 2 * pad, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { translate(pad.toFloat(), pad.toFloat()); layout.draw(this) }
        val glow = CoverBlur.blur(bmp, width = bmp.width / 5, radius = 4)
        val shadow = CoverBlur.blur(bmp, width = bmp.width / 3, radius = 2)
        val widest = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        // Upload to the GPU now (we're off the main thread), not on the first frame that shows it.
        bmp.prepareToDraw(); glow.prepareToDraw(); shadow.prepareToDraw()
        return FrontLine(bmp, glow, shadow, layout, pad.toFloat(), widest, layout.height.toFloat())
    }

    /**
     * Behind-glass lines are drawn from a pre-rendered alpha image, not as text:
     * they change size every frame while moving, and drawing text at a new size
     * means re-rasterising every letter. Scaling an image is free on the GPU.
     */
    private fun renderBehind(layout: StaticLayout): Bitmap =
        Bitmap.createBitmap(layout.width, layout.height.coerceAtLeast(1), Bitmap.Config.ALPHA_8)
            .also {
                layout.draw(Canvas(it))
                // Smaller pre-shrunk copies, so the text doesn't shimmer as it scales down.
                it.setHasMipMap(true)
                it.prepareToDraw()
            }

    // ---- Motion ----

    /** Distance of line `i` from the focus (when looping, wrapped into -size/2 ..< size/2). */
    fun distance(pos: Float, i: Int): Float {
        if (!loop) return i - pos
        var d = (i - pos) % size
        if (d < -size / 2f) d += size
        if (d >= size / 2f) d -= size
        return d
    }

    /** The line that is (or is becoming) the one on the glass. */
    fun frontIndex(pos: Float) =
        if (loop) wrapIndex(pos.roundToInt()) else pos.roundToInt().coerceIn(0, size - 1)

    /**
     * 1 = fully on the glass, 0 = fully behind it. Between two lines the old
     * one's share falls as the new one's rises (they always add up to 1), so
     * one line's dome and glow hand over to the next without a gap.
     */
    fun frontness(d: Float) = smoothstep(0.85f, 0.15f, abs(d))

    /**
     * The two lines that can be on the glass at `pos`: the one at or just before
     * it, and the next (-1 if there is none).
     */
    fun glassLines(pos: Float, out: IntArray) {
        val a = floor(pos).toInt()
        if (loop) {
            out[0] = wrapIndex(a); out[1] = wrapIndex(a + 1)
        } else {
            out[0] = a.coerceIn(0, size - 1)
            out[1] = if (a + 1 in 0 until size && a + 1 != out[0]) a + 1 else -1
        }
    }

    /** 0 = next to the focus, 1 = far away. */
    private fun depth(d: Float) = ((abs(d) - 1f) / 2.5f).coerceIn(0f, 1f)

    /** Size relative to full: 1 at the focus, 0.63 one line away, smaller further out. */
    fun scale(d: Float) = lerp(1f, 0.63f, smoothstep(0f, 1f, abs(d))) * lerp(1f, 0.85f, depth(d))

    /** Fills `targets`: where each line's centre should be at `pos`, stacked by size, focus at focusY. */
    private fun computeTargets(pos: Float) {
        for (i in 0 until size) ds[i] = distance(pos, i)
        if (loop) {  // sort lines top-to-bottom (insertion sort: tiny list, no allocation)
            for (j in 1 until size) {
                val v = order[j]
                var k = j - 1
                while (k >= 0 && ds[order[k]] > ds[v]) { order[k + 1] = order[k]; k-- }
                order[k + 1] = v
            }
        }
        var y = 0f
        var a = -1
        var b = -1
        for (n in 0 until size) {
            val i = order[n]
            val s = scale(ds[i])
            val h = layouts[i].height * s
            targets[i] = y + h / 2f
            y += h + gap * s
            if (ds[i] <= 0f) a = i else if (b < 0) b = i
        }
        // The focus lies between the last line above it and the first below it.
        val f = when {
            a < 0 -> targets[b]
            b < 0 -> targets[a]
            else -> lerp(targets[a], targets[b], -ds[a] / (ds[b] - ds[a]))
        }
        val fy = focusY(pos)
        for (i in 0 until size) targets[i] += fy - f
    }

    /** Advances the springs by `dt` seconds. Returns true while anything is still moving. */
    fun step(pos: Float, dt: Float): Boolean {
        computeTargets(pos)
        var moving = false
        for (i in 0 until size) {
            val far = abs(targets[i] - ys[i]) > layouts[i].height * 2f
            if (ys[i].isNaN() || far) {  // first frame, or wrapped round the loop (invisible)
                ys[i] = targets[i]; vs[i] = 0f; moving = true; continue
            }
            val d = ds[i]
            // Critically damped spring; lines below the focus a bit lazier.
            val w = if (d > 0f) 14f / (1f + 0.35f * d) else 14f / (1f + 0.15f * -d)
            vs[i] += (w * w * (targets[i] - ys[i]) - 2f * w * vs[i]) * dt
            ys[i] += vs[i] * dt
            if (abs(targets[i] - ys[i]) > 0.25f || abs(vs[i]) > 0.25f) moving = true
        }
        return moving
    }

    /** Height of line `i` at full size, in pixels. */
    fun lineHeight(i: Int) = layouts[i].height

    /** Current (sprung) centre of line `i`. */
    fun centerY(i: Int) = if (ys[i].isNaN()) focusAt else ys[i]

    /** Bottom edge of line `i` (at its current position and full size). */
    fun bottomOf(i: Int) = centerY(i) + layouts[i].height / 2f

    /**
     * The line drawn at screen height `y`, or -1 if none (or it's too faint to
     * count as visible).
     */
    fun lineAt(pos: Float, y: Float): Int {
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in 0 until size) {
            val d = distance(pos, i)
            if (abs(d) > 3f) continue
            val reach = layouts[i].height * scale(d) / 2f + gap / 2f
            val dist = abs(centerY(i) - y)
            if (dist <= reach && dist < bestDist) { best = i; bestDist = dist }
        }
        return best
    }

    /**
     * Draws every line that is behind the glass: further away = smaller, dimmer.
     * `ink` is their colour (white, or dark on a bright cover). `fade`, `dy` and
     * `zoom` move the whole sheet (song transitions, pinch-to-resize preview).
     */
    fun drawBehind(canvas: Canvas, pos: Float, ink: (Float) -> Int, fade: Float = 1f, dy: Float = 0f, zoom: Float = 1f) {
        if (fade <= 0.005f) return
        val pivot = focusY(pos)
        for (i in 0 until size) {
            val d = distance(pos, i)
            val alpha = lerp(0.85f, 0.15f, depth(d)) *
                (1f - frontness(d)) *
                (1f - smoothstep(3f, 3.6f, abs(d))) * fade  // fade out before the edge / loop seam
            if (alpha < 0.01f) continue
            val layout = layouts[i]
            val s = scale(d) * zoom
            val y = pivot + (centerY(i) - pivot) * zoom + dy
            canvas.save()
            if (alignedLeft(i)) {
                canvas.translate(left, y)
                canvas.scale(s, s)
                canvas.translate(0f, -layout.height / 2f)
            } else {
                canvas.translate(centerX, y)
                canvas.scale(s, s)
                canvas.translate(-layout.width / 2f, -layout.height / 2f)
            }
            val img = behinds[i]
            val color = ink(y)
            if (img != null) {
                maskPaint.color = color
                maskPaint.alpha = (alpha * 255).roundToInt()
                canvas.drawBitmap(img, 0f, 0f, maskPaint)
            } else {  // not rendered yet: draw the text directly this once
                layout.paint.color = color
                layout.paint.alpha = (alpha * 255).roundToInt()
                layout.draw(canvas)
            }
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

/**
 * Word-by-word timing for one line, estimated when LRCLIB has no exact word
 * timing: the line's time is shared out by word length.
 */
fun estimateWords(text: String, startMs: Long, nextMs: Long?): List<Word> {
    val spans = Regex("""\S+""").findAll(text).map { it.range.first to it.range.last + 1 }.toList()
    if (spans.isEmpty()) return emptyList()
    val chars = spans.sumOf { it.second - it.first }.coerceAtLeast(1)
    // Lines usually finish before the next starts; cap long gaps (instrumental breaks).
    val budget = ((nextMs ?: (startMs + 4000)) - startMs).coerceAtLeast(400)
        .coerceAtMost(chars * 90L + 800) * 9 / 10
    var t = startMs
    return spans.map { (a, b) ->
        Word(a, b, t).also { t += budget * (b - a) / chars }
    }
}

/**
 * The fractional character offset sung so far at `ms`: -1 before the first word,
 * the line length once it's done. Within a word it fills gradually.
 */
fun sungChars(words: List<Word>, endMs: Long?, lineLength: Int, ms: Long): Float {
    if (words.isEmpty()) return lineLength.toFloat()
    if (ms < words[0].ms) return -1f
    var k = words.size - 1
    while (k > 0 && words[k].ms > ms) k--
    val w = words[k]
    val wordEnd = if (k + 1 < words.size) words[k + 1].ms
        else endMs ?: (w.ms + 120L * (w.end - w.start) + 200)
    if (k == words.size - 1 && ms >= wordEnd) return lineLength.toFloat()
    val f = ((ms - w.ms).toFloat() / (wordEnd - w.ms).coerceAtLeast(1)).coerceIn(0f, 1f)
    return w.start + f * (w.end - w.start)
}

/** What the "waiting" line looks like: three dots that fill up as the next line nears. */
const val GAP_DOTS = "• • •"

/**
 * Timed lines ready to show, including the intro card and gap dots.
 * `hasIntro`: line 0 is the song title, to be shown as a title card.
 */
class Timeline(
    val lines: List<String>,
    val times: List<Long>,
    val words: List<List<Word>>,
    val ends: List<Long?>,
    val hasIntro: Boolean = false,
)

/**
 * Turns synced lyrics into what's shown on screen:
 *  - the song title as an intro card while the first line is a while off,
 *  - three dots filling up during long instrumental gaps, so the last sung
 *    line doesn't just hang there,
 *  - word timing for every line (exact where LRCLIB has it, else estimated).
 */
fun buildTimeline(title: String, l: SyncedLyrics): Timeline {
    val lines = ArrayList<String>()
    val times = ArrayList<Long>()
    val words = ArrayList<List<Word>>()
    val ends = ArrayList<Long?>()
    fun add(text: String, at: Long, w: List<Word>, end: Long?) {
        lines += text; times += at; words += w; ends += end
    }
    fun dots(from: Long, to: Long) {
        val span = to - from
        add(GAP_DOTS, from, List(3) { Word(it * 2, it * 2 + 1, from + span * it / 3) }, to)
    }

    val first = l.times.firstOrNull() ?: return Timeline(lines, times, words, ends)
    val intro = first >= INTRO_MIN_MS
    if (intro) {
        add(title.ifBlank { "♪" }, 0, emptyList(), null)
        if (first >= INTRO_MIN_MS + GAP_MIN_MS) dots(first - GAP_MIN_MS, first)
    }
    for (i in l.lines.indices) {
        val start = l.times[i]
        val next = l.times.getOrNull(i + 1)
        add(l.lines[i], start, l.words[i] ?: estimateWords(l.lines[i], start, next), l.ends[i])
        if (next != null) {
            // When the line ends: known, or a generous guess (singers hold notes).
            val end = l.ends[i] ?: (start + l.lines[i].length * 150L + 1500)
            if (next - end >= GAP_MIN_MS) dots(end + 1000, next)
        }
    }
    return Timeline(lines, times, words, ends, intro)
}

private const val INTRO_MIN_MS = 2500L  // first line later than this: show the title first
private const val GAP_MIN_MS = 5000L    // silence at least this long: show the dots

/**
 * The title card shown when a song starts, like an opening credit:
 *
 *        Song Title          (large)
 *          ─────             (a short hairline)
 *       A R T I S T          (small, widely spaced capitals)
 *          Album             (smaller, dimmer)
 *
 * Laid out and rendered like any other lyric line, so it sits on the glass with
 * the same dome and glow. Sizes are relative to the lyric size.
 */
fun titleCard(title: String, artist: String, album: String): CharSequence {
    val sb = SpannableStringBuilder()
    fun add(text: String, vararg spans: Any) {
        val start = sb.length
        sb.append(text)
        for (span in spans) sb.setSpan(span, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    add(title.ifBlank { "♪" }, TitleSize(0.8f))
    val showAlbum = album.isNotBlank() && !album.equals(title, ignoreCase = true)
    if (artist.isNotBlank() || showAlbum) {
        add("\n")
        add(" ", RelativeSizeSpan(0.28f))  // a little air between title and credit
        add("\n")
        if (artist.isNotBlank()) add(artist.uppercase(), Caption(size = 0.24f, spacing = 0.3f, weight = 500, alpha = 0.9f))
        if (artist.isNotBlank() && showAlbum) add("   ·   ", Caption(size = 0.24f, spacing = 0f, weight = 500, alpha = 0.45f))
        if (showAlbum) add(album.uppercase(), Caption(size = 0.24f, spacing = 0.3f, weight = 400, alpha = 0.55f))
    }
    return sb
}

/** True for a song's title card (its title carries a TitleSize span). */
fun isTitleCard(text: CharSequence) =
    text is Spanned && text.getSpans(0, text.length, TitleSize::class.java).isNotEmpty()

/** A title card's title size (relative); the layout may shrink it to fit two rows. */
class TitleSize(val scale: Float) : MetricAffectingSpan() {
    override fun updateMeasureState(tp: TextPaint) { tp.textSize *= scale }
    override fun updateDrawState(tp: TextPaint) { tp.textSize *= scale }
}

/** Small text in its own size, spacing, weight and opacity (Unbounded is variable). */
private class Caption(
    private val size: Float,
    private val spacing: Float,
    private val weight: Int,
    private val alpha: Float,
) : MetricAffectingSpan() {
    override fun updateMeasureState(tp: TextPaint) = apply(tp)
    override fun updateDrawState(tp: TextPaint) {
        apply(tp)
        tp.alpha = (tp.alpha * alpha).roundToInt()
    }
    private fun apply(tp: TextPaint) {
        tp.textSize *= size
        tp.letterSpacing = spacing
        tp.fontVariationSettings = "'wght' $weight"
    }
}
