package dev.halation

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.palette.graphics.Palette
import android.graphics.Color as AColor

/**
 * The colours a cover gives the scene.
 *
 * @property halo glow around the lyric and bloom tint: the cover's most vivid colour,
 *                pushed to full brightness.
 * @property tint overall grade: the cover's dark, muted tone (used as a multiplier).
 * @property ice  frost milkiness: pale blue-white leaning toward the cover's light tone.
 */
class Grade(val halo: Color, val tint: Color, val ice: Color) {
    companion object {
        fun of(cover: Bitmap): Grade {
            val p = Palette.from(cover).maximumColorCount(16).generate()

            val vivid = p.getVibrantColor(p.getLightVibrantColor(p.getDominantColor(0xFFFF5A36.toInt())))
            val hsv = FloatArray(3).also { AColor.colorToHSV(vivid, it) }
            hsv[1] = maxOf(hsv[1], 0.6f)
            hsv[2] = 1f
            val halo = Color(AColor.HSVToColor(hsv))

            val tint = Color(p.getDarkMutedColor(p.getDarkVibrantColor(p.getDominantColor(0xFF2A3A70.toInt()))))
            val ice = lerp(Color(0xFFCCDBF2), Color(p.getLightMutedColor(0xFFCCDBF2.toInt())), 0.35f)
            return Grade(halo, tint, ice)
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
