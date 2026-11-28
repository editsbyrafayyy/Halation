package dev.halation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.random.Random

/**
 * Made-up covers that are hard to read lyrics on, for checking readability
 * without hunting for songs. Shown in the demo (nothing playing) via settings.
 */
object TestCovers {
    val names = listOf("White", "Black", "Busy", "Split", "Yellow")

    fun make(index: Int, size: Int = 640): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = size.toFloat()
        when (index) {
            0 -> c.drawColor(0xFFF4F2EC.toInt())                  // almost white paper
            1 -> c.drawColor(0xFF070708.toInt())                  // almost black
            2 -> {                                                // lots of contrast everywhere
                val rnd = Random(3)
                c.drawColor(0xFF808080.toInt())
                repeat(260) {
                    p.color = (0xFF shl 24) or rnd.nextInt(0xFFFFFF)
                    val x = rnd.nextFloat() * s
                    val y = rnd.nextFloat() * s
                    val r = s * (0.01f + rnd.nextFloat() * 0.06f)
                    if (it % 3 == 0) c.drawRect(x, y, x + r * 3, y + r * 0.6f, p) else c.drawCircle(x, y, r, p)
                }
            }
            3 -> {                                                // half white, half black
                c.drawColor(0xFF0A0A0A.toInt())
                p.color = 0xFFF2F2F2.toInt()
                c.drawRect(0f, 0f, s / 2f, s, p)
            }
            else -> {                                             // bright saturated yellow fade
                p.shader = LinearGradient(0f, 0f, s, s, 0xFFFFE14D.toInt(), 0xFFFF9F1C.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, s, s, p)
            }
        }
        return bmp
    }
}
