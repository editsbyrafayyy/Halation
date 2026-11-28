package dev.halation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/** Playing Spotify > anything playing > paused Spotify > anything. */
fun chooseController(list: List<MediaController>): MediaController? {
    fun playing(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING
    return list.firstOrNull { it.packageName == SPOTIFY && playing(it) }
        ?: list.firstOrNull(::playing)
        ?: list.firstOrNull { it.packageName == SPOTIFY }
        ?: list.firstOrNull()
}

private const val SPOTIFY = "com.spotify.music"

/** The song described by a media session's metadata, or null if there's none. */
fun trackOf(m: MediaMetadata?): Track? {
    val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
    if (m == null || title.isEmpty()) return null
    return Track(
        title = title,
        artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty(),
        album = m.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION),
        art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
        artUri = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: m.getString(MediaMetadata.METADATA_KEY_ART_URI),
    )
}

data class Track(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val art: Bitmap?,
    /** Where the music app says the cover can be fetched (sometimes a bigger copy), if anywhere. */
    val artUri: String? = null,
) {
    /** Same song = same key, even if the cover arrives a moment later. */
    val key get() = "$title|$artist|$album|$durationMs"
}

/**
 * Follows whatever is playing (Spotify first) through Android's media sessions.
 * Exposes Compose state, plus the playback position and transport controls.
 * Everything runs on the main thread.
 */
class NowPlaying(private val context: Context) {
    var hasAccess by mutableStateOf(false); private set
    var track by mutableStateOf<Track?>(null); private set
    var isPlaying by mutableStateOf(false); private set

    /**
     * Extra buttons the music app publishes with its media controls (Spotify's
     * notification shows like / shuffle / repeat this way). Ours to show and press.
     */
    var customActions by mutableStateOf<List<PlaybackState.CustomAction>>(emptyList()); private set
    /** The next song in the queue, if the music app shares its queue. */
    var upNext by mutableStateOf<String?>(null); private set
    /** The same, as title and artist (to fetch its lyrics ahead of time). */
    var nextTitle by mutableStateOf<String?>(null); private set
    var nextArtist by mutableStateOf<String?>(null); private set
    var queueSize by mutableStateOf(0); private set
    /** One song in the queue (as the music app shares it). */
    class QueueEntry(val id: Long, val title: String, val artist: String, val icon: android.graphics.Bitmap?, val iconUri: android.net.Uri?)
    /** The whole queue, earlier songs included, and which one is playing (its id, or -1). */
    var queue by mutableStateOf<List<QueueEntry>>(emptyList()); private set
    var activeQueueId by mutableStateOf(-1L); private set
    /** The queue's name, when the app gives one (a playlist, an album, "Liked Songs"). */
    var queueTitle by mutableStateOf<String?>(null); private set
    /** Which app we're following, e.g. com.spotify.music. */
    var source by mutableStateOf<String?>(null); private set

    // Position is reported as "it was X ms at time T, moving at speed S";
    // we extrapolate from that, so it is smooth between updates.
    private var anchorPos = 0L
    private var anchorTime = 0L
    private var speed = 1f

    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, MediaListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var watching = false

    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { pick(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = readMetadata(metadata)
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            readState(state)
            // A different app may have started playing.
            if (state?.state != PlaybackState.STATE_PLAYING) refresh()
        }
        override fun onSessionDestroyed() = refresh()
        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = readQueue()
    }

    /** Re-checks permission and re-picks the session. Call on resume. */
    fun refresh() {
        hasAccess = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
        if (!hasAccess) { release(); return }
        try {
            if (!watching) {
                sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
                watching = true
            }
            pick(sessions.getActiveSessions(listener))
        } catch (e: SecurityException) {
            hasAccess = false
            release()
        }
    }

