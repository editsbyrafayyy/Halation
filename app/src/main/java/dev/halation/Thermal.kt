package dev.halation

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Watches how warm the phone is, and picks a quality level for the glass:
 *   0 = full, 1 = lighter (fewer blur samples, at most 30 fps at rest),
 *   2 = lightest (pre-blurred frost, 20 fps at rest, 30 while lines move).
 *
 * Uses Android's thermal headroom (how close the phone is to slowing itself
 * down: 1.0 = throttling) when the phone reports it, and battery temperature
 * otherwise. Levels step down early (a warm phone in the hand is the problem,
 * not only a throttling one) and step back up only once clearly cooler, so
 * they don't flap back and forth.
 *
 * Also notices the phone's battery saver.
 */
class ThermalMonitor(private val context: Context) {
    /** Thermal headroom forecast for 10 s ahead; NaN if the phone doesn't report it. */
    var headroom by mutableFloatStateOf(Float.NaN); private set
    /** Battery temperature in °C (NaN if unknown). */
    var batteryTemp by mutableFloatStateOf(Float.NaN); private set
    /** The automatic quality level, 0..2. */
    var level by mutableIntStateOf(0); private set
    /** The phone's battery saver is on. */
    var saver by mutableStateOf(false); private set

    private val power = context.getSystemService(PowerManager::class.java)

    /** Checks every few seconds while running (call from a LaunchedEffect). */
    suspend fun run() {
        while (true) {
            sample()
            delay(5000)
        }
    }

    private fun sample() {
        headroom = power.getThermalHeadroom(10).takeIf { it.isFinite() && it > 0f } ?: Float.NaN
        // The battery broadcast is "sticky": reading it doesn't need a receiver.
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryTemp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.div(10f) ?: Float.NaN

        saver = power.isPowerSaveMode

        val h = headroom
        val t = batteryTemp
        level = when {
            h.isFinite() -> step(level, h, up1 = 0.62f, up2 = 0.78f, down1 = 0.52f, down2 = 0.68f)
            t.isFinite() -> step(level, t, up1 = 38f, up2 = 41f, down1 = 36.5f, down2 = 39.5f)
            else -> 0
        }
    }

    /** Raise to 1 at `up1`, 2 at `up2`; drop from 2 below `down2`, from 1 below `down1`. */
    private fun step(now: Int, v: Float, up1: Float, up2: Float, down1: Float, down2: Float): Int = when {
        v >= up2 -> 2
        v >= up1 -> if (now == 2 && v >= down2) 2 else 1
        now == 2 && v >= down2 -> 2
        now >= 1 && v >= down1 -> 1
        else -> 0
    }
}
