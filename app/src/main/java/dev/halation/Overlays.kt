package dev.halation

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Something that can be taken back for a few seconds ("Skipped · Undo"). */
class Undo(val label: String, val action: () -> Unit)

/**
 * Ignores touches for a moment after appearing, so the second tap of a
 * quick double tap (the first one opened this) can't press a button in it.
 */
fun Modifier.ignoreTouchesAtFirst(ms: Long = 380): Modifier = composed {
    val shownAt = remember { SystemClock.uptimeMillis() }
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (SystemClock.uptimeMillis() - shownAt < ms) e.changes.forEach { it.consume() }
            }
        }
    }
}

@Composable
fun UndoPill(undo: Undo, font: FontFamily, onUndo: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onUndo)
            .padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(undo.label, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, fontFamily = font)
        Spacer(Modifier.width(14.dp))
        IconView(Icon.Undo, size = 16.dp)
        Spacer(Modifier.width(6.dp))
        Text("Undo", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = font)
    }
}

/**
 * Why there are no lyrics, as a small pill, with something to do about it
 * when there is something ("Try again").
 */
@Composable
fun StatusPill(text: String, action: String?, font: FontFamily, onAction: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.32f))
            .padding(start = 14.dp, end = if (action != null) 5.dp else 14.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontFamily = font,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        if (action != null) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(action, color = Color.White, fontSize = 12.sp, fontFamily = font)
            }
        }
    }
}

/** The ring that fills while you hold a line (let go before it's full and nothing happens). */
@Composable
fun HoldRing(progress: () -> Float, modifier: Modifier) {
    Canvas(modifier.size(64.dp)) {
        val p = progress()
        val show = smoothstep(0.12f, 0.3f, p)  // a quick tap never flashes a ring
        if (show <= 0f) return@Canvas
        val stroke = 3.dp.toPx()
        val inset = stroke
        val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
        drawCircle(Color.Black.copy(alpha = 0.18f * show), size.width / 2f - inset)
        drawArc(
            Color.White.copy(alpha = 0.25f * show), 0f, 360f, false, Offset(inset, inset), arc,
            style = Stroke(stroke),
        )
        drawArc(
            Color.White.copy(alpha = 0.9f * show), -90f, 360f * p, false, Offset(inset, inset), arc,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}

/** What holding a line offers: star, share, copy, play from here. */
@Composable
fun LineMenu(
    line: String,
    starred: Boolean,
    font: FontFamily,
    onStar: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    /** Null when the song can't be moved there (not timed, or it's the line playing now). */
    onPlayFrom: (() -> Unit)?,
    modifier: Modifier,
) {
    Column(
        modifier
            .ignoreTouchesAtFirst()
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.74f))
            .pointerInput(Unit) { detectTapGestures { } }  // taps on the card don't close it
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            line, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 19.sp, fontFamily = font,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MenuAction(if (starred) Icon.StarFilled else Icon.Star, if (starred) "Starred" else "Star", onStar)
            MenuAction(Icon.Share, "Share", onShare)
            MenuAction(Icon.Copy, "Copy", onCopy)
            if (onPlayFrom != null) MenuAction(Icon.PlayFrom, "Play from here", onPlayFrom)
        }
    }
}

@Composable
fun MenuAction(icon: Icon, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconView(icon, size = 22.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            label, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** "−10 s" / "+10 s" by the side that was double-tapped. */
@Composable
fun SeekBubble(text: String, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.4f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, color = Color.White, fontSize = 14.sp)
    }
}

/** A small note in a pill (e.g. "Tap again to play from here"). */
@Composable
fun NotePill(text: String, font: FontFamily, modifier: Modifier = Modifier) {
    Text(
        text, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontFamily = font,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Near the end of a song: what plays next. */
@Composable
fun UpNextCard(title: String, artist: String?, font: FontFamily) {
    Column(
        Modifier
            .widthIn(max = 320.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.42f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("UP NEXT", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp, letterSpacing = 2.sp, fontFamily = font)
        Spacer(Modifier.height(3.dp))
        Text(
            title + (artist?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: ""),
            color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontFamily = font,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private val TOUR = listOf(
    "Welcome to the glass" to "Lyrics appear as the song plays. Tap the song at the bottom for the controls, timing and sleep timer.",
    "Hold a line" to "Star it, share it, copy it, or play the song from there.",
    "Touch the glass" to "Swipe sideways to wipe the frost away. Swipe up or down to look through the lyrics.",
    "Your queue" to "Swipe the song at the bottom up (or tap the list button beside it) to see what's coming and jump to any song. Swipe it sideways to skip.",
    "A few more" to "Pinch to change the text size. The sliders button has the looks.",
)

/** The first-run tour: a few cards, one at a time. */
@Composable
fun Tour(font: FontFamily, onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val (title, body) = TOUR[step]
    Column(
        Modifier
            .widthIn(max = 380.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, fontFamily = font, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text(body, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Which card this is.
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {
                contentDescription = "Tip ${step + 1} of ${TOUR.size}"
            }) {
                for (k in TOUR.indices) Box(
                    Modifier.size(6.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = if (k == step) 0.9f else 0.3f))
                )
            }
            if (step < TOUR.lastIndex) {
                Chip("Skip", false, onDone)
                Spacer(Modifier.width(8.dp))
                Chip("Next", true) { step++ }
            } else {
                Chip("Got it", true, onDone)
            }
        }
    }
}
