package dev.halation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

private val TABS = listOf("Look", "Weather", "Lyrics", "App")

/**
 * Settings, as a sheet from the bottom (the dock's sliders button). Four
 * tabs so nothing is a long scroll. Drag the handle down or tap above the
 * sheet to close.
 *
 * `grade`: the current cover's colours, for the look thumbnails.
 * `testCover`: index into TestCovers while nothing is playing (-1 = off).
 */
@Composable
fun SettingsSheet(
    settings: AppSettings,
    songKey: String?,
    grade: Grade,
    testCover: Int,
    onTestCover: (Int) -> Unit,
    onJournal: () -> Unit,
    onClose: () -> Unit,
    /** What the sky outside is doing ("light rain"), when live weather has heard. */
    skyLabel: String? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxSheet = maxHeight * 0.7f
        // Above the sheet: a tap closes it.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { translationY = drag.value }
                .ignoreTouchesAtFirst()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Color.Black.copy(alpha = 0.8f))
                .pointerInput(Unit) { detectTapGestures { } }  // taps here don't reach the glass
                .navigationBarsPadding()
                .heightIn(max = maxSheet)
        ) {
            // The handle: drag down to close.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (drag.value > 90.dp.toPx()) onClose()
                                else scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.8f)) }
                            },
                        ) { change, dy ->
                            change.consume()
                            scope.launch { drag.snapTo((drag.value + dy).coerceAtLeast(0f)) }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f)))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TABS.forEachIndexed { i, name -> Tab(name, tab == i, Modifier.weight(1f)) { tab = i } }
            }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 18.dp)
            ) {
                when (tab) {
                    0 -> LookTab(settings, grade)
                    1 -> WeatherTab(settings, skyLabel)
                    2 -> LyricsTab(settings, songKey)
                    else -> AppTab(settings, songKey, testCover, onTestCover, onJournal)
                }
            }
        }
    }
}

@Composable
private fun Tab(name: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, color = Color.White.copy(alpha = if (on) 1f else 0.55f), fontSize = 13.sp)
    }
}

@Composable
private fun LookTab(settings: AppSettings, grade: Grade) {
    var weightDraft by remember { mutableFloatStateOf(settings.weight.toFloat()) }
    var sizeDraft by remember { mutableFloatStateOf(settings.textScale) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (p in PRESETS) PresetThumb(p, grade, settings.matches(p)) { settings.apply(p) }
    }
    Spacer(Modifier.height(8.dp))
    Label("Background")
    ChipRow { for (b in BackdropStyle.menu) Chip(b.label, settings.backdrop == b) { settings.backdrop = b } }
    when (settings.backdrop) {
        BackdropStyle.Auto -> Hint("Picks for each cover: a poster, a record, city lights at night, or just its colours.")
        BackdropStyle.Artist -> Hint("Asks Deezer for a photo of the artist (sends only the artist's name). The cover drifts until it arrives.")
        else -> {}
    }
    ChipRow {
        Chip("Sharper covers", settings.sharperCovers) { settings.sharperCovers = !settings.sharperCovers }
        Chip("Colour of the hour", settings.dayTone) { settings.dayTone = !settings.dayTone }
    }
    Hint("Sharper covers asks Apple or Deezer for a full-size copy of the cover (sends the song's title and artist). Colour of the hour: cooler at night, warmer at sunrise and sunset.")
    Label("Lyric font")
    ChipRow { for (f in LyricFont.entries) Chip(f.label, settings.font == f) { settings.font = f } }
    ChipRow {
        Chip("Centred", !settings.leftAlign) { settings.leftAlign = false }
        Chip("Left-aligned", settings.leftAlign) { settings.leftAlign = true }
    }
    Spacer(Modifier.height(10.dp))
    Label("Text size: ${(sizeDraft * 100).roundToInt()}%  ·  or pinch the lyrics")
    Slider(
        value = sizeDraft, onValueChange = { sizeDraft = it },
        onValueChangeFinished = { settings.textScale = (sizeDraft * 20f).roundToInt() / 20f },
        valueRange = 0.8f..1.25f, modifier = Modifier.fillMaxWidth(), colors = sliderColors(),
    )
    Label("Font weight: ${weightDraft.roundToInt()}")
    Slider(
        value = weightDraft, onValueChange = { weightDraft = it },
        onValueChangeFinished = { settings.weight = (weightDraft / 50f).roundToInt() * 50 },
        valueRange = 300f..900f, modifier = Modifier.fillMaxWidth(), colors = sliderColors(),
    )
}

