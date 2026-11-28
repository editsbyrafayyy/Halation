package dev.halation

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Tap-to-sync: play the song and tap as each line starts. The timing is saved
 * on the phone (and used from then on); optionally it's published to LRCLIB
 * so everyone gets synced lyrics for the song.
 *
 * @param mine the song already has the user's own timing (offer to remove it)
 * @param canPublish false for text the app wrote itself (romanised): never shared
 * @param onClose `changed` = timing saved or removed (reload the lyrics)
 */
@Composable
fun SyncEditor(
    player: NowPlaying,
    track: Track,
    lines: List<String>,
    mine: Boolean,
    canPublish: Boolean,
    userDir: File,
    font: FontFamily,
    /** The user's timing was removed; `saved` is what it was (for undo). */
    onRemoved: (saved: String) -> Unit,
    onClose: (changed: Boolean) -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val taps = remember { mutableStateListOf<Long>() }
    var phase by remember { mutableStateOf(Phase.Intro) }
    // Word by word: a tap for every word (which line, which characters), not every line.
    var byWord by remember { mutableStateOf(false) }
    val units = remember(lines) { lines.flatMapIndexed { i, l -> wordRanges(l).map { i to it } } }
    val total = if (byWord) units.size else lines.size
    /** The line each tap so far started (word by word: the first word's tap). */
    fun lineTimes(): List<Long> =
        if (!byWord) taps.toList()
        else lines.indices.map { i -> units.indexOfFirst { it.first == i }.let { k -> taps.getOrElse(k) { 0L } } }
    var saved by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val position by produceState(0L) { while (true) { value = player.positionMs(); delay(200) } }
    // Timing only makes sense while this song is the one playing.
    val ours = player.track?.key == track.key
    LaunchedEffect(ours) {
        if (!ours && phase == Phase.Tapping) { taps.clear(); phase = Phase.Intro }
    }

    fun save() {
        val lrc = if (byWord) {
            toEnhancedLrc(lines, lines.indices.map { i ->
                units.withIndex().filter { it.value.first == i }
                    .map { (k, u) -> Word(u.second.first, u.second.last + 1, taps[k]) }
            })
        } else toLrc(lines, taps)
        UserLyrics.save(userDir, track, lrc)
        saved = true
    }

    fun publish() {
        phase = Phase.Publishing
        job = scope.launch {
            // (LRCLIB gets line timing: that's what every app reads.)
            when (val r = LrcPublish.publish(track, lines, lineTimes())) {
                LrcPublish.Result.Done -> phase = Phase.Published
                is LrcPublish.Result.Failed -> { failure = r.reason; phase = Phase.Failed }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .pointerInput(Unit) { detectTapGestures { } }  // nothing reaches the glass behind
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
    ) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Sync lyrics", color = Color.White, fontSize = 18.sp, fontFamily = font)
            Text(
                "${track.title} · ${track.artist}", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(20.dp))

            when (phase) {
                Phase.Intro -> {
                    Body(
                        if (ours) "Tap the big button the moment each line starts (or, word by word, each word: " +
                            "slower, but the words light up as they're sung). The song restarts from the " +
                            "beginning; take your time, and use Undo if you miss one.\n\n" +
                            "${lines.size} lines, ${units.size} words."
                        else "This song isn't playing any more. Play it again to time it.",
                    )
                    Spacer(Modifier.weight(1f))
                    if (ours) {
                        Pill("Line by line", strong = true) {
                            byWord = false
                            taps.clear(); player.seekTo(0); player.play(); phase = Phase.Tapping
                        }
                        Spacer(Modifier.height(10.dp))
                        Pill("Word by word", strong = false) {
                            byWord = true
                            taps.clear(); player.seekTo(0); player.play(); phase = Phase.Tapping
                        }
                    }
                    if (mine) {
                        Spacer(Modifier.height(10.dp))
                        Pill("Remove my timing", strong = false) {
                            val saved = UserLyrics.read(userDir, track)
                            UserLyrics.remove(userDir, track)
                            saved?.let(onRemoved)
                            onClose(true)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Pill("Cancel", strong = false) { onClose(false) }
                }

                Phase.Tapping -> {
                    // The line being timed: word by word, the line of the next word.
                    val next = if (byWord) units.getOrNull(taps.size)?.first ?: lines.lastIndex else taps.size
                    Text(
                        if (byWord) "${clockText(position)} · word ${taps.size + 1} of ${units.size}"
                        else "${clockText(position)} · line ${next + 1} of ${lines.size}",
                        color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Faint(lines.getOrNull(next - 1))
                    Spacer(Modifier.height(14.dp))
                    val line = lines.getOrNull(next).orEmpty()
                    val shown = if (!byWord) AnnotatedString(line) else buildAnnotatedString {
                        // Timed words bright, the next one underlined, the rest faint.
                        append(line)
                        addStyle(SpanStyle(color = Color.White.copy(alpha = 0.4f)), 0, line.length)
                        units.withIndex().filter { it.value.first == next }.forEach { (k, u) ->
                            val r = u.second
                            when {
                                k < taps.size -> addStyle(SpanStyle(color = Color.White), r.first, r.last + 1)
                                k == taps.size -> addStyle(
                                    SpanStyle(color = Color.White, textDecoration = TextDecoration.Underline), r.first, r.last + 1,
                                )
                            }
                        }
                    }
                    Text(
                        shown, color = Color.White, fontSize = 24.sp, lineHeight = 31.sp,
                        fontFamily = font, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Faint(lines.getOrNull(next + 1))
                    Spacer(Modifier.weight(1f))
                    TapButton {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        // A tap lands a little after you hear the line: move it back a touch.
                        val gap = if (byWord) 30 else 50
                        val t = (player.positionMs() - 120).coerceAtLeast((taps.lastOrNull() ?: -gap.toLong()) + gap)
                        taps += t
                        if (taps.size == total) phase = Phase.Review
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill("Undo", strong = false) {
                            if (taps.isNotEmpty()) {
                                taps.removeAt(taps.size - 1)
                                // Back to just before the line you're redoing.
                                player.seekTo(((taps.lastOrNull() ?: 0L) - if (byWord) 1000 else 1500).coerceAtLeast(0))
                            }
                        }
                        Pill(if (player.isPlaying) "Pause" else "Play", strong = false) { player.playPause() }
                        Pill("Cancel", strong = false) { onClose(false) }
                    }
                }

                Phase.Review -> {
                    Body(
                        if (!saved) (if (byWord) "All ${units.size} words timed." else "All ${lines.size} lines timed.")
                        else "Saved on your phone: this song now uses your timing.",
                    )
                    Spacer(Modifier.weight(1f))
                    if (!saved) Pill("Save", strong = true) { save(); if (!canPublish) onClose(true) }
                    if (canPublish) {
                        Spacer(Modifier.height(10.dp))
                        Body(
                            "Publish to LRCLIB? This shares the lyrics and your timing in LRCLIB's free, " +
                                "public lyrics database, so everyone gets them. No account is used and nothing " +
                                "about you is sent.",
                        )
                        Spacer(Modifier.height(10.dp))
                        Pill(if (saved) "Publish" else "Save and publish", strong = saved) {
                            if (!saved) save()
                            publish()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (saved) Pill("Done", strong = false) { onClose(true) }
                    else Pill("Start over", strong = false) { taps.clear(); phase = Phase.Intro }
                }

                Phase.Publishing -> {
                    Body(
                        "Publishing… LRCLIB asks every app to solve a small puzzle first (it keeps spam " +
                            "out). That can take up to a minute.",
                    )
                    Spacer(Modifier.weight(1f))
                    Pill("Cancel", strong = false) { job?.cancel(); phase = Phase.Review }
                }

                Phase.Published -> {
                    Body("Published. Thanks: everyone playing this song gets your timing now.")
                    Spacer(Modifier.weight(1f))
                    Pill("Close", strong = true) { onClose(true) }
                }

                Phase.Failed -> {
                    Body("Couldn't publish: $failure. Your timing is still saved on your phone.")
                    Spacer(Modifier.weight(1f))
                    Pill("Try again", strong = true) { publish() }
                    Spacer(Modifier.height(10.dp))
                    Pill("Close", strong = false) { onClose(true) }
                }
            }
        }
    }
}

private enum class Phase { Intro, Tapping, Review, Publishing, Published, Failed }

@Composable
private fun Body(text: String) = Text(
    text, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 20.sp,
    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun Faint(text: String?) = Text(
    text.orEmpty(), color = Color.White.copy(alpha = 0.35f), fontSize = 15.sp, lineHeight = 20.sp,
    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

/** The big round button you tap as each line starts. Counts the moment your finger lands. */
@Composable
private fun TapButton(onTap: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onTap)
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(stiffness = 1200f), label = "tap")
    Box(
        Modifier
            .size(132.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(Color.White)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    latest()
                    tryAwaitRelease()
                    pressed = false
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("Tap", color = Night, fontSize = 20.sp)
    }
}
