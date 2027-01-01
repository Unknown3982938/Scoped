package com.scoped.app.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scoped.app.Chip
import com.scoped.app.Glyph
import com.scoped.app.GlyphKind
import com.scoped.app.IconBtn
import com.scoped.app.Ink
import com.scoped.app.LabeledSlider
import com.scoped.app.ScButton
import com.scoped.app.ScSwitch
import com.scoped.app.ScText
import com.scoped.app.SightThumb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Fixed geometry shared by the Compose panel and the windows that host it. */
internal object PanelSpec {
    const val WIDTH_DP = 292
    const val HEIGHT_DP = 308
    const val HEADER_DP = 40
    /** Width of the button group on the right of the header; the rest of the header drags. */
    const val BUTTONS_DP = 108
    const val NOTCH_W_DP = 22
    const val NOTCH_H_DP = 80
}

private enum class Tab(val label: String) {
    Sight("Sight"),
    Align("Align"),
    Look("Look"),
    Controls("Controls")
}

/**
 * The in-game tuner. It is deliberately compact: three tabs, big touch targets, and everything a
 * player needs to line the sight up with the game's aim point.
 */
@Composable
internal fun TunerPanel(
    model: OverlayModel,
    onChange: ((OverlayConfig) -> OverlayConfig) -> Unit,
    onHide: () -> Unit,
    onStop: () -> Unit,
    onEdit: (String) -> Unit,
    onUsageAccess: () -> Unit,
    onToggleControlsEdit: (Boolean) -> Unit,
    onToggleZoneEdit: (Boolean) -> Unit,
    onCaptureScopeSample: (Boolean) -> Unit,
    onResetCalibration: () -> Unit,
    onFlipScope: () -> Unit,
    onCaptureZoom: (Boolean) -> Unit,
    onResetZoom: () -> Unit,
    onAlignPreview: (Boolean) -> Unit
) {
    var tab by remember { mutableStateOf(Tab.Sight) }
    val config = model.config

    // While lining the sight up, show it even if it would normally wait for the scope.
    LaunchedEffect(tab) { onAlignPreview(tab == Tab.Align) }
    DisposableEffect(Unit) { onDispose { onAlignPreview(false) } }
    val shape = RoundedCornerShape(18.dp)

    Column(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Ink.Surface)
            .border(1.dp, Ink.Outline, shape)
    ) {
        // Header: the left part is the drag handle (handled by the host window).
        Row(
            Modifier
                .fillMaxWidth()
                .height(PanelSpec.HEADER_DP.dp)
                .background(Ink.SurfaceHigh),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.width(10.dp))
            Glyph(GlyphKind.Grip, tint = Ink.Muted, size = 18.dp)
            Spacer(Modifier.width(6.dp))
            ScText("Scoped", size = 14.sp, weight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.width(PanelSpec.BUTTONS_DP.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBtn(
                    glyph = if (config.sightVisible) GlyphKind.Eye else GlyphKind.EyeOff,
                    onClick = { onChange { it.copy(sightVisible = !it.sightVisible) } },
                    size = 34.dp,
                    selected = !config.sightVisible
                )
                IconBtn(
                    glyph = if (model.panelOnRight) GlyphKind.ChevronRight else GlyphKind.ChevronLeft,
                    onClick = onHide,
                    size = 34.dp
                )
                IconBtn(
                    glyph = GlyphKind.Close,
                    onClick = onStop,
                    size = 34.dp,
                    tint = Ink.Danger
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Tab.values().forEach { entry ->
                Chip(entry.label, selected = tab == entry, onClick = { tab = entry })
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
        ) {
            when (tab) {
                Tab.Sight -> SightTab(model, config, onChange, onEdit)
                Tab.Align -> AlignTab(config, onChange)
                Tab.Look -> LookTab(model, config, onChange, onUsageAccess)
                Tab.Controls -> ControlsTab(
                    model,
                    onChange,
                    onToggleControlsEdit,
                    onToggleZoneEdit,
                    onCaptureScopeSample,
                    onResetCalibration,
                    onFlipScope,
                    onCaptureZoom,
                    onResetZoom
                )
            }
        }
    }
}

@Composable
private fun ControlsTab(
    model: OverlayModel,
    onChange: ((OverlayConfig) -> OverlayConfig) -> Unit,
    onToggleEdit: (Boolean) -> Unit,
    onToggleZoneEdit: (Boolean) -> Unit,
    onCaptureScopeSample: (Boolean) -> Unit,
    onResetCalibration: () -> Unit,
    onFlipScope: () -> Unit,
    onCaptureZoom: (Boolean) -> Unit,
    onResetZoom: () -> Unit
) {
    val config = model.config
    val context = LocalContext.current
    val running = ScreenReaderStatus.running
    val onN = ScreenReaderStatus.onSamples
    val offN = ScreenReaderStatus.offSamples
    val zoomReady = ScreenReaderStatus.zoomReady
    val calibrated = remember(
        onN, offN, config.zoneX, config.zoneY, config.zoneW, config.zoneH, running
    ) {
        running && ScreenReaderService.isCalibrated(
            context, config.zoneX, config.zoneY, config.zoneW, config.zoneH
        )
    }
    val direct = config.directTouch && config.screenReadingEnabled && calibrated

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!config.gameControlsEnabled && !config.screenReadingEnabled) {
            ScText(
                "Turn on Scope controls or Screen reading (Beta) in the Scoped app first.",
                size = 12.sp,
                color = Ink.Accent
            )
            return@Column
        }

        // Where the forwarding button sits.
        if (config.gameControlsEnabled) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Move button", size = 13.sp, weight = FontWeight.SemiBold)
                ScText(
                    "Drag the ring over the game's scope button.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
            }
            ScSwitch(model.controlsEditing, onToggleEdit)
        }

        if (config.screenReadingEnabled) {
            ScText("Screen reading (Recommended)", size = 14.sp, weight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ScText("Reading zone", size = 13.sp, weight = FontWeight.SemiBold)
                    ScText(
                        "Drag the box over something that looks different when you are scoped (the scope button, the zoom slider...). Drag its corner square to resize. Capture both states again after changing it.",
                        size = 11.sp,
                        color = Ink.Muted,
                        lineHeight = 14.sp
                    )
                }
                ScSwitch(model.zoneEditing, onToggleZoneEdit)
            }
            if (!running) {
                ScText(
                    "Screen reading is not running. Switch it on again in the Scoped app.",
                    size = 11.sp,
                    color = Ink.Accent,
                    lineHeight = 14.sp
                )
            } else {
                val seen = when (ScreenReaderStatus.reading) {
                    ScopeReading.SCOPED -> "scoped"
                    ScopeReading.UNSCOPED -> "not scoped"
                    ScopeReading.UNKNOWN -> "neither (menu or unknown screen)"
                }
                ScText(
                    if (calibrated) "Seeing: $seen" else "Not calibrated yet",
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    color = if (calibrated) Ink.Text else Ink.Accent
                )
                if (ScreenReaderStatus.debug.isNotBlank()) {
                    ScText(ScreenReaderStatus.debug, size = 10.sp, color = Ink.Muted)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ScText("Timing diagnostics", size = 12.sp, weight = FontWeight.SemiBold)
                        ScText(
                            "Show live capture, analysis and overlay timing. Off by default.",
                            size = 10.sp,
                            color = Ink.Muted,
                            lineHeight = 13.sp
                        )
                    }
                    ScSwitch(config.readerDiagnosticsEnabled) { enabled ->
                        onChange { it.copy(readerDiagnosticsEnabled = enabled) }
                    }
                }
                if (config.readerDiagnosticsEnabled) {
                    ScText(
                        ScreenReaderStatus.timingDebug.ifBlank {
                            "Waiting for screen-reader frames"
                        },
                        size = 10.sp,
                        color = Ink.Muted,
                        lineHeight = 13.sp
                    )
                    if (ScreenReaderStatus.overlayTimingDebug.isNotBlank()) {
                        ScText(
                            ScreenReaderStatus.overlayTimingDebug,
                            size = 10.sp,
                            color = Ink.Muted,
                            lineHeight = 13.sp
                        )
                    }
                    ScText(
                        "Timing is measured locally. No screenshots or frame data are saved or shared.",
                        size = 10.sp,
                        color = Ink.Muted,
                        lineHeight = 13.sp
                    )
                    ScText(
                        "Frame/check = time between callbacks/analyses; prep/analyze = processing time; request = accessibility screenshot delay.",
                        size = 10.sp,
                        color = Ink.Muted,
                        lineHeight = 13.sp
                    )
                }
                ScText(
                    "1. Place the reading zone over something that changes when you scope.\n2. Stand NOT scoped, tap the first button, look around until it finishes.\n3. Scope in, tap the second button, look around.\nRepeat in another spot for better results. Change the zone and you must capture again.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
                ScButton(
                    "Capture NOT scoped ($offN)",
                    onClick = { onCaptureScopeSample(false) },
                    compact = true
                )
                ScButton(
                    "Capture SCOPED ($onN)",
                    onClick = { onCaptureScopeSample(true) },
                    compact = true
                )
                LabeledSlider(
                    label = "Match tolerance",
                    valueText = "${(config.readerTolerance * 100).roundToInt()}%",
                    value = config.readerTolerance,
                    range = 0f..1f,
                    onChange = { v -> onChange { it.copy(readerTolerance = v) } }
                )
                var lowUnlocked by remember { mutableStateOf(config.readerIntervalMs < SAFE_INTERVAL_MS) }
                var pendingLow by remember { mutableStateOf<Int?>(null) }
                LabeledSlider(
                    label = "Check every",
                    valueText = when {
                        config.readerIntervalMs == 0 -> "0 ms (real-time)"
                        else -> "${config.readerIntervalMs} ms"
                    },
                    value = config.readerIntervalMs.toFloat(),
                    range = 0f..250f,
                    onChange = { v ->
                        val r = v.roundToInt()
                        if (r < SAFE_INTERVAL_MS && !lowUnlocked) {
                            pendingLow = r
                            onChange { it.copy(readerIntervalMs = SAFE_INTERVAL_MS) }
                        } else {
                            if (r >= SAFE_INTERVAL_MS) pendingLow = null
                            onChange { it.copy(readerIntervalMs = r) }
                        }
                    }
                )
                if (pendingLow != null) {
                    ScText(
                        "Below $SAFE_INTERVAL_MS ms the reader runs on every frame. " +
                            "It can heat the phone, drain the battery and cause lag in the game.",
                        size = 12.sp,
                        color = Ink.Danger,
                        lineHeight = 15.sp
                    )
                    ScButton(
                        "Go lower anyway",
                        onClick = {
                            val target = pendingLow ?: 0
                            lowUnlocked = true
                            pendingLow = null
                            onChange { it.copy(readerIntervalMs = target) }
                        },
                        danger = true,
                        compact = true
                    )
                    ScButton(
                        "Keep $SAFE_INTERVAL_MS ms",
                        onClick = {
                            pendingLow = null
                            onChange { it.copy(readerIntervalMs = SAFE_INTERVAL_MS) }
                        },
                        compact = true
                    )
                }
                LabeledSlider(
                    label = "Confirm frames",
                    valueText = "${config.readerConfirmFrames}",
                    value = config.readerConfirmFrames.toFloat(),
                    range = 1f..4f,
                    onChange = { v -> onChange { it.copy(readerConfirmFrames = v.roundToInt().coerceIn(1, 4)) } }
                )
                ScText(
                    "Uncertain matches wait for this many checks. Very confident matches switch immediately; 2 is the default for uncertain matches.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
                ScText(
                    "Lower reacts faster but uses more battery. Higher is steadier.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
                ScText(
                    "Lower hides the sight more readily in menus. Raise it if the sight vanishes while you are scoped.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
                ScButton("Reset calibration", onClick = onResetCalibration, compact = true)

                // Dynamic zoom is its own switch and its own calibration.
                ScText("Dynamic zoom (Beta)", size = 14.sp, weight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ScText("Follow the zoom slider", size = 13.sp, weight = FontWeight.SemiBold)
                        ScText(
                            "The sight grows or shrinks with the game's zoom slider while you are scoped.",
                            size = 11.sp,
                            color = Ink.Muted,
                            lineHeight = 14.sp
                        )
                    }
                    ScSwitch(config.zoomEnabled) { value -> onChange { it.copy(zoomEnabled = value) } }
                }
                if (config.zoomEnabled) {
                    ScText(
                        if (!zoomReady) "Slider not calibrated yet"
                        else if (ScreenReaderStatus.zoomValue >= 0f)
                            "Slider: ${(ScreenReaderStatus.zoomValue * 100).roundToInt()}%"
                        else "Slider: not seen yet",
                        size = 13.sp,
                        weight = FontWeight.SemiBold,
                        color = if (zoomReady) Ink.Text else Ink.Accent
                    )
                    if (ScreenReaderStatus.zoomDebug.isNotBlank()) {
                        ScText(ScreenReaderStatus.zoomDebug, size = 10.sp, color = Ink.Muted)
                    }
                    ScText(
                        "Scope in and hold the camera still. Drag the game's zoom slider fully UP and tap the first button, then fully DOWN and tap the second.",
                        size = 11.sp,
                        color = Ink.Muted,
                        lineHeight = 14.sp
                    )
                    ScButton("Capture slider at TOP", onClick = { onCaptureZoom(true) }, compact = true)
                    ScButton("Capture slider at BOTTOM", onClick = { onCaptureZoom(false) }, compact = true)
                    if (config.zoomEnabled) LabeledSlider(
                        label = "Zoom strength",
                        valueText = "x%.1f".format(config.zoomStrength),
                        value = config.zoomStrength,
                        range = 1f..3f,
                        onChange = { v -> onChange { it.copy(zoomStrength = v) } }
                    )
                    if (config.zoomEnabled) ScText(
                        "How much bigger the sight gets at slider 100% (and smaller at 0%). 50% is normal size.",
                        size = 11.sp,
                        color = Ink.Muted,
                        lineHeight = 14.sp
                    )
                    ScButton("Reset zoom calibration", onClick = onResetZoom, compact = true)
                }
            }
        }
        if (config.gameControlsEnabled) {
            ScText("Scope button (Beta)", size = 14.sp, weight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ScText("Direct touch", size = 13.sp, weight = FontWeight.SemiBold)
                    ScText(
                        "Your finger goes straight to the game, so scoping while using the joystick works. The sight follows Screen reading.",
                        size = 11.sp,
                        color = Ink.Muted,
                        lineHeight = 14.sp
                    )
                }
                ScSwitch(config.directTouch) { value -> onChange { it.copy(directTouch = value) } }
            }
            if (config.directTouch && !direct) {
                ScText(
                    "Direct touch needs Screen reading running and calibrated. Until then Scoped forwards your tap instead.",
                    size = 11.sp,
                    color = Ink.Accent,
                    lineHeight = 14.sp
                )
            }
            if (!direct) {
                ScText(
                    "Forward mode: Scoped taps the game for you. Android cancels that tap while another finger is moving (like the joystick), so it can fail then. Hold the ring for a moment to flip the sight if it ever disagrees with the game.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
                ScText("Taps to scope out", size = 12.sp, color = Ink.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2).forEach { value ->
                        Chip(
                            "$value",
                            selected = config.unscopeTaps == value,
                            onClick = { onChange { it.copy(unscopeTaps = value) } }
                        )
                    }
                }
            }
            ScButton("Flip sight on/off state", onClick = onFlipScope, compact = true)
        }

    }
}

