package dev.halation

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import kotlin.math.floor
import kotlin.random.Random

/**
 * Noise the shader used to compute for every pixel, every frame, even though
 * it never changes. Made once here and looked up instead, which is much cheaper.
 */
object FrostTextures {

    /**
     * A repeating 512×512 tile. R, G = per-pixel random (scatter direction and
     * other randomness), B = smooth fine grain (frost crystals). Alpha is left
     * opaque: transparent pixels would get their colours pre-multiplied away.
     */
    fun noiseTile(size: Int = 512): BitmapShader {
        val rnd = Random(7)
        val grid = 128                                  // grain lattice: one cell per 4 px, tiles cleanly
        val lattice = FloatArray(grid * grid) { rnd.nextFloat() }
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            val r = rnd.nextInt(256)
            val g = rnd.nextInt(256)
            val b = (valueNoise(lattice, grid, x / 4f, y / 4f) * 255).toInt()
            px[y * size + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bmp = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST  // exact per-pixel values
        }
    }

    /**
     * Blotchy frost thickness for the whole screen, made at 1/8 resolution
     * (it's smooth, so stretching it up loses nothing). R channel, 0..1.
     */
    fun patches(width: Int, height: Int): BitmapShader {
        val step = 8
        val w = (width + step - 1) / step + 1
        val h = (height + step - 1) / step + 1
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = fbm(x * step / 260f, y * step / 260f)
            val c = (v * 255).toInt().coerceIn(0, 255)
            px[y * w + x] = (0xFF shl 24) or (c shl 16) or (c shl 8) or c
        }
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        return BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(step.toFloat(), step.toFloat()) })
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }

    /** Smooth noise from a repeating lattice of random values. */
    private fun valueNoise(lattice: FloatArray, grid: Int, x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        fun at(i: Int, j: Int) = lattice[Math.floorMod(j, grid) * grid + Math.floorMod(i, grid)]
        val ux = fx * fx * (3 - 2 * fx)
        val uy = fy * fy * (3 - 2 * fy)
        val top = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * ux
        val bottom = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * ux
        return top + (bottom - top) * uy
    }

    /** Random value per integer grid point (no lattice needed, never repeats). */
    private fun hash(i: Int, j: Int): Float {
        var h = i * 374761393 + j * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun smoothNoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3 - 2 * fx)
        val uy = fy * fy * (3 - 2 * fy)
        val top = hash(ix, iy) + (hash(ix + 1, iy) - hash(ix, iy)) * ux
        val bottom = hash(ix, iy + 1) + (hash(ix + 1, iy + 1) - hash(ix, iy + 1)) * ux
        return top + (bottom - top) * uy
    }

    /** Layered noise: big blotches plus finer detail. */
    private fun fbm(x: Float, y: Float): Float {
        var v = 0f
        var a = 0.5f
        var px = x
        var py = y
        repeat(4) {
            v += a * smoothNoise(px, py)
            px *= 2.03f; py *= 2.03f
            a *= 0.5f
        }
        return v
    }
}
