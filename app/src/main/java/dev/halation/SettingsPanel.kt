package dev.halation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * The settings panel (long-press, or the sliders button in the dock).
 * The everyday things first; the rest under "More".
 * `testCover`: index into TestCovers while nothing is playing (-1 = off).
 */
@Composable
fun SettingsPanel(
    settings: AppSettings,
    songKey: String?,
    testCover: Int,
    onTestCover: (Int) -> Unit,
    onJournal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var more by remember { mutableStateOf(false) }
    // Sliders that rebuild the lyric layout only apply when let go.
    var weightDraft by remember { mutableFloatStateOf(settings.weight.toFloat()) }
    var sizeDraft by remember { mutableFloatStateOf(settings.textScale) }

    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .pointerInput(Unit) { detectTapGestures { } }  // taps here don't reach the glass
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Label("Look")
        ChipRow {
            for (p in PRESETS) Chip(p.name, settings.matches(p)) { settings.apply(p) }
        }
        ChipRow { Chip("Journal: starred lines & history", false, onJournal) }

        val offset = settings.offsetFor(songKey)
        val sign = if (offset > 0) "+" else ""
        Label(if (songKey != null) "Lyrics timing, this song: $sign$offset ms" else "Lyrics timing: $sign$offset ms")
        Slider(
            value = offset.toFloat(),
            onValueChange = {
                val v = (it / 50f).roundToInt() * 50
                if (songKey != null) settings.setOffsetFor(songKey, v) else settings.syncOffset = v
            },
            valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(),
        )
        Hint("− if the words come late, + if they come early.")
        Spacer(Modifier.height(8.dp))

        Label("Text size: ${(sizeDraft * 100).roundToInt()}%")
        Slider(
            value = sizeDraft, onValueChange = { sizeDraft = it },
            onValueChangeFinished = { settings.textScale = (sizeDraft * 20f).roundToInt() / 20f },
            valueRange = 0.8f..1.25f, modifier = Modifier.fillMaxWidth(),
        )

        Text(
            if (more) "Less ▴" else "More ▾",
            color = Color.White, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more }.padding(vertical = 6.dp),
        )
        if (!more) return@Column

        Label("Background")
        ChipRow {
            for (b in BackdropStyle.entries) Chip(b.label, settings.backdrop == b) { settings.backdrop = b }
        }
        ChipRow { Chip("Sharper covers", settings.sharperCovers) { settings.sharperCovers = !settings.sharperCovers } }
        Hint("Sharper covers asks Apple or Deezer for a full-size copy of the cover (sends the song's title and artist).")
        Spacer(Modifier.height(8.dp))

        Label("Weather")
        ChipRow {
            for (w in Weather.entries) Chip(w.label, settings.weather == w) { settings.weather = w }
            if (settings.weather == Weather.Rain) Chip("Lightning", settings.lightning) { settings.lightning = !settings.lightning }
        }
        Label("Amount")
        Slider(value = settings.intensity, onValueChange = { settings.intensity = it }, modifier = Modifier.fillMaxWidth())
        Label("Frost")
        Slider(value = settings.frost, onValueChange = { settings.frost = it }, modifier = Modifier.fillMaxWidth())
        Label("Bulge")
        Slider(value = settings.bulge, onValueChange = { settings.bulge = it }, valueRange = 0f..0.5f, modifier = Modifier.fillMaxWidth())
        Label("Film grain")
        Slider(value = settings.grain, onValueChange = { settings.grain = it }, modifier = Modifier.fillMaxWidth())
        Label("Halation (warm glow around light)")
        Slider(value = settings.halation, onValueChange = { settings.halation = it }, modifier = Modifier.fillMaxWidth())
        Label("Font weight: ${weightDraft.roundToInt()}")
        Slider(
            value = weightDraft, onValueChange = { weightDraft = it },
            onValueChangeFinished = { settings.weight = (weightDraft / 50f).roundToInt() * 50 },
            valueRange = 300f..900f, modifier = Modifier.fillMaxWidth(),
        )

        Label("Lyrics")
        ChipRow { Chip("Romanise Urdu/Hindi script", settings.romanize) { settings.romanize = !settings.romanize } }
        Hint("Shows lyrics only written in Urdu or Hindi script in English letters (rough: a computer's spelling).")
        val def = settings.syncOffset
        Label("Default timing for all songs: ${if (def > 0) "+" else ""}$def ms")
        Slider(
            value = def.toFloat(), onValueChange = { settings.syncOffset = (it / 50f).roundToInt() * 50 },
            valueRange = -1500f..1500f, modifier = Modifier.fillMaxWidth(),
        )

        Label("Performance")
        ChipRow {
            Chip("60 fps", !settings.smooth) { settings.smooth = false }
            Chip("120 fps", settings.smooth) { settings.smooth = true }
            Chip("Keep screen on", settings.keepAwake) { settings.keepAwake = !settings.keepAwake }
        }
        Label("Quality")
        ChipRow { for (q in Quality.entries) Chip(q.label, settings.quality == q) { settings.quality = q } }
        Hint("Auto lowers detail while the phone is warm, and restores it once it cools.")

        if (songKey == null) {
            Spacer(Modifier.height(8.dp))
            Label("Test covers (readability check)")
            ChipRow {
                Chip("Off", testCover < 0) { onTestCover(-1) }
                TestCovers.names.forEachIndexed { i, n -> Chip(n, testCover == i) { onTestCover(i) } }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) { content() }
