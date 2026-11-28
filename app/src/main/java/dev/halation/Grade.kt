package dev.halation

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.palette.graphics.Palette
import android.graphics.Color as AColor

/**
 * The colours a cover gives the scene.
 *
 * @property halo glow around the lyric and bloom tint: the cover's main tone
 *                (most common colour), softened so it sits with the cover, not against it.
 * @property text lyric colour: white, leaning slightly toward the cover's light tone.
 * @property tint overall grade: the cover's dark, muted tone (used as a multiplier).
 * @property ice  frost milkiness: pale blue-white leaning toward the cover's light tone.
 * @property ink  dark lyric colour for bright covers: the cover's deep tone, nearly black.
 * @property bright how light the middle of the cover is (where the lyrics sit), 0..1.
 */
class Grade(val halo: Color, val tint: Color, val ice: Color, val text: Color, val ink: Color, val bright: Float) {
    companion object {
        fun of(cover: Bitmap): Grade {
            // Palette reads pixels, which GPU-only ("hardware") bitmaps don't allow.
            val readable = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
            val p = Palette.from(readable).maximumColorCount(16).generate()

            // The cover's most common colour, unless it's near-grey (then its liveliest one).
            val dominant = p.dominantSwatch?.rgb ?: 0xFFFF5A36.toInt()
            val dHsv = FloatArray(3).also { AColor.colorToHSV(dominant, it) }
            val base = if (dHsv[1] < 0.15f) p.getVibrantColor(p.getMutedColor(dominant)) else dominant
            val hsv = FloatArray(3).also { AColor.colorToHSV(base, it) }
            hsv[1] = hsv[1].coerceIn(0.25f, 0.55f)  // tinted, never neon
            hsv[2] = 1f
            val halo = Color(AColor.HSVToColor(hsv))

            val light = Color(p.getLightVibrantColor(p.getLightMutedColor(0xFFFFFFFF.toInt())))
            val text = lerp(Color.White, light, 0.18f)

            val tint = Color(p.getDarkMutedColor(p.getDarkVibrantColor(p.getDominantColor(0xFF2A3A70.toInt()))))
            val ice = lerp(Color(0xFFCCDBF2), Color(p.getLightMutedColor(0xFFCCDBF2.toInt())), 0.35f)
            val deep = FloatArray(3).also {
                AColor.colorToHSV(p.getDarkVibrantColor(p.getDarkMutedColor(0xFF14161C.toInt())), it)
            }
            deep[1] = deep[1].coerceAtMost(0.6f)
            deep[2] = 0.16f
            val ink = Color(AColor.HSVToColor(deep))
            return Grade(halo, tint, ice, text, ink, centreBrightness(readable))
        }
    }
}

/** Average lightness of the middle band of the image (0 = black, 1 = white). */
private fun centreBrightness(src: Bitmap): Float {
    val small = Bitmap.createScaledBitmap(src, 16, 16, true)
    var sum = 0f
    var n = 0
    for (y in 4 until 12) for (x in 2 until 14) {
        val c = small.getPixel(x, y)
        sum += (0.2126f * AColor.red(c) + 0.7152f * AColor.green(c) + 0.0722f * AColor.blue(c)) / 255f
        n++
    }
    return sum / n
}

/** Turns a dark tone into a gentle per-channel multiplier averaging 1 (keeps brightness). */
fun tintMultiplier(c: Color): FloatArray {
    val mean = ((c.red + c.green + c.blue) / 3f).coerceAtLeast(0.05f)
    return floatArrayOf(
        (c.red / mean).coerceIn(0.6f, 1.5f),
        (c.green / mean).coerceIn(0.6f, 1.5f),
        (c.blue / mean).coerceIn(0.6f, 1.5f),
    )
}
