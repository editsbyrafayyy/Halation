package dev.halation

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** What the status pill offers to do about missing lyrics. */
enum class StatusAction(val label: String) {
    Retry("Try again"),
    Romanize("Show in English letters"),
    Sync("Time them"),
    Search("Search"),
}

/**
 * What the lyric sheet shows.
 * @property times  when each line starts, in ms (null = not timed: stays on line 0, or loops)
 * @property words  per line, when each word is sung (exact or estimated); null = no highlight
 * @property ends   per line, when it finishes, if known
 * @property status a small note ("No lyrics found"), or null
 * @property action what the note offers to do about it
 * @property loading still looking for the lyrics
 */
class Script(
    val lines: List<CharSequence>,
    val times: List<Long>?,
    val loop: Boolean,
    val status: String?,
    val words: List<List<Word>>? = null,
    val ends: List<Long?>? = null,
    val action: StatusAction? = null,
    val loading: Boolean = false,
)

/** A lyric sheet laid out (and its first lines rendered) for one song: what the glass shows. */
class Scene(val sheet: LyricSheet, val script: Script, val key: String)

/**
 * Two scenes on the glass at once, during a change: how visible each is and
 * how far it has drifted (px, + = down). Written into `out`:
 * [old alpha, old drift, new alpha, new drift].
 *
 * A new song: the old lines drift up and dissolve while the new ones rise
 * in behind them, overlapping in the middle (where the frost briefly
 * thickens and hides the swap). Anything else (lyrics arriving, a setting):
 * a plain crossfade in place.
 */
fun mixLook(e: Float, song: Boolean, height: Float, out: FloatArray) {
    if (song) {
        val leave = smoothstep(0f, 0.55f, e)
        val arrive = smoothstep(0.32f, 1f, e)
        out[0] = 1f - leave
        out[1] = -height * 0.028f * leave
        out[2] = arrive
        out[3] = height * 0.028f * (1f - arrive) * (1f - arrive)
    } else {
        out[0] = 1f - e; out[1] = 0f; out[2] = e; out[3] = 0f
    }
}

/** The colours partway from one cover to the next. */
fun mix(a: Grade, b: Grade, t: Float): Grade =
    if (t >= 1f) b else Grade(
        lerp(a.halo, b.halo, t), lerp(a.tint, b.tint, t), lerp(a.ice, b.ice, t),
        lerp(a.text, b.text, t), lerp(a.ink, b.ink, t), a.bright + (b.bright - a.bright) * t,
    )

/**
 * A number that animates, like Compose's Animatable, but can be set instantly
 * (no suspending): a change of scene sets several of these at once, all in
 * the same frame, so nothing is ever drawn half-switched.
 *
 * Setting it (snap) or starting another animation cancels the one running,
 * along with the coroutine that was running it.
 */
class Tween(initial: Float) {
    var value by mutableFloatStateOf(initial)
        private set
    private var job: Job? = null
    val isRunning get() = job?.isActive == true

    fun snap(v: Float) {
        job?.cancel()
        job = null
        value = v
    }

    /** Animates in a new coroutine; `then` runs only if it finishes (not if it's interrupted). */
    fun launchTo(scope: CoroutineScope, to: Float, spec: AnimationSpec<Float>, then: (() -> Unit)? = null): Job {
        job?.cancel()
        val from = value
        return scope.launch {
            animate(from, to, animationSpec = spec) { v, _ -> value = v }
            then?.invoke()
        }.also { job = it }
    }

    /** Animates in the calling coroutine (which is cancelled if something else takes over). */
    suspend fun animateTo(to: Float, spec: AnimationSpec<Float>) {
        val me = currentCoroutineContext()[Job]
        job?.takeIf { it !== me }?.cancel()
        job = me
        animate(value, to, animationSpec = spec) { v, _ -> value = v }
        if (job === me) job = null
    }
}
