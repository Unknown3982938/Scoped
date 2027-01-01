package com.scoped.app.overlay

import android.content.Context
import androidx.compose.runtime.getValue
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
    val screenReadingEnabled: Boolean = false,
    /**
     * When true (and Screen reading is calibrated) the scope button never touches the game's
     * input: every touch goes straight to the game, so multi-touch with the joystick works, and the
     * sight follows what Screen reading sees.
     */
    val directTouch: Boolean = false,
    /** How many taps Scoped forwards to leave the scope (some games need two). */
    val unscopeTaps: Int = 1,
    /** 0..1. Higher = Screen reading accepts screens that look less like the calibration. */
    val readerTolerance: Float = 0.35f,
    /** Milliseconds between Screen reading checks. Lower = quicker reaction, more battery. */
    val readerIntervalMs: Int = 80,
    val readerConfirmFrames: Int = 2,
    /** Shows local Screen reading timing diagnostics in the tuner when enabled. */
    val readerDiagnosticsEnabled: Boolean = false,
    /** Dynamic zoom (Beta): the sight grows and shrinks with the game's zoom slider. */
    val zoomEnabled: Boolean = false,
    /**
     * The box Screen reading watches to tell scoped from not scoped, as fractions of the screen
     * (centre and size). Place it over anything that looks different when scoped: the scope
     * button, the zoom slider, and so on.
     */
    val zoneX: Float = 0.91f,
    val zoneY: Float = 0.75f,
    val zoneW: Float = 0.06f,
    val zoneH: Float = 0.13f,
    /** Read the screen through the accessibility service (no screen-capture session). */
    val captureViaAccessibility: Boolean = false,
    /** Sight scale at slider 100% (and its inverse at 0%). 1 = no effect. */
    val zoomStrength: Float = 1.8f,
    val controlButtonX: Float = 0.91f,
    val controlButtonY: Float = 0.75f,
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
            screenReadingEnabled = p.getBoolean("screenReadingEnabled", d.screenReadingEnabled),
            directTouch = p.getBoolean("directTouch", d.directTouch),
            unscopeTaps = p.getInt("unscopeTaps", d.unscopeTaps).coerceIn(1, 2),
            readerTolerance = p.getFloat("readerTolerance", d.readerTolerance).coerceIn(0f, 1f),
            readerIntervalMs = p.getInt("readerIntervalMs", d.readerIntervalMs).coerceIn(0, 250),
            readerConfirmFrames = p.getInt("readerConfirmFrames", d.readerConfirmFrames).coerceIn(1, 4),
            readerDiagnosticsEnabled = p.getBoolean("readerDiagnosticsEnabled", d.readerDiagnosticsEnabled),
            zoomEnabled = p.getBoolean("zoomEnabled", d.zoomEnabled),
            zoneX = p.getFloat("zoneX", d.zoneX).coerceIn(0f, 1f),
            zoneY = p.getFloat("zoneY", d.zoneY).coerceIn(0f, 1f),
            zoneW = p.getFloat("zoneW", d.zoneW).coerceIn(0.02f, 0.8f),
            zoneH = p.getFloat("zoneH", d.zoneH).coerceIn(0.02f, 0.8f),
            captureViaAccessibility = p.getBoolean("captureViaAccessibility", d.captureViaAccessibility),
            zoomStrength = p.getFloat("zoomStrength", d.zoomStrength).coerceIn(1f, 3f),
            controlButtonX = p.getFloat("controlButtonX", d.controlButtonX),
            controlButtonY = p.getFloat("controlButtonY", d.controlButtonY),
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
            .putBoolean("screenReadingEnabled", c.screenReadingEnabled)
            .putBoolean("directTouch", c.directTouch)
            .putInt("unscopeTaps", c.unscopeTaps)
            .putFloat("readerTolerance", c.readerTolerance)
            .putInt("readerIntervalMs", c.readerIntervalMs)
            .putInt("readerConfirmFrames", c.readerConfirmFrames)
            .putBoolean("readerDiagnosticsEnabled", c.readerDiagnosticsEnabled)
            .putBoolean("zoomEnabled", c.zoomEnabled)
            .putFloat("zoneX", c.zoneX)
            .putFloat("zoneY", c.zoneY)
            .putFloat("zoneW", c.zoneW)
            .putFloat("zoneH", c.zoneH)
            .putBoolean("captureViaAccessibility", c.captureViaAccessibility)
            .putFloat("zoomStrength", c.zoomStrength)
            .putFloat("controlButtonX", c.controlButtonX)
            .putFloat("controlButtonY", c.controlButtonY)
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
    var zoneEditing by mutableStateOf(false)
    /** True while the Align tab is open: the sight is shown so it can be lined up. */
    var alignPreview by mutableStateOf(false)
    /** True when the panel sits in the right half of the screen (so "hide" points right). */
    var panelOnRight by mutableStateOf(true)
}
