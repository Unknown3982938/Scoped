package com.scoped.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scoped.app.overlay.AppEntry
import com.scoped.app.overlay.GameFinder
import com.scoped.app.overlay.OverlayConfig
import com.scoped.app.overlay.OverlayStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LibraryItem(val project: SightProject, val thumb: ImageBitmap)

internal data class PermState(
    val overlay: Boolean,
    val notifications: Boolean,
    val usage: Boolean,
    val gameInput: Boolean,
    val scopeReaderCalibrated: Boolean,
    val screenReaderRunning: Boolean
)

internal class HomeCallbacks(
    val onCreate: (String) -> Unit,
    val onEdit: (SightProject) -> Unit,
    val onDelete: (String) -> Unit,
    val onUse: (String) -> Unit,
    val onStartStop: () -> Unit,
    val onLaunchGame: () -> Unit,
    val onGrantOverlay: () -> Unit,
    val onGrantNotifications: () -> Unit,
    val onGrantUsage: () -> Unit,
    val onPickGame: (String) -> Unit,
    val onAutoHide: (Boolean) -> Unit,
    val onGameControls: (Boolean) -> Unit,
    val onEnableGameInput: () -> Unit,
    val onScreenReading: (Boolean) -> Unit,
    val onCaptureMethod: (Boolean) -> Unit,
    val onExportCalibration: () -> Unit,
    val onImportCalibration: () -> Unit
)

@Composable
internal fun HomeScreen(
    library: List<LibraryItem>,
    config: OverlayConfig,
    perms: PermState,
    gameLabel: String?,
    callbacks: HomeCallbacks
) {
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }

    val pickGame: () -> Unit = { picking = true }
    val launchGame: () -> Unit = {
        if (gameLabel == null) picking = true else callbacks.onLaunchGame()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (maxWidth >= 720.dp) {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Column(
                    Modifier
                        .width(340.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    BrandHeader()
                    OverlayCard(config, perms, gameLabel, library, callbacks, launchGame)
                    SetupCard(perms, callbacks)
                    SettingsCard(config, perms, gameLabel, callbacks, pickGame)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    SightsSection(
                        library, config, callbacks,
                        onNew = { creating = true },
                        onDelete = { deleting = it }
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BrandHeader()
                OverlayCard(config, perms, gameLabel, library, callbacks, launchGame)
                SightsSection(
                    library, config, callbacks,
                    onNew = { creating = true },
                    onDelete = { deleting = it }
                )
                SetupCard(perms, callbacks)
                SettingsCard(config, perms, gameLabel, callbacks, pickGame)
            }
        }
    }

    if (creating) {
        NewSightDialog(
            existing = library.map { it.project.name },
            onDismiss = { creating = false },
            onConfirm = {
                creating = false
                callbacks.onCreate(it)
            }
        )
    }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Ink.SurfaceHigh,
            title = { ScText("Delete \u201C$name\u201D?", size = 18.sp, weight = FontWeight.Bold) },
            text = { ScText("This sight will be removed from your library.", size = 14.sp, color = Ink.Muted) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    callbacks.onDelete(name)
                }) { ScText("Delete", color = Ink.Danger, weight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { ScText("Cancel", color = Ink.Muted) }
            }
        )
    }
    if (picking) {
        GamePickerDialog(
            onDismiss = { picking = false },
            onPick = {
                picking = false
                callbacks.onPickGame(it)
            }
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Cards
// -------------------------------------------------------------------------------------------------

@Composable
private fun BrandHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ReticleLogo(52.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            ScText("Scoped", size = 26.sp, weight = FontWeight.Bold)
            ScText("Custom sights for War Thunder Mobile", size = 13.sp, color = Ink.Muted)
        }
    }
}

@Composable
private fun OverlayCard(
    config: OverlayConfig,
    perms: PermState,
    gameLabel: String?,
    library: List<LibraryItem>,
    callbacks: HomeCallbacks,
    onLaunchGame: () -> Unit
) {
    val running = OverlayStatus.running
    val active = library.firstOrNull { it.project.name == config.activeSight }
    Column(
        Modifier
            .fillMaxWidth()
            .panel(radius = 20.dp)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip16()
            ) {
                SightThumb(active?.thumb, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(if (running) Ink.Ok else Ink.Muted)
                    Spacer(Modifier.width(8.dp))
                    ScText(
                        if (running) "Overlay is on" else "Overlay is off",
                        size = 17.sp,
                        weight = FontWeight.Bold
                    )
                }
                ScText(
                    active?.let { "Active sight: ${it.project.name}" } ?: "No sight selected yet",
                    size = 13.sp,
                    color = Ink.Muted,
                    maxLines = 1
                )
            }
        }

        if (!perms.overlay) {
            ScText(
                "To draw the sight over your game, Android needs your permission to display Scoped over other apps.",
                size = 13.sp,
                color = Ink.Muted,
                lineHeight = 18.sp
            )
            ScButton(
                "Allow display over other apps",
                onClick = callbacks.onGrantOverlay,
                primary = true,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            ScButton(
                if (running) "Stop overlay" else "Start overlay",
                onClick = callbacks.onStartStop,
                primary = !running,
                glyph = if (running) GlyphKind.Stop else GlyphKind.Reticle,
                modifier = Modifier.fillMaxWidth()
            )
            ScButton(
                if (gameLabel == null) "Choose your game" else "Launch $gameLabel",
                onClick = onLaunchGame,
                glyph = GlyphKind.Play,
                modifier = Modifier.fillMaxWidth()
            )
            ScText(
                "While the overlay runs, the tuner floats over your game. Drag it to a screen edge to tuck it away, then tap the notch to bring it back.",
                size = 12.sp,
                color = Ink.Muted,
                lineHeight = 17.sp
            )
        }
    }
}

