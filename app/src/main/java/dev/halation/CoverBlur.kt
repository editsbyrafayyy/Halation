package dev.halation

import android.graphics.Bitmap

/**
 * Makes the heavily blurred ("haze") version of the scene behind the glass.
 *
 * Shrinks the image to a tiny size, then box-blurs it three times (which
 * approximates a smooth Gaussian blur). Shrinking first makes it very cheap.
 * The GPU later stretches it back up smoothly.
 *
 * Run once per song, never per frame.
 */
object CoverBlur {

    fun blur(src: Bitmap, width: Int = 96, radius: Int = 6, passes: Int = 3): Bitmap {
        val height = (width * src.height / src.width).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, width, height, true)

        val px = IntArray(width * height)
        small.getPixels(px, 0, width, 0, 0, width, height)
        val tmp = IntArray(px.size)

        repeat(passes) {
            // horizontal: one line per row, pixels 1 apart
            boxPass(px, tmp, lines = height, length = width, step = 1, lineStep = width, r = radius)
            // vertical: one line per column, pixels one row apart
            boxPass(tmp, px, lines = width, length = height, step = width, lineStep = 1, r = radius)
        }
        return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Each output pixel = average of the pixels within `r` of it along the line. */
    private fun boxPass(
        src: IntArray, dst: IntArray,
        lines: Int, length: Int, step: Int, lineStep: Int, r: Int,
    ) {
        for (line in 0 until lines) {
            val base = line * lineStep
            for (i in 0 until length) {
                var rs = 0; var gs = 0; var bs = 0
                for (k in -r..r) {
                    val c = src[base + (i + k).coerceIn(0, length - 1) * step]
                    rs += (c shr 16) and 0xFF
                    gs += (c shr 8) and 0xFF
                    bs += c and 0xFF
                }
                val n = 2 * r + 1
                dst[base + i * step] = (0xFF shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
            }
        }
    }
}