@Composable
private fun SightTab(
    model: OverlayModel,
    config: OverlayConfig,
    onChange: ((OverlayConfig) -> OverlayConfig) -> Unit,
    onEdit: (String) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (model.sights.isEmpty()) {
            ScText("No sights yet. Create one in Scoped.", size = 13.sp, color = Ink.Muted)
        } else {
            LazyRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(model.sights, key = { it.name }) { entry ->
                    SightTile(
                        entry = entry,
                        selected = entry.name == config.activeSight,
                        onClick = { onChange { current -> current.copy(activeSight = entry.name) } }
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        ScButton(
            text = "Edit in Scoped",
            onClick = { onEdit(config.activeSight) },
            enabled = config.activeSight.isNotBlank(),
            glyph = GlyphKind.Pen,
            compact = true
        )
    }
}

@Composable
private fun SightTile(entry: SightEntry, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(80.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(80.dp)
                .border(
                    2.dp,
                    if (selected) Ink.Accent else Color.Transparent,
                    RoundedCornerShape(14.dp)
                )
                .padding(3.dp)
        ) {
            SightThumb(entry.thumb, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(4.dp))
        ScText(
            entry.name,
            size = 11.sp,
            color = if (selected) Ink.Accent else Ink.Muted,
            maxLines = 1,
            align = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun AlignTab(
    config: OverlayConfig,
    onChange: ((OverlayConfig) -> OverlayConfig) -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    Row(
        Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DPad(
            onNudge = { dx, dy ->
                onChange { it.copy(offsetX = it.offsetX + dx * step, offsetY = it.offsetY + dy * step) }
            },
            onReset = { onChange { it.copy(offsetX = 0, offsetY = 0) } }
        )
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center
        ) {
            LabeledSlider(
                label = "Size",
                valueText = "${(config.size * 100).roundToInt()}%",
                value = config.size,
                range = 0.1f..1f,
                onChange = { v -> onChange { it.copy(size = v) } }
            )
            ScText("Nudge step (px)", size = 12.sp, color = Ink.Muted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 3, 10).forEach { value ->
                    Chip("$value", selected = step == value, onClick = { step = value })
                }
            }
            Spacer(Modifier.height(8.dp))
            ScText(
                "X ${signed(config.offsetX)}   Y ${signed(config.offsetY)}",
                size = 12.sp,
                color = Ink.Muted
            )
        }
    }
}

private fun signed(value: Int): String = if (value > 0) "+$value" else "$value"

@Composable
private fun DPad(onNudge: (Int, Int) -> Unit, onReset: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row {
            Spacer(Modifier.size(40.dp))
            RepeatButton(GlyphKind.ChevronUp) { onNudge(0, -1) }
            Spacer(Modifier.size(40.dp))
        }
        Row {
            RepeatButton(GlyphKind.ChevronLeft) { onNudge(-1, 0) }
            IconBtn(GlyphKind.Reticle, onClick = onReset, size = 40.dp, tint = Ink.Accent)
            RepeatButton(GlyphKind.ChevronRight) { onNudge(1, 0) }
        }
        Row {
            Spacer(Modifier.size(40.dp))
            RepeatButton(GlyphKind.ChevronDown) { onNudge(0, 1) }
            Spacer(Modifier.size(40.dp))
        }
    }
}

/** A button that fires once on press and then repeats while it is held down. */
@Composable
private fun RepeatButton(glyph: GlyphKind, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onStep)
    Box(
        Modifier
            .size(40.dp)
            .padding(2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Ink.SurfaceTop)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    latest()
                    val job = scope.launch {
                        delay(380)
                        while (true) {
                            latest()
                            delay(55)
                        }
                    }
                    tryAwaitRelease()
                    job.cancel()
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Glyph(glyph, size = 20.dp)
    }
}

@Composable
private fun LookTab(
    model: OverlayModel,
    config: OverlayConfig,
    onChange: ((OverlayConfig) -> OverlayConfig) -> Unit,
    onUsageAccess: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LabeledSlider(
            label = "Opacity",
            valueText = "${(config.opacity * 100).roundToInt()}%",
            value = config.opacity,
            range = 0.1f..1f,
            onChange = { v -> onChange { it.copy(opacity = v) } }
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                ScText("Only show in game", size = 13.sp, weight = FontWeight.SemiBold)
                ScText(
                    "Hide the sight while another app is in front.",
                    size = 11.sp,
                    color = Ink.Muted
                )
            }
            ScSwitch(config.autoHide) { value -> onChange { it.copy(autoHide = value) } }
        }
        if (config.autoHide) {
            if (config.gamePackage.isBlank()) {
                ScText("Pick your game in the Scoped app first.", size = 11.sp, color = Ink.Danger)
            } else if (!model.hasUsageAccess) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScText(
                        "Needs usage access.",
                        size = 11.sp,
                        color = Ink.Danger,
                        modifier = Modifier.weight(1f)
                    )
                    ScButton("Grant", onClick = onUsageAccess, compact = true)
                }
            }
        }
    }
}


private const val SAFE_INTERVAL_MS = 5
