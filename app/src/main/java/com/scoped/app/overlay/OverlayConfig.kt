package com.scoped.app.overlay

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap

/** Where the tuner panel currently lives. */
internal object Dock {
    const val EXPANDED = 0
    const val LEFT = 1
    const val RIGHT = 2
}

/** Everything the player can tune about the in-game sight. Persisted between sessions. */
internal data class OverlayConfig(
    val activeSight: String = "",
    val sightVisible: Boolean = true,
    /** Sight size as a fraction of the screen's shorter side. */
    val size: Float = 0.42f,
    val opacity: Float = 1f,
    /** Offset from the exact screen centre, in pixels. */
    val offsetX: Int = 0,
    val offsetY: Int = 0,
    /** Only show the overlay while the chosen game (or Scoped itself) is in front. */
    val autoHide: Boolean = false,
    val gameControlsEnabled: Boolean = false,
    val controlButtonX: Float = 0.91f,
    val controlButtonY: Float = 0.75f,
    val controlSliderX: Float = 0.95f,
    val controlSliderY: Float = 0.63f,
    val gamePackage: String = "",
    val dock: Int = Dock.EXPANDED,
    /** Panel position as a fraction of the screen; negative means "use the default". */
    val panelXFrac: Float = -1f,
    val panelYFrac: Float = -1f
)

internal object ConfigStore {
    private const val FILE = "scoped_settings"

    fun load(context: Context): OverlayConfig {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val d = OverlayConfig()
        return OverlayConfig(
            activeSight = p.getString("activeSight", d.activeSight) ?: d.activeSight,
            sightVisible = p.getBoolean("sightVisible", d.sightVisible),
            size = p.getFloat("size", d.size),
            opacity = p.getFloat("opacity", d.opacity),
            offsetX = p.getInt("offsetX", d.offsetX),
            offsetY = p.getInt("offsetY", d.offsetY),
            autoHide = p.getBoolean("autoHide", d.autoHide),
            gameControlsEnabled = p.getBoolean("gameControlsEnabled", d.gameControlsEnabled),
            controlButtonX = p.getFloat("controlButtonX", d.controlButtonX),
            controlButtonY = p.getFloat("controlButtonY", d.controlButtonY),
            controlSliderX = p.getFloat("controlSliderX", d.controlSliderX),
            controlSliderY = p.getFloat("controlSliderY", d.controlSliderY),
            gamePackage = p.getString("gamePackage", d.gamePackage) ?: d.gamePackage,
            dock = p.getInt("dock", d.dock),
            panelXFrac = p.getFloat("panelXFrac", d.panelXFrac),
            panelYFrac = p.getFloat("panelYFrac", d.panelYFrac)
        )
    }

    fun save(context: Context, c: OverlayConfig) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("activeSight", c.activeSight)
            .putBoolean("sightVisible", c.sightVisible)
            .putFloat("size", c.size)
            .putFloat("opacity", c.opacity)
            .putInt("offsetX", c.offsetX)
            .putInt("offsetY", c.offsetY)
            .putBoolean("autoHide", c.autoHide)
            .putBoolean("gameControlsEnabled", c.gameControlsEnabled)
            .putFloat("controlButtonX", c.controlButtonX)
            .putFloat("controlButtonY", c.controlButtonY)
            .putFloat("controlSliderX", c.controlSliderX)
            .putFloat("controlSliderY", c.controlSliderY)
            .putString("gamePackage", c.gamePackage)
            .putInt("dock", c.dock)
            .putFloat("panelXFrac", c.panelXFrac)
            .putFloat("panelYFrac", c.panelYFrac)
            .apply()
    }

    fun isSeeded(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("samplesSeeded", false)

    fun markSeeded(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("samplesSeeded", true).apply()
    }
}

/** Lets the app's UI observe whether the overlay service is currently running. */
internal object OverlayStatus {
    var running by mutableStateOf(false)
    var scopeControlActive by mutableStateOf(false)
    var scopeZoomProgress by mutableFloatStateOf(0f)
}

internal data class SightEntry(
    val name: String,
    val thumb: ImageBitmap,
    val frameAspectRatio: Float = 1f
)

/** State shared between the overlay service and the Compose tuner panel. */
internal class OverlayModel(initial: OverlayConfig) {
    var config by mutableStateOf(initial)
    var sights by mutableStateOf(emptyList<SightEntry>())
    var hasUsageAccess by mutableStateOf(false)
    var controlsEditing by mutableStateOf(false)
    /** True when the panel sits in the right half of the screen (so "hide" points right). */
    var panelOnRight by mutableStateOf(true)
}
