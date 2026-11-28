package dev.halation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs

/** A cover image and where it came from (shown in the debug readout). */
class Cover(val bitmap: Bitmap, val source: String)

/**
 * Music apps often hand other apps a small copy of the cover (Spotify's is
 * often around 300-640 px), which looks soft on a phone screen. This looks for
 * a full-size copy of the same artwork:
 *
 *   1. the address the music app gives for the cover, if it's a web address,
 *   2. Apple's iTunes catalogue (up to 1500 px here),
 *   3. Deezer's catalogue (1000 px).
 *
 * Any candidate must look like the music app's own copy (compared at 8×8), so a
 * different edition's artwork never sneaks in. Results are kept on disk, so
 * each song is looked up once. Only the title, artist and album are sent.
 */
object ArtFetcher {
    private const val AGENT = "Halation/0.1 (Android music companion)"
    private const val MAX_SIDE = 1500

    suspend fun find(track: Track, small: Bitmap?, cacheDir: File): Cover? = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "art").apply { mkdirs() }
        val file = File(dir, hash(track.key) + ".jpg")
        if (file.exists()) {
            val saved = runCatching { decode(file.readBytes()) }.getOrNull()
            // Saved earlier, but not the music app's artwork (a compilation's, say)? Look again.
            if (saved != null && (small == null || sameArtwork(small, saved))) return@withContext Cover(saved, "saved")
            file.delete()
        }
        // Only bother if we can beat what we have.
        val have = small?.let { maxOf(it.width, it.height) } ?: 0
        // Fetched ahead while the last song played (it was next in the queue)?
        ahead.remove(aheadKey(track.title, track.artist))?.let { a ->
            if (maxOf(a.bitmap.width, a.bitmap.height) > have && (small == null || sameArtwork(small, a.bitmap))) {
                runCatching { file.outputStream().use { a.bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
                trim(dir)
                return@withContext Cover(a.bitmap, a.source + ", ahead")
            }
        }
        val candidates = sequence {
            track.artUri?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { yield("app" to it) }
            itunes(track).forEach { yield("Apple" to it) }
            deezer(track).forEach { yield("Deezer" to it) }
        }
        for ((source, url) in candidates.distinctBy { it.second }.take(7)) {
            val bmp = runCatching { download(url)?.let(::decode) }.getOrNull() ?: continue
            if (maxOf(bmp.width, bmp.height) <= have) continue
            if (small != null && !sameArtwork(small, bmp)) continue
            // Kept on disk only when it's checked against the app's copy, or is the app's own.
            if (small != null || source == "app") {
                runCatching { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
                trim(dir)
            }
            return@withContext Cover(bmp, source)
        }
        null
    }

    /** A cover the music app gave as an address on the phone (content://...), read directly. Nothing is downloaded. */
    suspend fun local(context: android.content.Context, uri: String?): Bitmap? = withContext(Dispatchers.IO) {
        val u = uri?.takeIf { it.startsWith("content://") || it.startsWith("android.resource://") || it.startsWith("file://") }
            ?: return@withContext null
        runCatching {
            context.contentResolver.openInputStream(android.net.Uri.parse(u))?.use { decode(it.readBytes()) }
        }.getOrNull()
    }

    /** A rough fingerprint of a cover: tells a new picture from the same one sent again. */
    fun signature(b: Bitmap): Int = runCatching {
        val readable = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val s = Bitmap.createScaledBitmap(readable, 4, 4, true)
        val px = IntArray(16).also { s.getPixels(it, 0, 4, 0, 0, 4, 4) }
        // Coarse (3 bits a channel): the same cover re-sent at another size gives the same number.
        px.fold(17) { h, c -> h * 31 + (((c shr 21) and 7) shl 6 or (((c shr 13) and 7) shl 3) or ((c shr 5) and 7)) }
    }.getOrDefault(b.hashCode())

    /**
     * Famous songs are on many albums (the original, compilations, deluxe
     * editions...), each with its own artwork. So: a few candidates, the
     * album the music app names first, then the artist's own albums, then
     * the rest. Each is still checked against the app's copy.
     */
    private fun ranked(t: Track, albums: List<Pair<String, String>>): List<String> {
        fun norm(s: String) = LrcLib.cleanTitle(s).lowercase().filter(Char::isLetterOrDigit)
        val album = norm(t.album)
        val compilation = Regex("(?i)\\b(hits|now that|greatest|best of|collection|karaoke|tribute|anthems|playlist|vol\\.?)\\b")
        return albums.sortedBy { (_, name) ->
            val n = norm(name)
            when {
                album.isNotEmpty() && n == album -> 0
                album.isNotEmpty() && n.isNotEmpty() && (n.startsWith(album) || album.startsWith(n)) -> 1
                !compilation.containsMatchIn(name) -> 2
                else -> 3
            }
        }.map { it.first }.distinct().take(3)
    }

    private fun itunes(t: Track): List<String> = runCatching {
        val term = enc("${t.artist.substringBefore(",")} ${LrcLib.cleanTitle(t.title)}")
        val body = get("https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=25") ?: return emptyList()
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val found = (0 until results.length()).map(results::getJSONObject)
            .filter { matches(t, it.optString("trackName"), it.optString("artistName"), it.optLong("trackTimeMillis")) }
            .mapNotNull { r ->
                r.optString("artworkUrl100").takeIf(String::isNotBlank)?.let {
                    // Apple serves other sizes from the same address pattern.
                    it.replace("100x100bb", "${MAX_SIDE}x${MAX_SIDE}bb") to r.optString("collectionName")
                }
            }
        ranked(t, found)
    }.getOrDefault(emptyList())

    private fun deezer(t: Track): List<String> = runCatching {
        val q = enc("artist:\"${t.artist.substringBefore(",")}\" track:\"${LrcLib.cleanTitle(t.title)}\"")
        val body = get("https://api.deezer.com/search?q=$q&limit=15") ?: return emptyList()
        val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val found = (0 until data.length()).map(data::getJSONObject)
            .filter {
                matches(t, it.optString("title"), it.optJSONObject("artist")?.optString("name").orEmpty(),
                    it.optLong("duration") * 1000)
            }
            .mapNotNull { r ->
                val a = r.optJSONObject("album")
                a?.optString("cover_xl")?.takeIf(String::isNotBlank)?.let { it to a.optString("title") }
            }
        ranked(t, found)
    }.getOrDefault(emptyList())

    /** Same song: similar title and artist, and length within 4 s (when known). */
    private fun matches(t: Track, title: String, artist: String, ms: Long): Boolean {
        fun norm(s: String) = LrcLib.cleanTitle(s).lowercase().filter(Char::isLetterOrDigit)
        val a = norm(t.title)
        val b = norm(title)
        val titleOk = a.isNotEmpty() && (a == b || a.startsWith(b) || b.startsWith(a))
        val artistOk = norm(t.artist.substringBefore(",")).let { x ->
            val y = norm(artist)
            x.isNotEmpty() && (y.contains(x) || x.contains(y))
        }
        val lengthOk = t.durationMs <= 0 || ms <= 0 || abs(t.durationMs - ms) <= 4000
        return titleOk && artistOk && lengthOk
    }

    /** Compares two covers at 8×8: same artwork if the average colour difference is small. */
    private fun sameArtwork(a: Bitmap, b: Bitmap): Boolean {
        fun tiny(x: Bitmap): IntArray {
            val readable = if (x.config == Bitmap.Config.HARDWARE) x.copy(Bitmap.Config.ARGB_8888, false) else x
            val s = Bitmap.createScaledBitmap(readable, 8, 8, true)
            return IntArray(64).also { s.getPixels(it, 0, 8, 0, 0, 8, 8) }
        }
        val pa = tiny(a)
        val pb = tiny(b)
        var diff = 0L
        for (i in 0 until 64) {
            for (shift in intArrayOf(16, 8, 0)) diff += abs(((pa[i] shr shift) and 0xFF) - ((pb[i] shr shift) and 0xFF))
        }
        return diff / (64 * 3) < 28
    }

    /** Decodes at most MAX_SIDE px on the long side, with smaller copies for smooth scaling. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { it.setHasMipMap(true) }
    }

    private fun get(url: String): String? = request(url)?.toString(Charsets.UTF_8)
    private fun download(url: String): ByteArray? = request(url)

    private fun request(url: String): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", AGENT)
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != 200) return null
            val len = conn.contentLengthLong
            if (len > 10_000_000) throw IOException("too big")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    // ---- Fetching ahead: the next song's sharper cover, so it changes over in one go ----

    private class Ahead(val bitmap: Bitmap, val source: String, val at: Long)
    private val ahead = java.util.concurrent.ConcurrentHashMap<String, Ahead>()
    private fun aheadKey(title: String, artist: String) =
        LrcLib.cleanTitle(title).lowercase() + "|" + artist.substringBefore(",").trim().lowercase()

    /**
     * Finds the next song's full-size cover from its title and artist (all a
     * queue tells us). It's checked against the music app's own copy when the
     * song starts, like any other. At most two are kept, for ten minutes.
     */
    suspend fun prefetch(title: String, artist: String) = withContext(Dispatchers.IO) {
        val key = aheadKey(title, artist)
        val now = System.currentTimeMillis()
        ahead.entries.removeAll { now - it.value.at > 10 * 60_000 }
        if (ahead.containsKey(key)) return@withContext
        val t = Track(title, artist, "", 0, null)
        val candidates = sequence {
            itunes(t).firstOrNull()?.let { yield("Apple" to it) }
            deezer(t).firstOrNull()?.let { yield("Deezer" to it) }
        }
        for ((source, url) in candidates) {
            val bmp = runCatching { download(url)?.let(::decode) }.getOrNull() ?: continue
            ahead[key] = Ahead(bmp, source, now)
            while (ahead.size > 2) ahead.entries.minByOrNull { it.value.at }?.let { ahead.remove(it.key) }
            return@withContext
        }
    }

    /**
     * A photo of the artist (Deezer's, 1000 px), for the "Artist photo"
     * background. Only the artist's name is sent; kept on disk per artist.
     * Null if there's no good match or no real photo (Deezer's grey
     * stand-in doesn't count).
     */
    suspend fun artistPhoto(artist: String, cacheDir: File): Bitmap? = withContext(Dispatchers.IO) {
        val name = artist.substringBefore(",").substringBefore(" feat").substringBefore(" & ").trim()
        if (name.isEmpty()) return@withContext null
        val dir = File(cacheDir, "artist").apply { mkdirs() }
        val file = File(dir, hash(name.lowercase()) + ".jpg")
        if (file.exists()) decode(file.readBytes())?.let { return@withContext it }
        val url = runCatching {
            val body = get("https://api.deezer.com/search/artist?q=${enc(name)}&limit=5") ?: return@runCatching null
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
            (0 until data.length()).map(data::getJSONObject)
                .firstOrNull { norm(it.optString("name")) == norm(name) }
                ?.optString("picture_xl")
                // No photo: Deezer's stand-in has an empty image id ("/artist//").
                ?.takeIf { it.isNotBlank() && !it.contains("/artist//") }
        }.getOrNull() ?: return@withContext null
        val bmp = runCatching { download(url)?.let(::decode) }.getOrNull() ?: return@withContext null
        runCatching { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
        bmp
    }

    /** A cover saved earlier for this song key, if any (e.g. for sharing a starred line). */
    fun cached(key: String, cacheDir: File): Bitmap? {
        val f = File(File(cacheDir, "art"), hash(key) + ".jpg")
        return if (f.exists()) decode(f.readBytes()) else null
    }

    /** Keeps the newest 150 saved covers (roughly 50-80 MB at most). */
    private fun trim(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(150).forEach { it.delete() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
