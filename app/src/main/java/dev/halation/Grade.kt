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
 */
class Grade(val halo: Color, val tint: Color, val ice: Color, val text: Color) {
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
            return Grade(halo, tint, ice, text)
        }
    }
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