@Composable
private fun WeatherTab(settings: AppSettings, skyLabel: String?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> settings.liveWeather = granted }
    val askAudio = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> settings.musicRain = granted }
    ChipRow {
        Chip("Match each cover", settings.autoLook) { settings.autoLook = !settings.autoLook }
        Chip("Live weather", settings.liveWeather) {
            when {
                settings.liveWeather -> settings.liveWeather = false
                LiveWeather.hasPermission(context) -> settings.liveWeather = true
                else -> ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
    }
    Hint(
        when {
            settings.liveWeather && skyLabel != null -> "Live: $skyLabel outside. (Rough location, rounded to about 10 km, sent to Open-Meteo.)"
            settings.liveWeather -> "Checking the sky… (Rough location, rounded to about 10 km, sent to Open-Meteo.)"
            settings.autoLook -> "Each cover brings its own weather. The choices below are used when it's off."
            else -> "Live weather follows the sky outside: uses your rough location, rounded to about 10 km, sent to Open-Meteo."
        }
    )
    ChipRow {
        Chip("Rain follows the music", settings.musicRain) {
            when {
                settings.musicRain -> settings.musicRain = false
                MusicPulse.hasPermission(context) -> settings.musicRain = true
                else -> askAudio.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    Hint(
        "Heavier when the music's loud, a gust on a big beat. Reads only how loud the phone's sound is " +
            "(not the microphone); Android calls that audio recording. Nothing is kept or sent.",
    )
    ChipRow {
        for (w in Weather.entries) Chip(w.label, settings.weather == w) { settings.weather = w }
        if (settings.weather == Weather.Rain) Chip("Lightning", settings.lightning) { settings.lightning = !settings.lightning }
    }
    Label("Amount")
    Slider(value = settings.intensity, onValueChange = { settings.intensity = it }, modifier = Modifier.fillMaxWidth(), colors = sliderColors())
    Label("Frost")
    Slider(value = settings.frost, onValueChange = { settings.frost = it }, modifier = Modifier.fillMaxWidth(), colors = sliderColors())
    Label("Bulge")
    Slider(value = settings.bulge, onValueChange = { settings.bulge = it }, valueRange = 0f..0.5f, modifier = Modifier.fillMaxWidth(), colors = sliderColors())
    Label("Film grain")
    Slider(value = settings.grain, onValueChange = { settings.grain = it }, modifier = Modifier.fillMaxWidth(), colors = sliderColors())
    Label("Halation (warm glow around light)")
    Slider(value = settings.halation, onValueChange = { settings.halation = it }, modifier = Modifier.fillMaxWidth(), colors = sliderColors())
}

@Composable
private fun LyricsTab(settings: AppSettings, songKey: String?) {
    val offset = settings.offsetFor(songKey)
    fun set(v: Int) {
        val c = v.coerceIn(-3000, 3000)
        if (songKey != null) settings.setOffsetFor(songKey, c) else settings.syncOffset = c
    }
    Label(if (songKey != null) "Timing, this song" else "Timing")
    Spacer(Modifier.height(6.dp))
    TimingNudge(offset) { set(offset + it) }
    Spacer(Modifier.height(4.dp))
    Slider(
        value = offset.toFloat().coerceIn(-1500f, 1500f), onValueChange = { set((it / 50f).roundToInt() * 50) },
        valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(), colors = sliderColors(),
    )
    Hint("Earlier if the words come late, later if they come early.")
    Spacer(Modifier.height(10.dp))
    val def = settings.syncOffset
    Label("Default timing for all songs: ${if (def > 0) "+" else ""}$def ms")
    Slider(
        value = def.toFloat(), onValueChange = { settings.syncOffset = (it / 50f).roundToInt() * 50 },
        valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(), colors = sliderColors(),
    )
    Spacer(Modifier.height(6.dp))
    ChipRow { Chip("Romanise Urdu/Hindi script", settings.romanize) { settings.romanize = !settings.romanize } }
    Hint("Shows lyrics only written in Urdu or Hindi script in English letters (rough: a computer's spelling).")
    Spacer(Modifier.height(6.dp))
    ChipRow { Chip("Double-tap sides to skip 10 s", settings.doubleTapSeek) { settings.doubleTapSeek = !settings.doubleTapSeek } }
    Hint("Off by default: double taps are easy to make by accident.")
}

@Composable
private fun AppTab(settings: AppSettings, songKey: String?, testCover: Int, onTestCover: (Int) -> Unit, onJournal: () -> Unit) {
    ChipRow { Chip("Journal: starred lines & history", false, onJournal) }
    Label("Smoothness")
    ChipRow { for (p in Pace.entries) Chip(p.label, settings.pace == p) { settings.pace = p } }
    Hint(
        when (settings.pace) {
            Pace.Saver -> "Least battery: the rain moves a little less smoothly."
            Pace.Balanced -> "Smooth when lines move, lighter in between. Kindest to the battery for how it looks."
            Pace.Smooth -> "As smooth as the screen allows (up to 120 Hz). Uses noticeably more battery and warms the phone."
        }
    )
    Spacer(Modifier.height(6.dp))
    ChipRow {
        Chip("Follow battery saver", settings.followSaver) { settings.followSaver = !settings.followSaver }
        Chip("Keep screen on", settings.keepAwake) { settings.keepAwake = !settings.keepAwake }
    }
    ChipRow { Chip("Small window when leaving", settings.pipOnLeave) { settings.pipOnLeave = !settings.pipOnLeave } }
    Hint("Going home while music plays: the lyrics keep going in a small floating window (picture-in-picture).")
    Label("Quality")
    ChipRow { for (q in Quality.entries) Chip(q.label, settings.quality == q) { settings.quality = q } }
    Hint("Auto lowers detail as soon as the phone starts to warm, and restores it once it cools.")
    Spacer(Modifier.height(6.dp))
    ChipRow { Chip("Show health readout", settings.showReadout) { settings.showReadout = !settings.showReadout } }
    if (songKey == null) {
        Spacer(Modifier.height(8.dp))
        Label("Test covers (readability check)")
        ChipRow {
            Chip("Off", testCover < 0) { onTestCover(-1) }
            TestCovers.names.forEachIndexed { i, n -> Chip(n, testCover == i) { onTestCover(i) } }
        }
    }
}

/**
 * A small picture of a look: the current cover's colours behind glass with
 * that look's weather and frost, so you can see it before you pick it.
 */
@Composable
private fun PresetThumb(p: Preset, grade: Grade, on: Boolean, onClick: () -> Unit) {
    val seed = remember(p.name) { Random(p.name.hashCode()) }
    val marks = remember(p.name) { List(14) { floatArrayOf(seed.nextFloat(), seed.nextFloat(), seed.nextFloat()) } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width = 66.dp, height = 88.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(if (on) 2.dp else 1.dp, Color.White.copy(alpha = if (on) 0.95f else 0.15f), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(Brush.verticalGradient(listOf(lerp(grade.halo, Color.Black, 0.35f), lerp(grade.tint, Color.Black, 0.45f))))
                drawCircle(grade.halo.copy(alpha = 0.55f), w * 0.42f, Offset(w * 0.5f, h * 0.36f))
                // Frost: a milky veil.
                drawRect(lerp(grade.ice, Color.White, 0.5f).copy(alpha = p.frost * 0.32f))
                val amount = p.intensity
                when (p.weather) {
                    Weather.Rain -> for (m in marks) {
                        if (m[2] > 0.35f + amount * 0.6f) continue
                        val x = m[0] * w; val y = m[1] * h
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(x, y), Offset(x - w * 0.03f, y + h * 0.09f), 2.2f, StrokeCap.Round)
                    }
                    Weather.Snow -> for (m in marks) {
                        if (m[2] > 0.3f + amount * 0.7f) continue
                        drawCircle(Color.White.copy(alpha = 0.85f), 2f + m[2] * 3f, Offset(m[0] * w, m[1] * h))
                    }
                    Weather.Mist -> for (k in 0..2) {
                        drawRect(Color.White.copy(alpha = 0.12f), Offset(0f, h * (0.25f + k * 0.25f)), androidx.compose.ui.geometry.Size(w, h * 0.08f))
                    }
                    Weather.None -> for (m in marks.take(5)) {
                        drawCircle(Color.White.copy(alpha = 0.18f), 3f + m[2] * 6f, Offset(m[0] * w, m[1] * h))
                    }
                }
                if (p.lightning) drawRect(Color.White.copy(alpha = 0.12f))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            p.name, color = Color.White.copy(alpha = if (on) 1f else 0.65f), fontSize = 11.sp,
            textAlign = TextAlign.Center, modifier = Modifier.width(66.dp),
        )
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = Color.White.copy(alpha = 0.85f),
    inactiveTrackColor = Color.White.copy(alpha = 0.18f),
)

@Composable
private fun ChipRow(content: @Composable () -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) { content() }
