package dev.halation

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * @property x, y how far the phone is tilted from the way you're holding it,
 *   roughly -1..1 on each axis. Whatever angle you hold it at slowly becomes
 *   "neutral", so only movement registers, not posture (for the parallax).
 * @property lean which way is really down on the screen, as a slope: 0 = straight
 *   down, + = toward the right edge (about -0.5..0.5). Changes slowly, like water
 *   would: the rain runs along it.
 */
class TiltState(val x: Float, val y: Float, val lean: Float)

/** Reads the gravity sensor, only while the app is on screen. */
@Composable
fun rememberTilt(): State<TiltState> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(TiltState(0f, 0f, 0f)) }

    LifecycleResumeEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
        var baseX = Float.NaN
        var baseY = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val gx = e.values[0] / SensorManager.GRAVITY_EARTH
                val gy = e.values[1] / SensorManager.GRAVITY_EARTH
                if (baseX.isNaN()) { baseX = gx; baseY = gy }
                // Drift the neutral pose toward the current one (a few seconds).
                baseX += (gx - baseX) * 0.02f
                baseY += (gy - baseY) * 0.02f
                val tx = (-(gx - baseX) * 3f).coerceIn(-1f, 1f)
                val ty = ((gy - baseY) * 3f).coerceIn(-1f, 1f)
                // Which way is down, on the screen (x right, y down). Lying flat
                // there's no "down" on the glass: drift back to straight down.
                val downX = -gx
                val downY = gy
                val slope = if (downY > 0.3f) (downX / downY).coerceIn(-0.5f, 0.5f) else 0f
                // Smooth out sensor jitter; the lean changes over about a second.
                val old = tilt.value
                tilt.value = TiltState(
                    old.x + (tx - old.x) * 0.35f,
                    old.y + (ty - old.y) * 0.35f,
                    old.lean + (slope - old.lean) * 0.04f,
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        // ~30 updates a second is plenty for a slow parallax, and lighter on the battery.
        gravity?.let { sensors.registerListener(listener, it, 33_000) }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    return tilt
}
