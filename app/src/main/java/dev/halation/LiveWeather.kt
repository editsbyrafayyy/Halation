package dev.halation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/** The weather on the glass right now: from the settings, the cover, or the sky outside. */
class Look(val weather: Weather, val intensity: Float, val frost: Float, val lightning: Boolean)

/**
 * The weather outside, for "Live weather" (off unless turned on).
 *
 * Uses the phone's rough location (network-based, city-level), rounded to one
 * decimal place (about 10 km) before it leaves the phone, and asks Open-Meteo
 * (free, no account, no key). Nothing else is sent.
 */
object LiveWeather {
    private const val AGENT = "Halation/0.1 (Android music companion)"

    /** What the sky is doing, as glass weather, and in words ("light rain"). */
    class Sky(val weather: Weather, val intensity: Float, val lightning: Boolean, val label: String)

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun now(context: Context): Sky? {
        if (!hasPermission(context)) return null
        val loc = location(context) ?: return null
        val lat = "%.1f".format(Locale.US, loc.latitude)
        val lon = "%.1f".format(Locale.US, loc.longitude)
        return withContext(Dispatchers.IO) {
            runCatching {
                val body = get(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code,precipitation"
                ) ?: return@runCatching null
                val cur = JSONObject(body).getJSONObject("current")
                skyFor(cur.getInt("weather_code"))
            }.getOrNull()
        }
    }

    /** WMO weather codes (what Open-Meteo reports) as weather on the glass. */
    fun skyFor(code: Int): Sky = when (code) {
        0 -> Sky(Weather.None, 0f, false, "clear sky")
        1 -> Sky(Weather.None, 0f, false, "mostly clear")
        2 -> Sky(Weather.Mist, 0.3f, false, "partly cloudy")
        3 -> Sky(Weather.Mist, 0.5f, false, "overcast")
        45, 48 -> Sky(Weather.Mist, 0.85f, false, "fog")
        51 -> Sky(Weather.Rain, 0.25f, false, "light drizzle")
        53 -> Sky(Weather.Rain, 0.35f, false, "drizzle")
        55, 56, 57 -> Sky(Weather.Rain, 0.45f, false, "heavy drizzle")
        61 -> Sky(Weather.Rain, 0.55f, false, "light rain")
        63, 66 -> Sky(Weather.Rain, 0.7f, false, "rain")
        65, 67 -> Sky(Weather.Rain, 0.9f, false, "heavy rain")
        71, 77 -> Sky(Weather.Snow, 0.4f, false, "light snow")
        73 -> Sky(Weather.Snow, 0.6f, false, "snow")
        75 -> Sky(Weather.Snow, 0.85f, false, "heavy snow")
        80 -> Sky(Weather.Rain, 0.6f, false, "showers")
        81 -> Sky(Weather.Rain, 0.8f, false, "heavy showers")
        82 -> Sky(Weather.Rain, 1f, false, "violent showers")
        85 -> Sky(Weather.Snow, 0.6f, false, "snow showers")
        86 -> Sky(Weather.Snow, 0.9f, false, "heavy snow showers")
        95 -> Sky(Weather.Rain, 0.9f, true, "thunderstorm")
        96, 99 -> Sky(Weather.Rain, 1f, true, "thunderstorm with hail")
        else -> Sky(Weather.Rain, 0.5f, false, "unsettled")
    }

    /** The last rough location the phone knows, or a fresh one (within 10 s). (Permission checked by the caller.) */
    @SuppressLint("MissingPermission")
    private suspend fun location(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val known = providers.mapNotNull { p ->
            runCatching { if (lm.isProviderEnabled(p) || p == LocationManager.PASSIVE_PROVIDER) lm.getLastKnownLocation(p) else null }.getOrNull()
        }.maxByOrNull { it.time }
        // An hour old is fine for the weather.
        if (known != null && System.currentTimeMillis() - known.time < 3_600_000L) return known
        val provider = providers.firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return known
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val cancel = android.os.CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                runCatching {
                    lm.getCurrentLocation(provider, cancel, context.mainExecutor) { cont.resume(it) }
                }.onFailure { cont.resume(null) }
            }
        } ?: known
    }

    private fun get(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", AGENT)
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != 200) return null
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }
}
