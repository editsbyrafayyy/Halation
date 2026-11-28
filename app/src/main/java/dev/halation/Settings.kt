package dev.halation

import android.content.Context
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** What's falling outside the glass. `id` is what the shader gets. */
enum class Weather(val id: Float, val label: String) {
    Rain(0f, "Rain"), Snow(1f, "Snow"), Mist(2f, "Mist"), None(3f, "None"),
}

/** A ready-made look: one tap sets the weather and glass together. */
class Preset(val name: String, val weather: Weather, val intensity: Float, val frost: Float, val lightning: Boolean)

val PRESETS = listOf(
    Preset("Rain", Weather.Rain, 0.7f, 0.75f, false),
    Preset("Drizzle", Weather.Rain, 0.35f, 0.6f, false),
    Preset("Storm", Weather.Rain, 1f, 0.7f, true),
    Preset("Misted", Weather.Mist, 0.6f, 0.9f, false),
    Preset("Snowfall", Weather.Snow, 0.6f, 0.8f, false),
    Preset("Clear", Weather.None, 0f, 0f, false),
)

/** Quality: automatic (follows phone temperature) or fixed. */
enum class Quality(val label: String) { Auto("Auto"), High("High"), Balanced("Balanced"), Low("Low") }

/**
 * Every setting, saved on the phone as it changes. Reading one from Compose
 * redraws whatever uses it when it changes.
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("halation", Context.MODE_PRIVATE)
    private val offsets = context.getSharedPreferences("halation-offsets", Context.MODE_PRIVATE)

    var weatherIndex by int("weather", 0)
    var intensity by float("rain", 0.7f)
    var frost by float("frost", 0.75f)
    var lightning by bool("lightning", false)
    var bulge by float("bulge", 0.3f)
    var grain by float("grain", 0.5f)
    var halation by float("halation", 0.5f)
    /** Default lyric timing for every song (ms, + = lyrics later). */
    var syncOffset by int("syncOffset", 0)
    var weight by int("weight", 700)
    var textScale by float("textScale", 1f)
    var smooth by bool("smooth", false)          // 120 fps
    var keepAwake by bool("keepAwake", true)
    var backdropIndex by int("backdrop", BackdropStyle.Poster.ordinal)
    var sharperCovers by bool("sharperCovers", true)
    var qualityIndex by int("quality", Quality.Auto.ordinal)
    var romanize by bool("romanize", false)
    var hintShown by bool("hintShown", false)

    var weather: Weather
        get() = Weather.entries.getOrElse(weatherIndex) { Weather.Rain }
        set(v) { weatherIndex = v.ordinal }
    var backdrop: BackdropStyle
        get() = BackdropStyle.entries.getOrElse(backdropIndex) { BackdropStyle.Poster }
        set(v) { backdropIndex = v.ordinal }
    var quality: Quality
        get() = Quality.entries.getOrElse(qualityIndex) { Quality.Auto }
        set(v) { qualityIndex = v.ordinal }

    fun apply(p: Preset) {
        weather = p.weather; intensity = p.intensity; frost = p.frost; lightning = p.lightning
    }

    fun matches(p: Preset) = weather == p.weather && kotlin.math.abs(intensity - p.intensity) < 0.01f &&
        kotlin.math.abs(frost - p.frost) < 0.01f && lightning == p.lightning

    // ---- Per-song timing: songs differ, so each remembers its own ----

    private val offsetVersion = mutableIntStateOf(0)  // bumps when any song's offset changes

    /** This song's timing offset, or the default if it has none. */
    fun offsetFor(key: String?): Int {
        offsetVersion.intValue  // read, so callers update when it changes
        if (key == null) return syncOffset
        val saved = offsets.getInt(key, Int.MIN_VALUE)
        return if (saved == Int.MIN_VALUE) syncOffset else saved
    }

    fun setOffsetFor(key: String, ms: Int) {
        offsets.edit().putInt(key, ms).apply()
        offsetVersion.intValue++
    }

    // ---- Saved-state helpers ----

    private fun float(key: String, def: Float) = object : ReadWriteProperty<Any?, Float> {
        val state = mutableFloatStateOf(prefs.getFloat(key, def))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.floatValue
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) {
            state.floatValue = value; prefs.edit().putFloat(key, value).apply()
        }
    }

    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any?, Int> {
        val state = mutableIntStateOf(prefs.getInt(key, def))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.intValue
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            state.intValue = value; prefs.edit().putInt(key, value).apply()
        }
    }

    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        val state = mutableStateOf(prefs.getBoolean(key, def))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            state.value = value; prefs.edit().putBoolean(key, value).apply()
        }
    }
}
