package dev.halation

import android.graphics.BitmapFactory
import android.service.dreams.DreamService
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Screen saver: the glass and lyrics, no controls, while the phone charges
 * (Settings > Display > Screen saver > Halation). Any touch ends it.
 *
 * Compose needs a lifecycle to run in; activities have one built in, a
 * DreamService doesn't, so this one drives its own.
 */
class HalationDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        val agsl = resources.openRawResource(R.raw.rain).bufferedReader().use { it.readText() }
        val fallbackCover = BitmapFactory.decodeResource(resources, R.drawable.cover_night)
        val typeface = resources.getFont(R.font.unbounded)
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@HalationDream)
            setViewTreeSavedStateRegistryOwner(this@HalationDream)
            setContent { HalationScreen(agsl, fallbackCover, typeface, dream = true) }
        }
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onDreamingStopped() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDetachedFromWindow()
    }
}
