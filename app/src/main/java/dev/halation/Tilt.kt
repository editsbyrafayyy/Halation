package dev.halation

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * How far the phone is tilted from the way you're holding it, roughly -1..1
 * on each axis. Whatever angle you hold it at slowly becomes "neutral", so only
 * movement registers, not posture.
 *
 * Uses the gravity sensor. Listens only while the app is on screen.
 */
@Composable
fun rememberTilt(): State<Offset> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }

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
                baseX += (gx - baseX) * 0.01f
                baseY += (gy - baseY) * 0.01f
                val tx = (-(gx - baseX) * 3f).coerceIn(-1f, 1f)
                val ty = ((gy - baseY) * 3f).coerceIn(-1f, 1f)
                // Smooth out sensor jitter.
                val old = tilt.value
                tilt.value = Offset(old.x + (tx - old.x) * 0.2f, old.y + (ty - old.y) * 0.2f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        gravity?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onPauseOrDispose { sensors.unregisterListener(listener) }
    }
    return tilt
}
