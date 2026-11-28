package dev.halation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs

/** One word inside a line: characters [start, end) of the line text, sung from `ms`. */
class Word(val start: Int, val end: Int, val ms: Long)

/**
 * Timed lyrics: line `i` starts at `times[i]` ms.
 * `words[i]` is that line's word timing when LRCLIB has it (exact), else null.
 * `ends[i]` is when the line finishes, when known.
 */
class SyncedLyrics(
    val lines: List<String>,
    val times: List<Long>,
    val words: List<List<Word>?> = List(lines.size) { null },
    val ends: List<Long?> = List(lines.size) { null },
) {
    val hasWordTiming get() = words.any { it != null }
}

sealed interface LyricsResult {
    /** `note`: a small remark to show (e.g. "Romanised automatically"), or null. */
    /**
     * `romanized`: written in English letters by the app (never published).
     * `mine`: timed by the user in the sync editor (saved on the phone).
     */
    class Synced(
        val lyrics: SyncedLyrics,
        val note: String? = null,
        val romanized: Boolean = false,
        val mine: Boolean = false,
    ) : LyricsResult
    class Plain(val lines: List<String>, val note: String? = null, val romanized: Boolean = false) : LyricsResult
    data object Instrumental : LyricsResult
    data object NotFound : LyricsResult
    data object NotLatin : LyricsResult  // lyrics exist, but not in English letters
    data object Failed : LyricsResult  // network trouble; worth retrying later
}

/**
 * Client for LRCLIB (https://lrclib.net), a free, open database of synced lyrics.
 * No account or key needed.
 */
object LrcLib {
    private const val BASE = "https://lrclib.net/api"
    // LRCLIB asks clients to identify themselves.
    private const val AGENT = "Halation/0.1 (Android lyrics viewer)"

    /**
     * Finds the best lyrics for a track. LRCLIB often has several versions of a
     * song (different uploaders, scripts, timing quality), so we gather the
     * exact match plus search hits of the same length and pick:
     * Latin script only (English, or e.g. Urdu written in English letters),
     * then word-timed > line-timed > plain.
     */
    suspend fun find(track: Track, romanize: Boolean, cacheDir: File, userDir: File): LyricsResult = withContext(Dispatchers.IO) {
        // Timed by the user? That wins.
        UserLyrics.load(userDir, track)?.let { return@withContext LyricsResult.Synced(it, mine = true) }
        // Saved on the phone from last time? (Saves a network trip and works offline.)
        val dir = File(cacheDir, "lyrics").apply { mkdirs() }
        val file = File(dir, hash(track.key + if (romanize) "|r" else "") + ".json")
        load(file)?.let { return@withContext finish(it, romanize) }
        val picked = try {
            pick(track, romanize)
        } catch (e: IOException) {
            return@withContext LyricsResult.Failed
        } catch (e: JSONException) {
            return@withContext LyricsResult.Failed
        }
        save(file, picked)
        trim(dir)
        finish(picked, romanize)
    }

    /**
     * What we keep per song: the LRCLIB record we chose (re-read each time, so
     * parsing improvements apply), or why there wasn't one.
     */
    private sealed interface Pick {
        class Record(val json: JSONObject) : Pick
        class Nothing(val result: LyricsResult) : Pick
    }

    private fun finish(p: Pick, romanize: Boolean): LyricsResult = when (p) {
        is Pick.Nothing -> p.result
        is Pick.Record -> {
            val r = toResult(p.json)
            if (romanize && !isLatin(r)) Romanizer.romanize(r) ?: LyricsResult.NotLatin else r
        }
    }

    // Found lyrics are kept; "none found" is re-checked after a few days (someone may add them).
    private const val RETRY_NONE_MS = 3L * 24 * 3600 * 1000

    private fun load(f: File): Pick? = runCatching {
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        o.optJSONObject("record")?.let { return Pick.Record(it) }
        if (System.currentTimeMillis() - o.optLong("at") > RETRY_NONE_MS) return null
        when (o.optString("none")) {
            "instrumental" -> Pick.Nothing(LyricsResult.Instrumental)
            "notLatin" -> Pick.Nothing(LyricsResult.NotLatin)
            else -> Pick.Nothing(LyricsResult.NotFound)
        }
    }.getOrNull()

