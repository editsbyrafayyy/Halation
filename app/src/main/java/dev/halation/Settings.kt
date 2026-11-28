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

/**
 * How often the glass is redrawn: at rest (just the rain), and while
 * something moves (lines changing, a song changing). The display runs at 60 Hz
 * except in Smooth. Paused, it's always slower still.
 */
enum class Pace(val label: String, val rest: Int, val motion: Int) {
    Saver("Battery", 20, 30),
    Balanced("Balanced", 30, 60),
    Smooth("Smooth", 60, 120),
}

/** The lyric font (the app itself always uses Unbounded). All are SIL Open Font License, bundled. */
enum class LyricFont(val label: String, val res: Int, val minWeight: Int, val maxWeight: Int) {
    Unbounded("Unbounded", R.font.unbounded, 200, 900),
    Outfit("Outfit", R.font.outfit, 100, 900),
    Playfair("Playfair", R.font.playfair, 400, 900),
    Caveat("Handwritten", R.font.caveat, 400, 700),
}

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
    // (Was a 60/120 switch called "smooth": 120 carries over as Smooth.)
    var paceIndex by int("pace", if (prefs.getBoolean("smooth", false)) Pace.Smooth.ordinal else Pace.Balanced.ordinal)
    var fontIndex by int("font", LyricFont.Unbounded.ordinal)
    var leftAlign by bool("leftAlign", false)
    /** Shrink into a small floating window when you leave the app while music plays. */
    var pipOnLeave by bool("pipOnLeave", false)
    /** A gentle colour shift with the time of day (cooler at night, warmer at dusk). */
    var dayTone by bool("dayTone", true)
    /** Pick the weather to suit each cover. */
    var autoLook by bool("autoLook", false)
    /** The weather outside (rough location, Open-Meteo). */
    var liveWeather by bool("liveWeather", false)
    /** The rain picks up with the music's loudness. */
    var musicRain by bool("musicRain", false)
    /** Use the lightest settings while the phone's battery saver is on. */
    var followSaver by bool("followSaver", true)
    var keepAwake by bool("keepAwake", true)
    var backdropIndex by int("backdrop", BackdropStyle.Poster.ordinal)
    var sharperCovers by bool("sharperCovers", true)
    var qualityIndex by int("quality", Quality.Auto.ordinal)
    var romanize by bool("romanize", false)
    /** Double-tap the left/right side to jump 10 s (off: double-taps are easy to make by accident). */
    var doubleTapSeek by bool("doubleTapSeek", false)
    /** The small health readout (fps, temperature...) at the top of settings. */
    var showReadout by bool("showReadout", false)
    var hintShown by bool("hintShown", false)

    var weather: Weather
        get() = Weather.entries.getOrElse(weatherIndex) { Weather.Rain }
        set(v) { weatherIndex = v.ordinal }
    var backdrop: BackdropStyle
        get() = BackdropStyle.entries.getOrElse(backdropIndex) { BackdropStyle.Poster }
        set(v) { backdropIndex = v.ordinal }
    var font: LyricFont
        get() = LyricFont.entries.getOrElse(fontIndex) { LyricFont.Unbounded }
        set(v) { fontIndex = v.ordinal }
    var pace: Pace
        get() = Pace.entries.getOrElse(paceIndex) { Pace.Balanced }
        set(v) { paceIndex = v.ordinal }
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
