package dev.halation

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange

/** What the glass does with each kind of touch (see glassGestures). */
interface GlassTouch {
    /** The lyric line under `at` that holding would act on, or -1 (nothing to hold). */
    fun holdable(at: Offset): Int
    /** Show the filling ring at `at` (a hold has started), or hide it (null). */
    fun ring(at: Offset?)
    fun hold(line: Int, at: Offset)
    fun tap(at: Offset)
    /** A drag has started: true to browse the lyrics (up/down), false to wipe the glass. */
    fun dragStart(at: Offset, delta: Offset): Boolean
    fun drag(at: Offset, from: Offset, delta: Offset, browsing: Boolean)
    fun dragEnd(browsing: Boolean)
    /** Two fingers: `zoom` is the total scale since they came down. */
    fun pinch(zoom: Float)
    fun pinchEnd(zoom: Float)
}

/**
 * Every touch on the glass, told apart: a tap, holding a line (a ring fills
 * while you hold), a drag (wipe or browse, decided by the first movement), or
 * a pinch. Touches that start right at the side edges (where a hand grips
 * the phone) are never taps or holds. Touches a button already took are ignored.
 */
suspend fun PointerInputScope.glassGestures(touch: State<GlassTouch>, edgePx: Float, holdMs: Long) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val t = touch.value
        val start = down.position
        val edge = start.x < edgePx || start.x > size.width - edgePx
        val line = if (edge) -1 else t.holdable(start)
        if (line >= 0) t.ring(start)
        val slop = viewConfiguration.touchSlop
        val id = down.id
        val deadline = down.uptimeMillis + holdMs
        var mode = 0  // 1 = drag, 2 = pinch
        var moved = Offset.Zero

        // Until it's clearly one thing or another.
        while (true) {
            val ev = if (line >= 0) {
                withTimeoutOrNull((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
            } else awaitPointerEvent()
            if (ev == null) {  // held still long enough
                t.ring(null)
                t.hold(line, start)
                // The rest of this touch belongs to the hold.
                while (true) {
                    val e = awaitPointerEvent()
                    e.changes.forEach { it.consume() }
                    if (e.changes.none { it.pressed }) break
                }
                return@awaitEachGesture
            }
            if (ev.changes.count { it.pressed } >= 2) { mode = 2; break }
            val c = ev.changes.firstOrNull { it.id == id } ?: return@awaitEachGesture
            if (!c.pressed) {
                t.ring(null)
                if (!edge && !c.isConsumed) t.tap(start)
                return@awaitEachGesture
            }
            if (c.isConsumed) { t.ring(null); return@awaitEachGesture }
            moved = c.position - start
            if (moved.getDistance() > slop) { mode = 1; c.consume(); break }
        }
        t.ring(null)

        if (mode == 1) {
            val browsing = t.dragStart(start, moved)
            t.drag(start + moved, start, moved, browsing)
            while (true) {
                val ev = awaitPointerEvent()
                if (ev.changes.count { it.pressed } >= 2) { t.dragEnd(browsing); mode = 2; break }
                val c = ev.changes.firstOrNull { it.id == id }
                if (c == null || !c.pressed) { t.dragEnd(browsing); return@awaitEachGesture }
                val d = c.positionChange()
                if (d != Offset.Zero) {
                    t.drag(c.position, c.previousPosition, d, browsing)
                    c.consume()
                }
            }
        }

        // Two fingers: pinch to resize the lyrics.
        var zoom = 1f
        while (true) {
            val ev = awaitPointerEvent()
            if (ev.changes.count { it.pressed } < 1) break
            zoom *= ev.calculateZoom()
            t.pinch(zoom)
            ev.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
        }
        t.pinchEnd(zoom)
    }
}
