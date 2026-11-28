package dev.halation

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.View
import android.widget.RemoteViews
import java.io.File
import java.lang.ref.WeakReference
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Being an enabled notification listener is the permission that lets
 * Halation see media sessions (MediaSessionManager.getActiveSessions());
 * we never read notifications.
 *
 * Android keeps this service running while access is on, so when there's a
 * home-screen widget it also follows the music in the background to keep the
 * widget current (song, cover, play/pause). With no widget it does nothing.
 */
class MediaListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private var sessions: MediaSessionManager? = null
    private var watched: MediaController? = null
    private val self get() = ComponentName(this, MediaListener::class.java)

    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = push()
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            push()
            if (state?.state != PlaybackState.STATE_PLAYING) rescan()  // another app may have started
        }
        override fun onSessionDestroyed() = rescan()
    }

    override fun onListenerConnected() {
        instance = WeakReference(this)
        startWatching()
    }

    override fun onListenerDisconnected() = stopWatching()

    override fun onDestroy() {
        stopWatching()
        super.onDestroy()
    }

    /** Starts following the music, if there's a widget to keep up to date. */
    fun startWatching() {
        if (sessions != null || !WidgetSync.hasWidgets(this)) return
        val sm = getSystemService(MediaSessionManager::class.java)
        try {
            sm.addOnActiveSessionsChangedListener(changed, self, main)
            sessions = sm
            rescan()
        } catch (e: SecurityException) {
            sessions = null
        }
    }

    fun stopWatching() {
        sessions?.removeOnActiveSessionsChangedListener(changed)
        sessions = null
        watched?.unregisterCallback(callback)
        watched = null
    }

    private fun rescan() {
        val sm = sessions ?: return
        follow(runCatching { sm.getActiveSessions(self) }.getOrDefault(emptyList()))
    }

    private fun follow(list: List<MediaController>) {
        val best = chooseController(list)
        if (best?.sessionToken != watched?.sessionToken) {
            watched?.unregisterCallback(callback)
            watched = best
            best?.registerCallback(callback, main)
        }
        push()
    }

    private fun push() {
        if (!WidgetSync.hasWidgets(this)) { stopWatching(); return }
        val c = watched
        WidgetSync.update(this, trackOf(c?.metadata), c?.playbackState?.state == PlaybackState.STATE_PLAYING, line = null, fromApp = false)
    }

    companion object {
        var instance: WeakReference<MediaListener>? = null; private set
    }
}

/** The home-screen widget. Drawing happens in WidgetSync; this answers the system and the button. */
class NowPlayingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetSync.redraw(context)
        MediaListener.instance?.get()?.startWatching()
    }

    override fun onEnabled(context: Context) {
        MediaListener.instance?.get()?.startWatching()
    }

    override fun onDisabled(context: Context) {
        MediaListener.instance?.get()?.stopWatching()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_PLAY_PAUSE) return
        val sessions = context.getSystemService(MediaSessionManager::class.java)
        val c = runCatching {
            chooseController(sessions.getActiveSessions(ComponentName(context, MediaListener::class.java)))
        }.getOrNull()
        // No access yet, or nothing to control. (Android doesn't let a widget
        // button open an app from here; tapping the widget itself does.)
        if (c == null) return
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        if (playing) c.transportControls.pause() else c.transportControls.play()
        WidgetSync.update(context, trackOf(c.metadata), !playing, line = null, fromApp = false)
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "dev.halation.widget.PLAY_PAUSE"
    }
}

/**
 * Keeps the widget showing the current song. Called by the app while it's
 * open (with the current lyric line) and by MediaListener in the background
 * (song and play state only). Skips work when nothing changed or there's no widget.
 */
object WidgetSync {
    private var lastSignature: String? = null
    // The lyric line comes only from the app; remember which song it belongs to.
    private var line: String? = null
    private var lineKey: String? = null
    private var coverKey: String? = null
    private var cover: Bitmap? = null

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))

    fun hasWidgets(context: Context) = ids(context).isNotEmpty()

    fun update(context: Context, track: Track?, playing: Boolean, line: String?, fromApp: Boolean) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        if (fromApp) { this.line = line; lineKey = track?.key }
        val shownLine = this.line?.takeIf { track != null && lineKey == track.key }
        val signature = "${track?.key}|$playing|$shownLine|${track?.art != null}"
        if (signature == lastSignature) return
        lastSignature = signature

        if (track?.key != coverKey || (cover == null && track?.art != null)) {
            coverKey = track?.key
            cover = track?.art?.let(::rounded)
            val c = cover
            val file = coverFile(context)
            thread { runCatching { if (c != null) file.outputStream().use { c.compress(Bitmap.CompressFormat.PNG, 100, it) } else file.delete() } }
        }
        context.getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
            .putString("title", track?.title).putString("artist", track?.artist)
            .putString("line", shownLine).putBoolean("playing", playing)
            .apply()
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views(context, track?.title, track?.artist, shownLine, playing, cover))
    }

    /** Draws the last known state (e.g. after a reboot or when a widget is added). */
    fun redraw(context: Context) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        val p = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
        val saved = cover ?: runCatching { coverFile(context).takeIf(File::exists)?.let { BitmapFactory.decodeFile(it.path) } }.getOrNull()
        AppWidgetManager.getInstance(context).updateAppWidget(
            ids,
            views(context, p.getString("title", null), p.getString("artist", null), p.getString("line", null), p.getBoolean("playing", false), saved),
        )
    }

    private fun views(context: Context, title: String?, artist: String?, line: String?, playing: Boolean, cover: Bitmap?): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_now_playing)
        v.setTextViewText(R.id.widget_title, title ?: "Halation")
        v.setTextViewText(R.id.widget_artist, artist ?: "Play something on Spotify")
        if (line.isNullOrBlank()) v.setViewVisibility(R.id.widget_line, View.GONE)
        else { v.setViewVisibility(R.id.widget_line, View.VISIBLE); v.setTextViewText(R.id.widget_line, line) }
        if (cover != null) v.setImageViewBitmap(R.id.widget_cover, cover) else v.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
        v.setImageViewResource(R.id.widget_play, if (playing) R.drawable.ic_pause else R.drawable.ic_play)

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.widget_root, open)
        val toggle = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, NowPlayingWidget::class.java).setAction(NowPlayingWidget.ACTION_PLAY_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.widget_play, toggle)
        return v
    }

    private fun coverFile(context: Context) = File(context.filesDir, "widget-cover.png")

    /** The cover, small (widgets have a tight memory budget) with rounded corners. */
    private fun rounded(src: Bitmap): Bitmap {
        val size = 168
        val readable = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(readable, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = size / max(1, minOf(readable.width, readable.height)).toFloat()
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate((size - readable.width * scale) / 2f, (size - readable.height * scale) / 2f)
        })
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(out).drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 22f, 22f, paint)
        return out
    }
}
