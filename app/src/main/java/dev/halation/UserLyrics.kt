package dev.halation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Lyrics the user timed themselves (the sync editor), kept on the phone.
 * They take priority over LRCLIB for that song.
 */
object UserLyrics {
    private fun file(dir: File, track: Track) =
        File(File(dir, "my-lyrics").apply { mkdirs() }, LrcLib.hash(track.key) + ".lrc")

    fun load(dir: File, track: Track): SyncedLyrics? =
        runCatching { file(dir, track).takeIf(File::exists)?.readText()?.let(LrcLib::parseLrc) }.getOrNull()

    fun exists(dir: File, track: Track) = file(dir, track).exists()

    /** The saved LRC text, if any (kept for undo before removing). */
    fun read(dir: File, track: Track): String? = runCatching { file(dir, track).takeIf(File::exists)?.readText() }.getOrNull()

    fun save(dir: File, track: Track, lrc: String) = file(dir, track).writeText(lrc)

    fun remove(dir: File, track: Track) = file(dir, track).delete()
}

private fun stamp(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    return "%02d:%02d.%02d".format(t / 60_000, t / 1000 % 60, t % 1000 / 10)
}

/**
 * Word-timed lyrics as enhanced LRC: "[01:23.45]<01:23.45>every <01:23.90>word".
 * `words[i]` holds line i's words and when each starts.
 */
fun toEnhancedLrc(lines: List<String>, words: List<List<Word>>): String = buildString {
    for (i in lines.indices) {
        val line = lines[i]
        val w = words[i]
        append('[').append(stamp(w.firstOrNull()?.ms ?: 0)).append(']')
        var at = 0
        for (word in w) {
            append(line, at, word.start)
            append('<').append(stamp(word.ms)).append('>')
            append(line, word.start, word.end)
            at = word.end
        }
        append(line.substring(at)).append('\n')
    }
}

/** The words of a line (runs of non-space), as character ranges. */
fun wordRanges(line: String): List<IntRange> = Regex("""\S+""").findAll(line).map { it.range }.toList()

/** Lines and their start times as LRC text: "[01:23.45]line". */
fun toLrc(lines: List<String>, times: List<Long>): String = buildString {
    for (i in lines.indices) {
        val t = times[i].coerceAtLeast(0)
        append("[%02d:%02d.%02d]".format(t / 60_000, t / 1000 % 60, t % 1000 / 10))
        append(lines[i]).append('\n')
    }
}

/**
 * Publishing to LRCLIB, so everyone gets the timing. No account: instead,
 * LRCLIB hands out a small puzzle (find a number whose SHA-256 together with
 * its prefix is below a target), which takes the phone a few seconds to a
 * minute and keeps spam bots away. Only the song details and lyrics are sent.
 */
object LrcPublish {
    private const val BASE = "https://lrclib.net/api"
    private const val AGENT = "Halation/0.1 (Android lyrics viewer)"

    sealed interface Result {
        data object Done : Result
        class Failed(val reason: String) : Result
    }

    suspend fun publish(track: Track, lines: List<String>, times: List<Long>): Result = withContext(Dispatchers.IO) {
        try {
            val challenge = JSONObject(post("$BASE/request-challenge", null, null).second)
            val prefix = challenge.getString("prefix")
            val target = challenge.getString("target")
            val nonce = withContext(Dispatchers.Default) { solve(prefix, target) }
            val body = JSONObject()
                .put("trackName", track.title)
                .put("artistName", track.artist)
                .put("albumName", track.album)
                .put("duration", track.durationMs / 1000)
                .put("plainLyrics", lines.joinToString("\n"))
                .put("syncedLyrics", toLrc(lines, times).trimEnd())
            val (code, text) = post("$BASE/publish", body.toString(), "$prefix:$nonce")
            if (code == 201 || code == 200) Result.Done
            else Result.Failed(runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                .ifBlank { "LRCLIB said $code" })
        } catch (e: IOException) {
            Result.Failed("Couldn't reach LRCLIB")
        } catch (e: org.json.JSONException) {
            Result.Failed("LRCLIB sent something unexpected")
        }
    }

    /**
     * The puzzle: the smallest nonce such that SHA-256(prefix + nonce), read as
     * bytes, is at most `targetHex`'s bytes.
     */
    suspend fun solve(prefix: String, targetHex: String): Long {
        val target = hexBytes(targetHex)
        val md = MessageDigest.getInstance("SHA-256")
        val head = prefix.toByteArray()
        var nonce = 0L
        while (true) {
            if (nonce and 0xFFFF == 0L) coroutineContext.ensureActive()  // can be cancelled
            md.update(head)
            val hash = md.digest(nonce.toString().toByteArray())
            if (atMost(hash, target)) return nonce
            nonce++
        }
    }

    private fun atMost(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            val x = a[i].toInt() and 0xFF
            val y = b[i].toInt() and 0xFF
            if (x != y) return x < y
        }
        return true
    }

    private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun post(url: String, json: String?, token: String?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("User-Agent", AGENT)
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            token?.let { conn.setRequestProperty("X-Publish-Token", it) }
            if (json != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(json.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }
}