    private fun save(f: File, p: Pick) = runCatching {
        val o = JSONObject().put("at", System.currentTimeMillis())
        when (p) {
            is Pick.Record -> o.put("record", p.json)
            is Pick.Nothing -> o.put(
                "none",
                when (p.result) {
                    LyricsResult.Instrumental -> "instrumental"
                    LyricsResult.NotLatin -> "notLatin"
                    else -> "notFound"
                },
            )
        }
        f.writeText(o.toString())
    }

    /** Keeps the 400 most recent songs' lyrics (a few MB). */
    private fun trim(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(400).forEach { it.delete() }
    }

    internal fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun pick(track: Track, romanize: Boolean): Pick {
        // 1. Exact match (LRCLIB allows ±2 s on duration).
        val exactJson = getJson(
            "$BASE/get?track_name=${enc(track.title)}&artist_name=${enc(track.artist)}" +
                "&album_name=${enc(track.album)}&duration=${track.durationMs / 1000}"
        )?.let(::JSONObject)
        if (exactJson?.optBoolean("instrumental") == true) return Pick.Nothing(LyricsResult.Instrumental)
        val exact = exactJson?.let(::toResult)
        if (exact is LyricsResult.Synced && exact.lyrics.hasWordTiming && isLatin(exact)) {
            return Pick.Record(exactJson)  // can't do better
        }

        // 2. Other versions of the same song (±5 s), closest length first.
        //    If the search fails, we can still use the exact match.
        val seconds = track.durationMs / 1000.0
        val alternatives = runCatching {
            getJson(
                "$BASE/search?track_name=${enc(cleanTitle(track.title))}" +
                    "&artist_name=${enc(track.artist.substringBefore(",").trim())}"
            )?.let(::JSONArray)
        }.getOrNull()?.let { arr -> (0 until arr.length()).map(arr::getJSONObject) }.orEmpty()
            .filter { abs(it.optDouble("duration", 0.0) - seconds) <= 5 }
            .filter { exactJson == null || it.optLong("id") != exactJson.optLong("id") }
            .sortedBy { abs(it.optDouble("duration", 0.0) - seconds) }

        val all = listOfNotNull(exactJson?.let { it to exact!! }) + alternatives.map { it to toResult(it) }
        fun best(list: List<Pair<JSONObject, LyricsResult>>) =
            list.firstOrNull { (_, r) -> r is LyricsResult.Synced && r.lyrics.hasWordTiming }
                ?: list.firstOrNull { (_, r) -> r is LyricsResult.Synced }
                ?: list.firstOrNull()
        val usable = all.filter { (_, r) -> r is LyricsResult.Synced || r is LyricsResult.Plain }
        val latin = usable.filter { (_, r) -> isLatin(r) }
        // Romanising: only when there's nothing in English letters to begin with.
        val chosen = best(latin) ?: if (romanize) best(usable) else null
        return when {
            chosen != null -> Pick.Record(chosen.first)
            usable.isNotEmpty() -> Pick.Nothing(LyricsResult.NotLatin)
            all.any { (_, r) -> r == LyricsResult.Instrumental } -> Pick.Nothing(LyricsResult.Instrumental)
            else -> Pick.Nothing(LyricsResult.NotFound)
        }
    }

    /**
     * True if the lyrics are written in the Latin alphabet: at least 90% of
     * letters. Catches Urdu/Hindi/Arabic/etc. script; can't tell English from,
     * say, Spanish (that would need a language-detection model).
     */
    fun isLatin(r: LyricsResult): Boolean {
        val lines = when (r) {
            is LyricsResult.Synced -> r.lyrics.lines
            is LyricsResult.Plain -> r.lines
            else -> return true
        }
        return isLatinText(lines.joinToString(" "))
    }

