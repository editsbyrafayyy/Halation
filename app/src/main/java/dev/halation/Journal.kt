package dev.halation

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * A listening journal, kept only on the phone: songs you've played (after
 * 30 seconds of listening) and lines you've starred. Newest first.
 */
class Journal(dir: File) {
    class Play(val key: String, val title: String, val artist: String, val album: String, val at: Long)
    class Star(val key: String, val line: String, val title: String, val artist: String, val at: Long)

    val plays = mutableStateListOf<Play>()
    val stars = mutableStateListOf<Star>()

    private val playsFile = File(dir, "journal-plays.json")
    private val starsFile = File(dir, "journal-stars.json")
    private val writer = Executors.newSingleThreadExecutor()  // saves one at a time, in order

    suspend fun load() {
        val (p, s) = withContext(Dispatchers.IO) { read(playsFile, ::playOf) to read(starsFile, ::starOf) }
        plays.clear(); plays.addAll(p)
        stars.clear(); stars.addAll(s)
    }

    /** A song was listened to. The same song again within half an hour counts once. */
    fun recordPlay(t: Track) {
        val now = System.currentTimeMillis()
        if (plays.take(20).any { it.key == t.key && now - it.at < 30 * 60_000L }) return
        plays.add(0, Play(t.key, t.title, t.artist, t.album, now))
        while (plays.size > MAX_PLAYS) plays.removeAt(plays.size - 1)
        save(playsFile, plays.map(::json))
    }

    fun isStarred(key: String, line: String) = stars.any { it.key == key && it.line == line }

    /** Stars the line, or un-stars it if it already was. Returns whether it's starred now. */
    fun toggleStar(t: Track, line: String): Boolean {
        val existing = stars.firstOrNull { it.key == t.key && it.line == line }
        if (existing != null) remove(existing) else {
            stars.add(0, Star(t.key, line, t.title, t.artist, System.currentTimeMillis()))
            save(starsFile, stars.map(::json))
        }
        return existing == null
    }

    fun remove(s: Star) {
        stars.remove(s)
        save(starsFile, stars.map(::json))
    }

    /** Puts a removed star back where it was (undo). */
    fun restore(s: Star) {
        if (stars.any { it.key == s.key && it.line == s.line }) return
        val at = stars.indexOfFirst { it.at < s.at }.let { if (it < 0) stars.size else it }
        stars.add(at, s)
        save(starsFile, stars.map(::json))
    }

    private fun save(f: File, items: List<JSONObject>) {
        val text = JSONArray(items).toString()  // made now, on the main thread; written in the background
        writer.execute { runCatching { f.writeText(text) } }
    }

    private fun <T> read(f: File, parse: (JSONObject) -> T): List<T> = runCatching {
        if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        (0 until a.length()).map { parse(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun json(p: Play) = JSONObject().put("key", p.key).put("title", p.title).put("artist", p.artist)
        .put("album", p.album).put("at", p.at)
    private fun json(s: Star) = JSONObject().put("key", s.key).put("line", s.line).put("title", s.title)
        .put("artist", s.artist).put("at", s.at)
    private fun playOf(o: JSONObject) =
        Play(o.optString("key"), o.optString("title"), o.optString("artist"), o.optString("album"), o.optLong("at"))
    private fun starOf(o: JSONObject) =
        Star(o.optString("key"), o.optString("line"), o.optString("title"), o.optString("artist"), o.optLong("at"))

    private companion object {
        const val MAX_PLAYS = 3000
    }
}

/** The journal screen: starred lines, and what you've played, by day. */
@Composable
fun JournalScreen(
    journal: Journal,
    font: FontFamily,
    onShare: (Journal.Star) -> Unit,
    onRemove: (Journal.Star) -> Unit,
    onClose: () -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    val zone = remember { ZoneId.systemDefault() }
    val dayFormat = remember { DateTimeFormatter.ofPattern("EEE d MMM") }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    fun day(at: Long): String {
        val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when (d) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> d.format(dayFormat)
        }
    }
    fun time(at: Long) = Instant.ofEpochMilli(at).atZone(zone).format(timeFormat)

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text("Journal", color = Color.White, fontSize = 20.sp, fontFamily = font, modifier = Modifier.weight(1f))
            Chip("Close", false, onClose)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Starred lines · ${journal.stars.size}", tab == 0) { tab = 0 }
            Chip("Played · ${journal.plays.size}", tab == 1) { tab = 1 }
        }
        Spacer(Modifier.height(12.dp))

        if (tab == 0) {
            if (journal.stars.isEmpty()) Hint(
                "Nothing starred yet. When a line you love is on the glass, hold it and tap Star.",
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(journal.stars, key = { it.key + it.line + it.at }) { s ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .padding(14.dp)
                    ) {
                        Text(s.line, color = Color.White, fontSize = 17.sp, lineHeight = 23.sp, fontFamily = font)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${s.title} · ${s.artist} · ${day(s.at)}", color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Share", false) { onShare(s) }
                            Chip("Remove", false) { onRemove(s) }
                        }
                    }
                }
            }
        } else {
            if (journal.plays.isEmpty()) Hint("Songs you listen to for 30 seconds or more show up here.")
            // A small summary: the week's most played artist.
            val weekAgo = System.currentTimeMillis() - 7 * 24 * 3600_000L
            val week = journal.plays.filter { it.at >= weekAgo }
            val top = week.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }
            if (top != null) {
                Hint("This week: ${week.size} songs · most played: ${top.key} (${top.value})")
                Spacer(Modifier.height(8.dp))
            }
            val byDay = journal.plays.groupBy { day(it.at) }
            LazyColumn {
                for ((d, list) in byDay) {
                    item(key = "day-$d") {
                        Text(
                            d, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp,
                            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
                        )
                    }
                    items(list, key = { "p-" + it.key + it.at }) { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(p.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    p.artist, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(time(p.at), color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
