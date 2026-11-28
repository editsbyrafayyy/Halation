package dev.halation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The app's own small icons, drawn (no icon font or image files). */
enum class Icon { Star, StarFilled, Share, More, Copy, PlayFrom, Moon, Book, Sliders, Sync, Undo, Lines, Search, Queue }

@Composable
fun IconView(icon: Icon, color: Color = Color.White, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) { drawIcon(icon, color) }
}

fun DrawScope.drawIcon(icon: Icon, color: Color) {
    val w = size.width
    val h = size.height
    val line = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (icon) {
        Icon.Star, Icon.StarFilled -> {
            val p = Path()
            for (k in 0 until 10) {
                val r = if (k % 2 == 0) w * 0.47f else w * 0.2f
                val a = -PI / 2 + k * PI / 5
                val x = w / 2f + (r * cos(a)).toFloat()
                val y = h * 0.53f + (r * sin(a)).toFloat()
                if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            if (icon == Icon.StarFilled) drawPath(p, color) else drawPath(p, color, style = line)
        }
        Icon.Share -> {
            // An arrow rising out of a tray.
            drawLine(color, Offset(w / 2f, h * 0.1f), Offset(w / 2f, h * 0.62f), line.width, StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.3f, h * 0.3f); lineTo(w / 2f, h * 0.1f); lineTo(w * 0.7f, h * 0.3f)
            }
            drawPath(head, color, style = line)
            val tray = Path().apply {
                moveTo(w * 0.22f, h * 0.5f); lineTo(w * 0.14f, h * 0.5f); lineTo(w * 0.14f, h * 0.9f)
                lineTo(w * 0.86f, h * 0.9f); lineTo(w * 0.86f, h * 0.5f); lineTo(w * 0.78f, h * 0.5f)
            }
            drawPath(tray, color, style = line)
        }
        Icon.More -> for (k in 0..2) drawCircle(color, w * 0.085f, Offset(w * (0.2f + 0.3f * k), h / 2f))
        Icon.Copy -> {
            drawRoundRect(
                color, Offset(w * 0.32f, h * 0.1f), Size(w * 0.56f, h * 0.6f),
                androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = line,
            )
            val back = Path().apply {
                moveTo(w * 0.2f, h * 0.3f); lineTo(w * 0.12f, h * 0.3f); lineTo(w * 0.12f, h * 0.9f)
                lineTo(w * 0.68f, h * 0.9f); lineTo(w * 0.68f, h * 0.82f)
            }
            drawPath(back, color, style = line)
        }
        Icon.PlayFrom -> {
            drawLine(color, Offset(w * 0.16f, h * 0.15f), Offset(w * 0.16f, h * 0.85f), line.width, StrokeCap.Round)
            drawPath(Path().apply {
                moveTo(w * 0.36f, h * 0.15f); lineTo(w * 0.9f, h / 2f); lineTo(w * 0.36f, h * 0.85f); close()
            }, color)
        }
        Icon.Moon -> {
            val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(w * 0.1f, h * 0.1f, w * 0.9f, h * 0.9f)) }
            val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(w * 0.34f, h * 0.0f, w * 1.08f, h * 0.72f)) }
            drawPath(Path().apply { op(disc, bite, PathOperation.Difference) }, color)
        }
        Icon.Book -> {
            val p = Path().apply {
                moveTo(w / 2f, h * 0.24f)
                quadraticTo(w * 0.3f, h * 0.12f, w * 0.08f, h * 0.18f); lineTo(w * 0.08f, h * 0.84f)
                quadraticTo(w * 0.3f, h * 0.78f, w / 2f, h * 0.9f)
                quadraticTo(w * 0.7f, h * 0.78f, w * 0.92f, h * 0.84f); lineTo(w * 0.92f, h * 0.18f)
                quadraticTo(w * 0.7f, h * 0.12f, w / 2f, h * 0.24f); lineTo(w / 2f, h * 0.9f)
            }
            drawPath(p, color, style = line)
        }
        Icon.Sliders -> drawSlidersIcon(color)
        Icon.Sync -> {
            // A finger tap: a dot with two rings.
            drawCircle(color, w * 0.12f, Offset(w / 2f, h / 2f))
            drawCircle(color, w * 0.28f, Offset(w / 2f, h / 2f), style = Stroke(w * 0.07f))
            drawCircle(color.copy(alpha = color.alpha * 0.5f), w * 0.44f, Offset(w / 2f, h / 2f), style = Stroke(w * 0.06f))
        }
        Icon.Undo -> {
            val p = Path().apply {
                moveTo(w * 0.3f, h * 0.62f)
                cubicTo(w * 0.36f, h * 0.3f, w * 0.78f, h * 0.24f, w * 0.88f, h * 0.6f)
            }
            drawPath(p, color, style = line)
            drawPath(Path().apply {
                moveTo(w * 0.1f, h * 0.46f); lineTo(w * 0.32f, h * 0.7f); lineTo(w * 0.46f, h * 0.42f)
            }, color, style = line)
        }
        Icon.Lines -> {
            // A page of lines, the middle one longer (the one being sung).
            val ys = floatArrayOf(0.24f, 0.41f, 0.59f, 0.76f)
            val ws = floatArrayOf(0.5f, 0.66f, 0.84f, 0.58f)
            for (k in ys.indices) {
                val half = w * ws[k] / 2f
                drawLine(color, Offset(w / 2f - half, h * ys[k]), Offset(w / 2f + half, h * ys[k]), strokeWidth = line.width, cap = StrokeCap.Round)
            }
        }
        Icon.Queue -> {
            // A playing triangle beside the first line, more lines below it.
            drawPath(Path().apply {
                moveTo(w * 0.1f, h * 0.17f); lineTo(w * 0.32f, h * 0.29f); lineTo(w * 0.1f, h * 0.41f); close()
            }, color)
            for ((y, x0) in listOf(0.29f to 0.44f, 0.55f to 0.12f, 0.78f to 0.12f)) {
                drawLine(color, Offset(w * x0, h * y), Offset(w * 0.9f, h * y), strokeWidth = line.width, cap = StrokeCap.Round)
            }
        }
        Icon.Search -> {
            drawCircle(color, w * 0.27f, Offset(w * 0.43f, h * 0.43f), style = line)
            drawLine(color, Offset(w * 0.63f, h * 0.63f), Offset(w * 0.86f, h * 0.86f), strokeWidth = line.width, cap = StrokeCap.Round)
        }
    }
}