private fun Modifier.clip16(): Modifier =
    this.then(Modifier.panel(radius = 14.dp, fill = Ink.SurfaceHigh))

@Composable
private fun SetupCard(perms: PermState, callbacks: HomeCallbacks) {
    Column(
        Modifier
            .fillMaxWidth()
            .panel()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("Setup")
        SetupRow(
            title = "Display over other apps",
            detail = "Required. Lets the sight sit on top of the game.",
            granted = perms.overlay,
            onGrant = callbacks.onGrantOverlay
        )
        SetupRow(
            title = "Notifications",
            detail = "Recommended. Shows the on/off controls in the shade.",
            granted = perms.notifications,
            onGrant = callbacks.onGrantNotifications
        )
        SetupRow(
            title = "Usage access",
            detail = "Optional. Lets Scoped hide the sight when you leave the game.",
            granted = perms.usage,
            onGrant = callbacks.onGrantUsage
        )
        ScText(
            "Tip: add the \u201CScoped sight\u201D tile to your quick settings to switch the overlay on or off without leaving the game.",
            size = 12.sp,
            color = Ink.Muted,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun SetupRow(title: String, detail: String, granted: Boolean, onGrant: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (granted) Ink.Ok else Ink.Accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ScText(title, size = 14.sp, weight = FontWeight.SemiBold)
            ScText(detail, size = 12.sp, color = Ink.Muted, lineHeight = 16.sp)
        }
        if (!granted) {
            Spacer(Modifier.width(10.dp))
            ScButton("Allow", onClick = onGrant, compact = true)
        }
    }
}

@Composable
private fun SettingsCard(
    config: OverlayConfig,
    perms: PermState,
    gameLabel: String?,
    callbacks: HomeCallbacks,
    onPickGame: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .panel()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("Game")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Game app", size = 14.sp, weight = FontWeight.SemiBold)
                ScText(
                    gameLabel ?: "Not chosen yet",
                    size = 12.sp,
                    color = if (gameLabel == null) Ink.Accent else Ink.Muted,
                    maxLines = 1
                )
            }
            ScButton(if (gameLabel == null) "Choose" else "Change", onClick = onPickGame, compact = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Only show in game", size = 14.sp, weight = FontWeight.SemiBold)
                ScText(
                    if (config.autoHide && !perms.usage) "Turn on Usage access in Setup for this to work."
                    else "Hide the sight and tuner while another app is in front.",
                    size = 12.sp,
                    color = if (config.autoHide && !perms.usage) Ink.Accent else Ink.Muted,
                    lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(10.dp))
            ScSwitch(config.autoHide, callbacks.onAutoHide)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Screen reading (Recommended)", size = 14.sp, weight = FontWeight.SemiBold)
                ScText(
                    if (perms.scopeReaderCalibrated) "Calibrated for this button layout."
                    else "Calibrate scoped and unscoped in the floating toolkit (Controls tab). Choose \"Entire screen\" if Android asks what to share.",
                    size = 12.sp,
                    color = Ink.Muted,
                    lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(10.dp))
            ScSwitch(perms.screenReaderRunning, callbacks.onScreenReading)
        }
        ScText("How Screen reading sees the game", size = 12.sp, color = Ink.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(
                "Fast capture",
                selected = !config.captureViaAccessibility,
                onClick = { callbacks.onCaptureMethod(false) }
            )
            Chip(
                "Works with screen recorders",
                selected = config.captureViaAccessibility,
                onClick = { callbacks.onCaptureMethod(true) }
            )
        }
        ScText(
            if (config.captureViaAccessibility)
                "Uses the Scoped accessibility service for screenshots (about 3 per second, Android 11+). No screen-share prompt, and it does not clash with screen recorders."
            else
                "Uses Android screen sharing (about 12 per second). Some phones allow only one screen share at a time, so it can clash with screen recorders.",
            size = 11.sp,
            color = Ink.Muted,
            lineHeight = 14.sp
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Scoped scope controls (Beta)", size = 14.sp, weight = FontWeight.SemiBold)
                ScText(
                    "An overlay button over the game's scope button. It forwards your tap, or with Screen reading and Direct touch it lets touches pass straight through.",
                    size = 12.sp,
                    color = Ink.Muted,
                    lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(10.dp))
            ScSwitch(config.gameControlsEnabled, callbacks.onGameControls)
        }
        if (!perms.gameInput) {
            ScButton("Enable touch input", onClick = callbacks.onEnableGameInput, compact = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ScText("Calibration backup", size = 14.sp, weight = FontWeight.SemiBold)
                ScText(
                    "Calibration is remembered between sessions. Save it to a file to keep it through an uninstall or on a new phone.",
                    size = 12.sp,
                    color = Ink.Muted,
                    lineHeight = 16.sp
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScButton("Save to file", onClick = callbacks.onExportCalibration, compact = true)
            ScButton("Load from file", onClick = callbacks.onImportCalibration, compact = true)
        }
        ScText(
            "Beta uses Android screen capture to compare a few averaged colours locally (around the scope button and the screen edges). It may use battery or misread animated screens; protected content may be unavailable. No screenshots are saved or uploaded. Forwarded taps are cancelled by Android while another finger is moving (the joystick). To scope while moving, turn on Direct touch in the in-game Controls tab with Screen reading calibrated.",
            size = 11.sp,
            color = Ink.Muted,
            lineHeight = 15.sp
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Sight gallery
// -------------------------------------------------------------------------------------------------

@Composable
private fun SightsSection(
    library: List<LibraryItem>,
    config: OverlayConfig,
    callbacks: HomeCallbacks,
    onNew: () -> Unit,
    onDelete: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Your sights", Modifier.weight(1f))
            ScText("${library.size}", size = 12.sp, color = Ink.Muted)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = (maxWidth / 168.dp).toInt().coerceIn(1, 5)
            val cells: List<LibraryItem?> = listOf<LibraryItem?>(null) + library
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                cells.chunked(cols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { item ->
                            Box(Modifier.weight(1f)) {
                                if (item == null) {
                                    NewSightCard(onNew)
                                } else {
                                    SightCard(
                                        item = item,
                                        active = item.project.name == config.activeSight,
                                        onUse = { callbacks.onUse(item.project.name) },
                                        onEdit = { callbacks.onEdit(item.project) },
                                        onDelete = { onDelete(item.project.name) }
                                    )
                                }
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewSightCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.82f)
            .background(Ink.Surface, shape)
            .border(1.dp, Ink.Accent.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Glyph(GlyphKind.Plus, tint = Ink.Accent, size = 30.dp)
        Spacer(Modifier.height(8.dp))
        ScText("New sight", size = 14.sp, color = Ink.Accent, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun SightCard(
    item: LibraryItem,
    active: Boolean,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Ink.Surface, shape)
            .border(1.dp, if (active) Ink.Accent else Ink.Outline, shape)
            .clickable(onClick = onEdit)
            .padding(8.dp)
    ) {
        SightThumb(item.thumb, Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(8.dp))
        ScText(
            item.project.name,
            size = 14.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (active) {
                ScText(
                    "Active",
                    size = 12.sp,
                    color = Ink.Accent,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .weight(1f)
                )
            } else {
                Box(Modifier.weight(1f)) {
                    ScButton("Use", onClick = onUse, compact = true)
                }
            }
            IconBtn(GlyphKind.Trash, onClick = onDelete, size = 36.dp, tint = Ink.Muted)
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Dialogs
// -------------------------------------------------------------------------------------------------

@Composable
private fun NewSightDialog(
    existing: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val trimmed = name.trim()
    val duplicate = existing.any { it.equals(trimmed, ignoreCase = false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.SurfaceHigh,
        title = { ScText("New sight", size = 18.sp, weight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { ScText("Name", size = 12.sp, color = Ink.Muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.Text,
                        unfocusedTextColor = Ink.Text,
                        focusedBorderColor = Ink.Accent,
                        unfocusedBorderColor = Ink.Outline,
                        cursorColor = Ink.Accent
                    )
                )
                if (duplicate) {
                    ScText("You already have a sight with that name.", size = 12.sp, color = Ink.Danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty() && !duplicate
            ) { ScText("Create", color = Ink.Accent, weight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { ScText("Cancel", color = Ink.Muted) }
        }
    )
}

@Composable
private fun GamePickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { GameFinder.launchableApps(context) }
    }

    val all = apps
    val detected = all?.firstOrNull { it.label.contains("war thunder", ignoreCase = true) }
    val shown = all?.filter { it.label.contains(query, ignoreCase = true) }.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.SurfaceHigh,
        title = { ScText("Choose your game", size = 18.sp, weight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (detected != null) {
                    ScButton(
                        "Use ${detected.label}",
                        onClick = { onPick(detected.packageName) },
                        primary = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { ScText("Search apps", size = 12.sp, color = Ink.Muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Ink.Text,
                        unfocusedTextColor = Ink.Text,
                        focusedBorderColor = Ink.Accent,
                        unfocusedBorderColor = Ink.Outline,
                        cursorColor = Ink.Accent
                    )
                )
                if (all == null) {
                    ScText("Loading apps\u2026", size = 13.sp, color = Ink.Muted)
                } else {
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(shown, key = { it.packageName }) { app ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(app.packageName) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                ScText(app.label, size = 14.sp, maxLines = 1)
                                ScText(app.packageName, size = 11.sp, color = Ink.Muted, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { ScText("Close", color = Ink.Muted) }
        }
    )
}
