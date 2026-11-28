package dev.halation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * How loud the music is right now, for "Rain follows the music" (off unless
 * turned on). Read from what the phone is playing (Android's Visualizer on
 * the sound output, not the microphone), as one loudness number 15 times a
 * second: no audio is kept, recorded or sent anywhere. Android still files
 * this under the "record audio" permission.
 *
 * Not Compose state, like the tilt: the glass reads it when it redraws anyway.
 */
class MusicPulse {
    /** 0..1: how loud, smoothed. */
    @Volatile var level = 0f; internal set
    /** 0..1: jumps on a sudden rise (a beat, a chorus coming in), then fades. */
    @Volatile var hit = 0f; internal set

    companion object {
        fun hasPermission(context: Context) =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

/** Listens only while the app is in front and `enabled` (and permitted). */
@Composable
fun rememberMusicPulse(context: Context, enabled: Boolean): MusicPulse {
    val pulse = remember { MusicPulse() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(enabled) {
        pulse.level = 0f; pulse.hit = 0f
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!MusicPulse.hasPermission(context)) return@repeatOnLifecycle
            // Session 0 = everything the phone plays. Some phones don't allow it: then nothing happens.
            val v = runCatching {
                Visualizer(0).apply {
                    measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                    this.enabled = true
                }
            }.getOrNull() ?: return@repeatOnLifecycle
            val m = Visualizer.MeasurementPeakRms()
            var slow = 0f
            try {
                while (true) {
                    if (v.getMeasurementPeakRms(m) == Visualizer.SUCCESS) {
                        val db = m.mRms / 100f  // millibels to decibels (0 = full scale)
                        val now = smoothstep(-42f, -8f, db)
                        pulse.level += (now - pulse.level) * 0.35f
                        slow += (now - slow) * 0.05f
                        pulse.hit = if (now - slow > 0.16f) 1f else max(0f, pulse.hit * 0.86f)
                    }
                    delay(66)
                }
            } finally {
                pulse.level = 0f; pulse.hit = 0f
                runCatching { v.enabled = false; v.release() }
            }
        }
    }
    return pulse
}
