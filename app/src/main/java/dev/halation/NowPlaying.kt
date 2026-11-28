package dev.halation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/**
 * Exists only so Android lets us see media sessions. Being an enabled
 * notification listener is the permission that unlocks
 * MediaSessionManager.getActiveSessions(). We never read notifications.
 */
class MediaListener : NotificationListenerService()

data class Track(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val art: Bitmap?,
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

    /** Playing Spotify > anything playing > paused Spotify > anything. */
    private fun pick(list: List<MediaController>) {
        fun playing(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING
        val best = list.firstOrNull { it.packageName == SPOTIFY && playing(it) }
            ?: list.firstOrNull(::playing)
            ?: list.firstOrNull { it.packageName == SPOTIFY }
            ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = best
        best?.registerCallback(callback, main)
        readMetadata(best?.metadata)
        readState(best?.playbackState)
    }

    private fun readMetadata(m: MediaMetadata?) {
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (m == null || title.isEmpty()) { track = null; return }
        val next = Track(
            title = title,
            artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty(),
            album = m.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION),
            art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
        )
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

    private companion object {
        const val SPOTIFY = "com.spotify.music"
    }
}
