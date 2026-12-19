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
    onCaptureScopeSample: (Boolean) -> Unit
) {
    var tab by remember { mutableStateOf(Tab.Sight) }
    val config = model.config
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
                Tab.Controls -> ControlsTab(model, onToggleControlsEdit, onCaptureScopeSample)
            }
        }
    }
}

@Composable
private fun ControlsTab(
    model: OverlayModel,
    onToggleEdit: (Boolean) -> Unit,
    onCaptureScopeSample: (Boolean) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScText("Scoped controls (Beta)", size = 14.sp, weight = FontWeight.SemiBold)
        if (!model.config.gameControlsEnabled) {
            ScText(
                "Enable Scoped scope controls in the app first.",
                size = 12.sp,
                color = Ink.Accent
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ScText("Move controls", size = 13.sp, weight = FontWeight.SemiBold)
                    ScText(
                        "Drag the scope button over the game's scope control.",
                        size = 11.sp,
                        color = Ink.Muted,
                        lineHeight = 14.sp
                    )
                }
                ScSwitch(model.controlsEditing, onToggleEdit)
            }
            ScText(
                "Tap once to scope in. When scoped, one tap from Scoped sends the two taps War Thunder needs to unscope. Scoped does not read game content.",
                size = 11.sp,
                color = Ink.Muted,
                lineHeight = 14.sp
            )
            ScText("Screen reading (Beta)", size = 13.sp, weight = FontWeight.SemiBold)
            if (ScreenReaderStatus.running) {
                ScButton(
                    "Capture unscoped sample",
                    onClick = { onCaptureScopeSample(false) },
                    compact = true
                )
                ScButton(
                    "Capture scoped sample",
                    onClick = { onCaptureScopeSample(true) },
                    compact = true
                )
                ScText(
                    "Set the game to each state before capturing. Samples stay on this device. Detection can be delayed or wrong during animation.",
                    size = 11.sp,
                    color = Ink.Muted,
                    lineHeight = 14.sp
                )
            } else {
                ScText(
                    "Enable Screen reading (Beta) in the app settings first.",
                    size = 11.sp,
                    color = Ink.Muted
                )
            }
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