    fun isLatinText(text: String): Boolean {
        var letters = 0
        var latin = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) {
                letters++
                if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN) latin++
            }
            i += Character.charCount(cp)
        }
        return letters == 0 || latin >= letters * 0.9
    }

    private fun toResult(o: JSONObject): LyricsResult {
        if (o.optBoolean("instrumental")) return LyricsResult.Instrumental
        if (o.optBoolean("hasWordSync") && !o.isNull("lyricsfile")) {
            parseLyricsfile(o.getString("lyricsfile"))?.let { return LyricsResult.Synced(it) }
        }
        if (!o.isNull("syncedLyrics")) parseLrc(o.getString("syncedLyrics"))?.let { return LyricsResult.Synced(it) }
        if (!o.isNull("plainLyrics")) {
            val lines = o.getString("plainLyrics").lines().map(String::trim).filter(String::isNotEmpty)
            if (lines.isNotEmpty()) return LyricsResult.Plain(lines)
        }
        return LyricsResult.NotFound
    }

    /** Returns the body, or null for 404. Throws IOException for other failures. */
    private fun getJson(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", AGENT)
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            return when (conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("LRCLIB HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    /** "Song - Remastered 2011" / "Song (feat. X)" -> "Song", for searching. */
    fun cleanTitle(title: String) = title
        .replace(Regex("""\s*[(\[](feat|ft|with)\.?\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .substringBefore(" - ")
        .trim()

    /**
     * Parses LRCLIB's "lyricsfile" (YAML) for its word timing. Only the parts we
     * need, by indentation:
     *
     *   lines:
     *   - text: whole line
     *     start_ms: 29470
     *     end_ms: 32330
     *     words:
     *     - text: 'first '
     *       start_ms: 29470
     *
     * Returns null if it doesn't look right (then the plain LRC is used).
     */
    fun parseLyricsfile(yaml: String): SyncedLyrics? {
        class L(var start: Long = -1, var end: Long? = null, val words: MutableList<Pair<String, Long>> = mutableListOf())
        val lines = mutableListOf<L>()
        var inLines = false
        var pendingWord: String? = null
        for (raw in yaml.lines()) {
            if (raw.isBlank()) continue
            if (!raw.startsWith(" ") && !raw.startsWith("-")) { inLines = raw.startsWith("lines:"); continue }
            if (!inLines) continue
            when {
                raw.startsWith("- text:") -> lines += L()
                raw.startsWith("  start_ms:") -> lines.lastOrNull()?.start = raw.substringAfter(':').trim().toLong()
                raw.startsWith("  end_ms:") -> lines.lastOrNull()?.end = raw.substringAfter(':').trim().toLongOrNull()
                raw.startsWith("  - text:") -> pendingWord = yamlScalar(raw.substringAfter("text:"))
                raw.startsWith("    start_ms:") -> {
                    val w = pendingWord ?: continue
                    lines.lastOrNull()?.words?.add(w to raw.substringAfter(':').trim().toLong())
                    pendingWord = null
                }
            }
        }
        val good = lines.filter { it.start >= 0 && it.words.isNotEmpty() }
        if (good.isEmpty()) return null

        val texts = mutableListOf<String>()
        val words = mutableListOf<List<Word>>()
        for (l in good) {
            // Build the line from its words so character offsets line up exactly.
            val sb = StringBuilder()
            val ws = mutableListOf<Word>()
            for ((t, ms) in l.words) {
                val start = sb.length
                sb.append(t)
                ws += Word(start, start + t.trimEnd().length, ms)
            }
            texts += sb.toString().trimEnd()
            words += ws
        }
        return SyncedLyrics(texts, good.map { it.start }, words, good.map { it.end })
    }

    /** A YAML scalar: 'single' ('' = '), "double" (basic escapes), or plain. */
    private fun yamlScalar(v: String): String {
        val s = v.trim()
        return when {
            s.length >= 2 && s.startsWith("'") && s.endsWith("'") -> s.substring(1, s.length - 1).replace("''", "'")
            s.length >= 2 && s.startsWith("\"") && s.endsWith("\"") ->
                s.substring(1, s.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
            else -> s
        }
    }

    /**
     * Parses LRC: lines like "[01:23.45] text", possibly several stamps per line,
     * an optional "[offset:+250]" tag, and word stamps "<01:23.45>" (stripped).
     */
    fun parseLrc(lrc: String): SyncedLyrics? {
        val stamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
        val offsetTag = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)
        val wordStamp = Regex("""<\d+:\d+(?:\.\d+)?>""")
        var offset = 0L
        val timed = mutableListOf<Pair<Long, String>>()

        for (raw in lrc.lines()) {
            var rest = raw.trim()
            offsetTag.find(rest)?.let { offset = it.groupValues[1].toLong() }
            val times = mutableListOf<Long>()
            while (true) {
                val m = stamp.find(rest)?.takeIf { it.range.first == 0 } ?: break
                times += m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong()
                rest = rest.substring(m.range.last + 1).trimStart()
            }
            val text = rest.replace(wordStamp, "").trim()
            if (times.isEmpty() || text.isEmpty()) continue  // instrumental gaps: keep the previous line
            times.forEach { timed += it to text }
        }
        if (timed.isEmpty()) return null
        timed.sortBy { it.first }
        // A positive offset means the lyrics should appear sooner.
        return SyncedLyrics(timed.map { it.second }, timed.map { (it.first - offset).coerceAtLeast(0) })
    }
}
