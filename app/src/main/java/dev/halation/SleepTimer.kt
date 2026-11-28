package dev.halation

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pauses the music after a while, or at the end of the current song.
 * Tapping the button steps through: off → 15 → 30 → 60 min → end of song → off.
 * Runs on the main thread; lasts as long as Halation is open (in front or behind).
 */
class SleepTimer(private val player: NowPlaying) {
    enum class Mode { Off, Minutes, EndOfSong }

    var mode by mutableStateOf(Mode.Off); private set
    /** When it fires (uptime ms), for Minutes mode. */
    var endsAt by mutableLongStateOf(0L); private set
    private var minutes = 0
    private var songKey: String? = null

    private val main = Handler(Looper.getMainLooper())
    private val fire = Runnable { player.pause(); cancel() }
    private val watchSong = object : Runnable {
        override fun run() {
            val t = player.track
            // The song changed (or ended): stop the music now.
            if (t == null || t.key != songKey) { player.pause(); cancel(); return }
            // Close to the end: pause just before the next song starts.
            val left = t.durationMs - player.positionMs()
            if (t.durationMs > 0 && left in 0..600) {
                main.postDelayed({ player.pause(); cancel() }, (left - 150).coerceAtLeast(0))
                return
            }
            main.postDelayed(this, 500)
        }
    }

    /** Next option in the cycle. */
    fun cycle() {
        when {
            mode == Mode.Off -> start(15)
            mode == Mode.Minutes && minutes == 15 -> start(30)
            mode == Mode.Minutes && minutes == 30 -> start(60)
            mode == Mode.Minutes -> endOfSong()
            else -> cancel()
        }
    }

    private fun start(min: Int) {
        main.removeCallbacksAndMessages(null)
        minutes = min
        mode = Mode.Minutes
        endsAt = SystemClock.uptimeMillis() + min * 60_000L
        main.postAtTime(fire, endsAt)
    }

    private fun endOfSong() {
        main.removeCallbacksAndMessages(null)
        mode = Mode.EndOfSong
        songKey = player.track?.key
        main.post(watchSong)
    }

    fun cancel() {
        main.removeCallbacksAndMessages(null)
        mode = Mode.Off
    }

    /** Short label for the button. */
    fun label(nowMs: Long): String = when (mode) {
        Mode.Off -> "Sleep"
        Mode.EndOfSong -> "Sleep · end of song"
        Mode.Minutes -> "Sleep · ${((endsAt - nowMs) / 60_000L + 1).coerceAtLeast(1)} min"
    }
}
