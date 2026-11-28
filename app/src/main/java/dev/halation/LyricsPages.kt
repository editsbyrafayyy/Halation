package dev.halation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** A page on top of the glass: dark, full screen, swallowing taps (like the journal). */
@Composable
private fun Page(title: String, font: FontFamily, onClose: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                title, color = Color.White, fontSize = 20.sp, fontFamily = font,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Chip("Close", false, onClose)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/**
 * The whole song on one page. The line being sung is bright and stays in
 * view (until you scroll, then it lets you read); tap a line to play from it.
 */
@Composable
fun LyricsPage(
    track: Track,
    lines: List<CharSequence>,
    current: () -> Int,
    font: FontFamily,
    /** Null when the lyrics aren't timed. */
    onPlayFrom: ((Int) -> Unit)?,
    onWrong: () -> Unit,
    onClose: () -> Unit,
) {
    Page(track.title, font, onClose) {
        Text(
            listOf(track.artist, track.album).filter { it.isNotBlank() }.distinct().joinToString("  ·  "),
            color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Wrong lyrics?", false, onWrong) }
        Spacer(Modifier.height(10.dp))
        val list = rememberLazyListState()
        val now = current()
        // Keep the sung line in view, unless you're reading somewhere else.
        var followed by remember { mutableIntStateOf(-1) }
        LaunchedEffect(now) {
            if (list.isScrollInProgress) return@LaunchedEffect
            val visible = list.layoutInfo.visibleItemsInfo
            val near = followed < 0 || visible.any { it.index == followed }
            if (near && now >= 0) list.animateScrollToItem((now - 2).coerceAtLeast(0))
            followed = now
        }
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(lines) { i, line ->
                val text = line.toString()
                if (isTitleCard(line)) return@itemsIndexed
                val sung = i == now
                val gap = text == GAP_DOTS
                Text(
                    if (gap) "♪" else text,
                    color = Color.White.copy(alpha = if (sung) 1f else if (i < now) 0.42f else 0.62f),
                    fontSize = if (sung) 21.sp else 18.sp, lineHeight = 26.sp, fontFamily = font,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .then(if (onPlayFrom != null && !gap) Modifier.clickable { onPlayFrom(i) } else Modifier)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * "Wrong lyrics?": the versions of this song on LRCLIB, closest in length
 * first, with a search for when the music app's title or artist doesn't
 * match LRCLIB's. Picking one keeps it for this song.
 */
@Composable
fun LyricsPicker(
    track: Track,
    font: FontFamily,
    /** A version was picked by hand earlier (offer to go back to automatic). */
    picked: Boolean,
    onPick: (LrcLib.Candidate) -> Unit,
    onAutomatic: () -> Unit,
    onClose: () -> Unit,
) {
    var title by remember { mutableStateOf(LrcLib.cleanTitle(track.title)) }
    var artist by remember { mutableStateOf(track.artist.substringBefore(",").trim()) }
    var asked by remember { mutableIntStateOf(0) }
    // null = still looking; (list, false) = LRCLIB couldn't be reached.
    val results by produceState<Pair<List<LrcLib.Candidate>, Boolean>?>(null, asked) {
        value = null
        val found = LrcLib.candidates(track, title, artist)
        value = (found ?: emptyList()) to (found != null)
    }
    Page("Which lyrics?", font, onClose) {
        Hint("Versions of this song on LRCLIB. The ones as long as what's playing come first.")
        Spacer(Modifier.height(10.dp))
        val colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = Color.White.copy(alpha = 0.6f), unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
            focusedLabelColor = Color.White.copy(alpha = 0.7f), unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
            cursorColor = Color.White,
        )
        val search = KeyboardActions(onSearch = { asked++ })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                title, { title = it }, label = { Text("Title") }, singleLine = true, colors = colors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = search,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                artist, { artist = it }, label = { Text("Artist") }, singleLine = true, colors = colors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = search,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Search", false) { asked++ }
            if (picked) Chip("Back to automatic", false, onAutomatic)
        }
        Spacer(Modifier.height(10.dp))
        val list = results?.first
        when {
            list == null -> Hint("Looking…")
            results?.second == false -> Hint("Couldn't reach LRCLIB. Check the connection and search again.")
            list.isEmpty() -> Hint("Nothing found. Try fewer words, or only the title.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(list) { _, c ->
                    val usable = c.kind != "Empty" && c.kind != "Instrumental"
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .then(if (usable) Modifier.clickable { onPick(c) } else Modifier)
                            .padding(14.dp)
                    ) {
                        Text(
                            "${c.title}  ·  ${c.artist}", color = Color.White, fontSize = 15.sp, fontFamily = font,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        val length = "%d:%02d".format(c.seconds / 60, c.seconds % 60)
                        val off = c.offBy?.let { if (abs(it) <= 2) " (same length)" else " (${if (it > 0) "+" else ""}$it s)" } ?: ""
                        Text(
                            listOf(c.kind + if (!c.latin) " · other script" else "", length + off, c.album)
                                .filter { it.isNotBlank() }.joinToString("  ·  "),
                            color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (c.preview.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                c.preview, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, lineHeight = 18.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
