package dev.halation

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import kotlin.math.roundToInt

/**
 * Where a finger has wiped the frost off the glass. Each wipe stays clear for
 * a moment, then the frost creeps back over it.
 *
 * Kept as a small mask (1/8 of the screen; it's soft, so stretching it up loses
 * nothing) that is redrawn from the recent touch points each frame while any
 * wipe is still fading.
 */
class GlassWipe(screenWidth: Int, screenHeight: Int, brushPx: Float) {
    private val step = 8f
    private val bitmap = Bitmap.createBitmap(
        (screenWidth / step).roundToInt() + 2, (screenHeight / step).roundToInt() + 2, Bitmap.Config.ARGB_8888,
    )
    private val canvas = Canvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = brushPx / step
    }

    private class Point(val x: Float, val y: Float, val ms: Long, val startsStroke: Boolean)
    private val points = ArrayDeque<Point>()
    private var dirty = false

    /** The current mask, as a shader for the glass. */
    var shader: BitmapShader = makeShader()
        private set

    fun add(x: Float, y: Float, nowMs: Long, startsStroke: Boolean) {
        points.addLast(Point(x / step, y / step, nowMs, startsStroke))
        if (points.size > MAX_POINTS) points.removeFirst()
        dirty = true
    }

    /** How clear a wipe of this age still is: 1 for a while, then fades to 0. */
    private fun strength(ageMs: Long) = 1f - smoothstep(HOLD_MS.toFloat(), FADE_MS.toFloat(), ageMs.toFloat())

    /** Redraws the mask if anything is still fading. Call once per frame. */
    fun update(nowMs: Long) {
        while (points.isNotEmpty() && nowMs - points.first().ms > FADE_MS) points.removeFirst()
        if (points.isEmpty() && !dirty) return
        canvas.drawColor(0, PorterDuff.Mode.CLEAR)
        for (k in points.indices) {
            val p = points[k]
            paint.alpha = (strength(nowMs - p.ms) * 255).roundToInt()
            if (p.startsStroke || k == 0) canvas.drawPoint(p.x, p.y, paint)
            else points[k - 1].let { q -> canvas.drawLine(q.x, q.y, p.x, p.y, paint) }
        }
        // A new shader each time: a shader snapshots the bitmap when the GPU
        // first uses it, so reusing one would keep showing the old mask.
        shader = makeShader()
        dirty = points.isNotEmpty()
    }

    private fun makeShader() = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale(step, step) })
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

    private companion object {
        const val HOLD_MS = 2500L
        const val FADE_MS = 9000L
        const val MAX_POINTS = 600
    }
}
