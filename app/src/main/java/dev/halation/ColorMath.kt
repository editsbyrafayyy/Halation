package dev.halation

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Colour maths in OKLCH: lightness (0..1), chroma (colourfulness, 0..~0.37)
 * and hue (degrees). Unlike HSV, equal steps look equal to the eye, so
 * "same hue, lighter" really looks like the same colour, lighter.
 * Plain Kotlin on ARGB ints (no Android), so it's unit-tested.
 */
object ColorMath {
    class Lch(val l: Float, val c: Float, val h: Float)

    fun toLch(argb: Int): Lch {
        val r = lin(((argb shr 16) and 0xFF) / 255f)
        val g = lin(((argb shr 8) and 0xFF) / 255f)
        val b = lin((argb and 0xFF) / 255f)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        val bigL = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
        val a = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
        val bb = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
        var h = Math.toDegrees(atan2(bb, a).toDouble()).toFloat()
        if (h < 0f) h += 360f
        return Lch(bigL, hypot(a, bb), h)
    }

    /** Back to ARGB. Too colourful to show on a screen? Chroma is lowered until it fits. */
    fun fromLch(l: Float, c: Float, h: Float): Int {
        var chroma = c
        repeat(24) {
            val rgb = rgbOf(l, chroma, h)
            if (rgb.all { it in -0.001f..1.001f } || chroma < 0.002f) return pack(rgb)
            chroma *= 0.88f
        }
        return pack(rgbOf(l, 0f, h))
    }

    /**
     * Picks a cover's signature colour from (colour, how many pixels) pairs,
     * the way Material You scores wallpaper colours: favour colourful hues,
     * weighted by how much of the image shares that hue (counting neighbours
     * within 15°), and skip near-greys and tiny specks. Null if all grey.
     */
    fun signature(colors: List<Pair<Int, Int>>): Int? {
        val total = colors.sumOf { it.second }.toFloat()
        if (total <= 0f) return null
        val lch = colors.map { toLch(it.first) to it.second / total }
        // How much of the image is near each hue.
        val hueShare = FloatArray(360)
        for ((c, share) in lch) hueShare[c.h.roundToInt() % 360] += share
        fun nearShare(h: Float): Float {
            var sum = 0f
            val center = h.roundToInt()
            for (d in -15..15) sum += hueShare[((center + d) % 360 + 360) % 360]
            return sum
        }
        return colors.indices
            .filter { lch[it].first.c >= MIN_CHROMA && lch[it].second >= 0.01f }
            .maxByOrNull { i ->
                val (c, _) = lch[i]
                // Material's weights, with chroma on its scale (OKLCH × 300 ≈ HCT chroma).
                val chroma = c.c * 300f
                val chromaScore = (chroma - 48f) * if (chroma < 48f) 0.1f else 0.3f
                nearShare(c.h) * 100f * 0.7f + chromaScore
            }
            ?.let { colors[it].first }
    }

    /** Below this, a colour counts as grey. */
    private const val MIN_CHROMA = 0.025f

    fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun rgbOf(l: Float, c: Float, h: Float): FloatArray {
        val rad = Math.toRadians(h.toDouble())
        val a = c * cos(rad).toFloat()
        val b = c * sin(rad).toFloat()
        val l1 = (l + 0.3963377774f * a + 0.2158037573f * b).pow(3)
        val m1 = (l - 0.1055613458f * a - 0.0638541728f * b).pow(3)
        val s1 = (l - 0.0894841775f * a - 1.2914855480f * b).pow(3)
        return floatArrayOf(
            gam(4.0767416621f * l1 - 3.3077115913f * m1 + 0.2309699292f * s1),
            gam(-1.2684380046f * l1 + 2.6097574011f * m1 - 0.3413193965f * s1),
            gam(-0.0041960863f * l1 - 0.7034186147f * m1 + 1.7076147010f * s1),
        )
    }

    private fun pack(rgb: FloatArray): Int {
        fun ch(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (ch(rgb[0]) shl 16) or (ch(rgb[1]) shl 8) or ch(rgb[2])
    }

    private fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    private fun gam(c: Float) =
        if (c <= 0.0031308f) c * 12.92f else 1.055f * abs(c).pow(1f / 2.4f) * (if (c < 0) -1f else 1f) - 0.055f
}