    fun release() {
        if (watching) sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        watching = false
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun pick(list: List<MediaController>) {
        val best = chooseController(list)
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = best
        source = best?.packageName
        best?.registerCallback(callback, main)
        readMetadata(best?.metadata)
        readState(best?.playbackState)
        readQueue()
    }

    private fun readQueue() {
        val c = controller
        val q = c?.queue.orEmpty()
        queueSize = q.size
        val active = c?.playbackState?.activeQueueItemId ?: -1
        activeQueueId = active
        queueTitle = c?.queueTitle?.toString()?.takeIf(String::isNotBlank)
        // Only rebuilt when the songs change (this runs on every play, pause and seek).
        if (q.size != queue.size || q.indices.any { q[it].queueId != queue[it].id }) {
            queue = q.map {
                val d = it.description
                QueueEntry(
                    it.queueId, d.title?.toString().orEmpty(), d.subtitle?.toString().orEmpty(),
                    d.iconBitmap, d.iconUri,
                )
            }
        }
        val at = q.indexOfFirst { it.queueId == active }
        val next = q.getOrNull(at + 1)?.takeIf { at >= 0 }?.description
        nextTitle = next?.title?.toString()?.takeIf(String::isNotBlank)
        nextArtist = next?.subtitle?.toString()?.takeIf(String::isNotBlank)
        upNext = listOfNotNull(nextTitle, nextArtist).joinToString(" · ").ifBlank { null }
    }

    private fun readMetadata(m: MediaMetadata?) {
        val next = trackOf(m)
        if (next == null) { track = null; return }
        val old = track
        // Apps often send the cover in a second update; don't treat that as a new song.
        if (old != null && old.key == next.key && (next.art == null || next.art === old.art)) return
        track = next
    }

    private fun readState(s: PlaybackState?) {
        isPlaying = s?.state == PlaybackState.STATE_PLAYING
        anchorPos = s?.position ?: 0L
        anchorTime = s?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime()
        speed = s?.playbackSpeed?.takeIf { it > 0f } ?: 1f
        customActions = s?.customActions.orEmpty()
        readQueue()
    }

    fun sendCustomAction(a: PlaybackState.CustomAction) =
        controller?.transportControls?.sendCustomAction(a, a.extras)

    /** A custom action's icon, from the music app's own resources. */
    fun iconFor(a: PlaybackState.CustomAction): Drawable? {
        val pkg = controller?.packageName ?: return null
        return try {
            context.packageManager.getResourcesForApplication(pkg).getDrawable(a.icon, null)
        } catch (e: Exception) {
            null
        }
    }

    /** Plays (if paused), e.g. when starting to sync lyrics. */
    fun play() {
        if (!isPlaying) playPause()
    }

    /** Pauses whatever we're following (used by the sleep timer). */
    fun pause() {
        controller?.transportControls?.pause()
        isPlaying = false
    }

    /** Where the song is right now, in ms. */
    fun positionMs(): Long =
        if (!isPlaying) anchorPos
        else anchorPos + ((SystemClock.elapsedRealtime() - anchorTime) * speed).toLong()

    /**
     * Updates our state straight away instead of waiting for the music app to
     * confirm (which can take a few hundred ms and makes the button feel slow).
     * The app's real state arrives shortly after and overrides this.
     */
    fun playPause() {
        val c = controller?.transportControls ?: return
        val now = positionMs()
        anchorPos = now
        anchorTime = SystemClock.elapsedRealtime()
        if (isPlaying) c.pause() else c.play()
        isPlaying = !isPlaying
    }
    /** Jumps to `ms`; like playPause, our position updates straight away. */
    fun seekTo(ms: Long) {
        val c = controller?.transportControls ?: return
        val target = ms.coerceAtLeast(0)
        c.seekTo(target)
        anchorPos = target
        anchorTime = SystemClock.elapsedRealtime()
    }

    /** Play a song from the queue. */
    fun playQueueItem(id: Long) = controller?.transportControls?.skipToQueueItem(id)
    fun next() = controller?.transportControls?.skipToNext()
    fun previous() = controller?.transportControls?.skipToPrevious()

    /** Opens the system screen where the user grants notification access to Halation. */
    fun openAccessSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())
        val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val chosen = if (intent.resolveActivity(context.packageManager) != null) intent else fallback
        context.startActivity(chosen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** App info screen: where "Allow restricted settings" lives for sideloaded apps. */
    fun openAppInfo() {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

}
