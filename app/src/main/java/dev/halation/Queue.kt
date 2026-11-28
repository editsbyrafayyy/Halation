package dev.halation

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The music app's queue, in a sheet from the bottom (where the thumb is).
 * Tap a song to play it; the sheet stays open so you can keep picking.
 * Swipe the top of the sheet down, tap above it, or press back to close.
 */
@Composable
fun QueueSheet(
    player: NowPlaying,
    font: FontFamily,
    onPlay: (NowPlaying.QueueEntry) -> Unit,
    onClose: () -> Unit,
) {
    val view = LocalView.current
    val queue = player.queue
    val at = queue.indexOfFirst { it.id == player.activeQueueId }
    var earlier by remember { mutableStateOf(false) }
    // The songs shown: from the one playing (or all of them, with earlier ones).
    val shown = if (earlier || at < 0) queue else queue.drop(at)
    val list = rememberLazyListState()
    // Keep the playing song at the top as it moves on (unless you're reading further down).
    LaunchedEffect(at, earlier) {
        if (at >= 0 && !list.isScrollInProgress) list.animateScrollToItem(if (earlier) at else 0)
    }
    val closeDrag = with(LocalDensity.current) { 64.dp.toPx() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.72f)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Color.Black.copy(alpha = 0.86f))
                .pointerInput(Unit) { detectTapGestures { } }  // taps on the sheet stay on it
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            // The top: a handle, the title, Close. Drag it down to close.
            var pulled by remember { mutableStateOf(0f) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (pulled > closeDrag) onClose(); pulled = 0f },
                            onDragCancel = { pulled = 0f },
                        ) { c, dy -> c.consume(); pulled = (pulled + dy).coerceAtLeast(0f) }
                    }
                    .padding(top = 10.dp, bottom = 8.dp),
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.3f))
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Queue", color = Color.White, fontSize = 20.sp, fontFamily = font, modifier = Modifier.semantics { heading() })
                        val sub = player.queueTitle ?: appName(player.source)
                        if (sub != null) Text(
                            sub, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (at > 0) {
                        Chip(if (earlier) "Hide earlier" else "Earlier ($at)", earlier) { earlier = !earlier }
                        Spacer(Modifier.width(8.dp))
                    }
                    Chip("Close", false, onClose)
                }
            }

            if (queue.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                Hint(
                    "${appName(player.source) ?: "This app"} isn't sharing its queue with other apps right now. " +
                        "Some apps share it only once something is queued or a playlist is playing.",
                )
                return@Column
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(shown) { k, e ->
                    val i = if (shown.size == queue.size) k else at + k
                    val playing = i == at
                    val past = at >= 0 && i < at
                    if (playing || (i == at + 1 && at >= 0)) {
                        Text(
                            if (playing) "Now playing" else "Up next",
                            color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp,
                            modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (playing) Color.White.copy(alpha = 0.1f) else Color.Transparent)
                            .clickable(enabled = !playing, onClickLabel = "Play", role = Role.Button) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                onPlay(e)
                            }
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Thumb(e)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            val dim = if (past) 0.45f else 1f
                            Text(
                                e.title.ifBlank { "Unknown song" }, color = Color.White.copy(alpha = 0.92f * dim),
                                fontSize = 15.sp, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (e.artist.isNotBlank()) Text(
                                e.artist, color = Color.White.copy(alpha = 0.55f * dim), fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (playing) Text("♪", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
            }
        }
    }
}

/** The song's small cover: the one the app sent, or read from its address on the phone. */
@Composable
private fun Thumb(e: NowPlaying.QueueEntry) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(e.icon, e.id) {
        val uri = e.iconUri
        if (value != null || uri == null) return@produceState
        // Only addresses on the phone: nothing is downloaded for a thumbnail.
        if (uri.scheme !in setOf(ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_ANDROID_RESOURCE, ContentResolver.SCHEME_FILE)) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val side = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                    val k = (144f / side).coerceAtMost(1f)
                    d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(8.dp)
    val b = bitmap
    if (b != null) Image(
        remember(b) { b.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(46.dp).clip(shape),
    ) else Box(
        Modifier.size(46.dp).clip(shape).background(Color.White.copy(alpha = 0.1f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(e.title.take(1).uppercase(), color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)
    }
}

private fun appName(pkg: String?) = when (pkg) {
    null -> null
    "com.spotify.music" -> "Spotify"
    "com.google.android.apps.youtube.music" -> "YouTube Music"
    "com.apple.android.music" -> "Apple Music"
    "deezer.android.app" -> "Deezer"
    "com.aspiro.tidal" -> "Tidal"
    "com.soundcloud.android" -> "SoundCloud"
    "com.amazon.mp3" -> "Amazon Music"
    else -> null
}
