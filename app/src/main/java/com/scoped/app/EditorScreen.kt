package com.scoped.app

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class InspectorTab(val label: String) {
    Style("Style"),
    Image("Image"),
    Layers("Layers")
}

private val Palette = listOf(
    0xFFFFFFFFL, 0xFFFF4B4BL, 0xFF63FF8AL, 0xFFFFD75EL, 0xFF49C8E8L,
    0xFFFF9F43L, 0xFFFF6BD6L, 0xFF000000L, 0x99000000L
).map { it.toInt() }

/** Hides the system bars and locks to landscape while the editor is open. */
@Composable
private fun EditorWindowMode() {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val activity = view.context as? Activity
        val window = activity?.window
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
internal fun EditorScreen(
    project: SightProject,
    onSave: (SightProject) -> Unit,
    onUse: (SightProject) -> Unit,
    onExit: () -> Unit
) {
    val state = remember(project.name) { EditorState(project) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inspectorOpen by remember { mutableStateOf(true) }
    var inspectorTab by remember { mutableStateOf(InspectorTab.Style) }

    EditorWindowMode()

    fun leave() {
        if (state.dirty) onSave(state.toProject())
        onExit()
    }
    BackHandler { leave() }

    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val exportImage = state.image
            val exportMarks = state.marks
            val exportAspectRatio = state.frameAspectRatio
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        renderSightPng(exportImage, exportMarks, exportAspectRatio)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: error("Could not open the selected export location.")
                    }
                    Toast.makeText(context, "Transparent PNG exported", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val pngPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    var fromBlk = false
                    val decoded = withContext(Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: error("Could not read the selected file.")
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            bmp.asImageBitmap()
                        } else {
                            if (BlkSightImporter.looksBinary(bytes)) {
                                error("This is not an image or a text .blk (compiled binary .blk is not supported).")
                            }
                            fromBlk = true
                            BlkSightImporter.render(String(bytes, Charsets.UTF_8)).asImageBitmap()
                        }
                    }
                    if (fromBlk) {
                        Toast.makeText(context, "Imported .blk artwork (static shapes only)", Toast.LENGTH_SHORT).show()
                    }
                    state.replaceImage(EditorState.importedFor(decoded))
                    state.tool = Tool.Select
                    inspectorOpen = true
                    inspectorTab = InspectorTab.Image
                } catch (e: Exception) {
                    Toast.makeText(context, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        EditorTopBar(
            state = state,
            inspectorOpen = inspectorOpen,
            onBack = { leave() },
            onImport = { pngPicker.launch(arrayOf("*/*")) },
            onSave = {
                onSave(state.toProject())
                state.dirty = false
                Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
            },
            onExport = { exportPicker.launch("${state.name.ifBlank { "sight" }}.png") },
            onUse = {
                onUse(state.toProject())
                state.dirty = false
            },
            onToggleFrame = {
                val metrics = context.resources.displayMetrics
                val screenAspectRatio = metrics.widthPixels.toFloat() /
                    metrics.heightPixels.coerceAtLeast(1)
                state.checkpoint()
                state.frameAspectRatio = if (state.frameAspectRatio == 1f) {
                    screenAspectRatio.coerceIn(1f, 4f)
                } else {
                    1f
                }
                state.dirty = true
                state.fit()
            },
            onToggleInspector = { inspectorOpen = !inspectorOpen }
        )

        Row(Modifier.weight(1f).fillMaxWidth()) {
            ToolRail(state)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                EditorCanvas(state, Modifier.fillMaxSize())
                CanvasOverlay(state)
            }
            AnimatedVisibility(
                visible = inspectorOpen,
                enter = expandHorizontally() + fadeIn(),
                exit = shrinkHorizontally() + fadeOut()
            ) {
                Inspector(
                    state = state,
                    tab = inspectorTab,
                    onTab = { inspectorTab = it },
                    onImport = { pngPicker.launch(arrayOf("*/*")) }
                )
            }
        }
    }

    val textAt = state.textAt
    if (textAt != null) {
        TextDialog(
            onDismiss = { state.textAt = null },
            onConfirm = { text ->
                state.addMark(
                    SightMark("TEXT", listOf(textAt), state.color, state.strokeWidth, text)
                )
                state.textAt = null
            }
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Chrome
// -------------------------------------------------------------------------------------------------

@Composable
private fun EditorTopBar(
    state: EditorState,
    inspectorOpen: Boolean,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onUse: () -> Unit,
    onToggleFrame: () -> Unit,
    onToggleInspector: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(Ink.Surface)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBtn(GlyphKind.Back, onClick = onBack)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            ScText(state.name, size = 15.sp, weight = FontWeight.Bold, maxLines = 1)
            ScText(
                if (state.dirty) "Unsaved changes" else "All changes saved",
                size = 11.sp,
                color = if (state.dirty) Ink.Accent else Ink.Muted
            )
        }
        IconBtn(GlyphKind.Undo, onClick = { state.undo() }, enabled = state.undoCount > 0)
        IconBtn(GlyphKind.Redo, onClick = { state.redo() }, enabled = state.redoCount > 0)
        Spacer(Modifier.width(6.dp))
        IconBtn(GlyphKind.Import, onClick = onImport)
        IconBtn(GlyphKind.Save, onClick = onSave)
        IconBtn(GlyphKind.Export, onClick = onExport)
        Spacer(Modifier.width(6.dp))
        ScButton(
            if (state.frameAspectRatio == 1f) "Screen frame" else "Square frame",
            onClick = onToggleFrame,
            compact = true
        )
        Spacer(Modifier.width(6.dp))
        ScButton("Use in game", onClick = onUse, primary = true, compact = true, glyph = GlyphKind.Reticle)
        Spacer(Modifier.width(6.dp))
        IconBtn(GlyphKind.Gear, onClick = onToggleInspector, selected = inspectorOpen)
    }
}

@Composable
private fun ToolRail(state: EditorState) {
    Column(
        Modifier
            .width(58.dp)
            .fillMaxHeight()
            .background(Ink.Surface)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Tool.values().forEach { tool ->
            IconBtn(
                glyph = tool.glyph,
                onClick = {
                    state.tool = tool
                    if (tool != Tool.Select) state.imageSelected = false
                },
                size = 42.dp,
                selected = state.tool == tool
            )
        }
    }
}

/** Zoom controls, backdrop switcher and the current tool's hint, floating over the canvas. */
@Composable
private fun CanvasOverlay(state: EditorState) {
    Box(Modifier.fillMaxSize().padding(10.dp)) {
        ScText(
            "${state.tool.label}: ${state.tool.hint}",
            size = 12.sp,
            color = Ink.Muted,
            modifier = Modifier.align(Alignment.TopStart),
            maxLines = 1
        )
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .panel(radius = 14.dp, fill = Ink.Surface.copy(alpha = 0.92f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(GlyphKind.Minus, onClick = { state.zoom = (state.zoom / 1.25f).coerceIn(0.2f, 6f) }, size = 38.dp)
            ScText(
                "${(state.zoom * 100).roundToInt()}%",
                size = 12.sp,
                weight = FontWeight.SemiBold,
                modifier = Modifier.width(44.dp),
                align = androidx.compose.ui.text.style.TextAlign.Center
            )
            IconBtn(GlyphKind.Plus, onClick = { state.zoom = (state.zoom * 1.25f).coerceIn(0.2f, 6f) }, size = 38.dp)
            IconBtn(GlyphKind.Fit, onClick = { state.fit() }, size = 38.dp)
        }
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .panel(radius = 14.dp, fill = Ink.Surface.copy(alpha = 0.92f))
                .clickable { state.backdrop = (state.backdrop + 1) % Backdrops.size }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Glyph(GlyphKind.Backdrop, size = 16.dp, tint = Ink.Muted)
            Spacer(Modifier.width(8.dp))
            ScText(Backdrops[state.backdrop], size = 12.sp, weight = FontWeight.SemiBold)
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Canvas
// -------------------------------------------------------------------------------------------------

private fun DrawScope.drawBackdrop(mode: Int) {
    when (mode) {
        0 -> drawChecker(18.dp.toPx(), Color(0xFF10161D), Color(0xFF161E27))
        1 -> drawRect(Color(0xFF07090C))
        2 -> drawRect(Color(0xFFD9DFE7))
        else -> drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF86B1D6), Color(0xFF9DB57A), Color(0xFF55633F))
            )
        )
    }
}

@Composable
private fun EditorCanvas(state: EditorState, modifier: Modifier) {
    Canvas(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged {
                state.canvasSize = it
                if (!state.fitted) {
                    state.fitted = true
                    state.fit()
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val origin = Offset(size.width / 2f, size.height / 2f)
                    fun world(p: Offset): Offset = (p - origin - state.pan) / state.zoom

                    val tool = state.tool
                    val drawing = tool == Tool.Pen || tool == Tool.Line ||
                        tool == Tool.Rect || tool == Tool.Oval
                    val start = state.snapped(world(down.position))
                    val startImage = state.image
                    val hitImage = startImage != null &&
                        start.x >= startImage.x && start.x <= startImage.x + startImage.width &&
                        start.y >= startImage.y && start.y <= startImage.y + startImage.height

                    var points = listOf(start)
                    var previous = down.position
                    var travel = 0f
                    var multi = false
                    var movedImage = false

                    if (tool == Tool.Select) state.imageSelected = hitImage
                    fun preview() {
                        val type = tool.type ?: return
                        state.preview =
                            state.withSymmetry(SightMark(type, points, state.color, state.strokeWidth))
                    }
                    if (drawing) preview()

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size > 1) {
                            if (!multi) {
                                multi = true
                                state.preview = emptyList()
                            }
                            // Two fingers always pan and zoom, whatever the tool.
                            val a = pressed[0]
                            val b = pressed[1]
                            val prevCentre = (a.previousPosition + b.previousPosition) / 2f
                            val centre = (a.position + b.position) / 2f
                            val prevSpan = (a.previousPosition - b.previousPosition).getDistance()
                            val span = (a.position - b.position).getDistance()
                            val factor = if (prevSpan > 0f) span / prevSpan else 1f
                            val newZoom = (state.zoom * factor).coerceIn(0.2f, 6f)
                            val anchor = (prevCentre - origin - state.pan) / state.zoom
                            state.pan = centre - origin - anchor * newZoom
                            state.zoom = newZoom
                            pressed.forEach { it.consume() }
                            continue
                        }
                        if (multi) {
                            pressed.forEach { it.consume() }
                            continue
                        }

                        val change = pressed.first()
                        val delta = change.position - previous
                        previous = change.position
                        travel += delta.getDistance()
                        val w = state.snapped(world(change.position))

                        when (tool) {
                            Tool.Pan -> state.pan = state.pan + delta
                            Tool.Select -> if (hitImage && state.imageSelected) {
                                if (!movedImage) {
                                    state.checkpoint("move")
                                    movedImage = true
                                }
                                state.image = state.image?.let {
                                    it.copy(
                                        x = it.x + delta.x / state.zoom,
                                        y = it.y + delta.y / state.zoom
                                    )
                                }
                            }
                            Tool.Pen -> {
                                if ((w - points.last()).getDistance() > 0.4f) {
                                    points = points + w
                                    preview()
                                }
                            }
                            Tool.Line, Tool.Rect, Tool.Oval -> {
                                points = listOf(start, w)
                                preview()
                            }
                            Tool.Label -> {}
                        }
                        change.consume()
                    }

                    if (!multi) {
                        when (tool) {
                            Tool.Pen -> state.addMark(
                                SightMark("PEN", points, state.color, state.strokeWidth)
                            )
                            Tool.Line, Tool.Rect, Tool.Oval -> if (points.size == 2 &&
                                (points[1] - points[0]).getDistance() > 1f
                            ) {
                                state.addMark(
                                    SightMark(tool.type ?: "LINE", points, state.color, state.strokeWidth)
                                )
                            }
                            Tool.Label -> {
                                if (travel < 12f) state.textAt = start
                            }
                            else -> {}
                        }
                    }
                    state.preview = emptyList()
                }
            }
    ) {
        drawBackdrop(state.backdrop)

        val centre = Offset(size.width / 2f, size.height / 2f) + state.pan
        val z = state.zoom
        val half = SIGHT_FRAME / 2f * z
        val frameHalfHeight = SIGHT_FRAME / state.frameAspectRatio / 2f * z

        // The sight frame: everything inside it is exported and shown in game.
        val frameTopLeft = Offset(centre.x - half, centre.y - frameHalfHeight)
        val frameSize = Size(half * 2f, frameHalfHeight * 2f)
        drawRect(Color.White.copy(alpha = 0.04f), frameTopLeft, frameSize)
        drawLine(
            Ink.Accent.copy(alpha = 0.3f),
            Offset(centre.x - half, centre.y),
            Offset(centre.x + half, centre.y),
            1.dp.toPx()
        )
        drawLine(
            Ink.Accent.copy(alpha = 0.3f),
            Offset(centre.x, centre.y - half),
            Offset(centre.x, centre.y + half),
            1.dp.toPx()
        )
        drawRect(
            Color.White.copy(alpha = 0.28f),
            frameTopLeft,
            frameSize,
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        )

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.translate(centre.x, centre.y)
            native.scale(z, z)
            drawSightContent(native, state.image, state.marks + state.preview)
            native.restore()
        }

        if (state.imageSelected) {
            state.image?.let { img ->
                drawRect(
                    Ink.Accent,
                    Offset(centre.x + img.x * z, centre.y + img.y * z),
                    Size(img.width * z, img.height * z),
                    style = Stroke(2.dp.toPx())
                )
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Inspector
// -------------------------------------------------------------------------------------------------

@Composable
private fun Inspector(
    state: EditorState,
    tab: InspectorTab,
    onTab: (InspectorTab) -> Unit,
    onImport: () -> Unit
) {
    Column(
        Modifier
            .width(240.dp)
            .fillMaxHeight()
            .background(Ink.Surface)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InspectorTab.values().forEach { entry ->
                Chip(entry.label, selected = tab == entry, onClick = { onTab(entry) })
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (tab) {
                InspectorTab.Style -> StylePane(state)
                InspectorTab.Image -> ImagePane(state, onImport)
                InspectorTab.Layers -> LayersPane(state)
            }
        }
    }
}

@Composable
private fun StylePane(state: EditorState) {
    SectionTitle("Colour")
    Palette.chunked(5).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { argb ->
                val selected = state.color == argb
                Box(
                    Modifier
                        .size(34.dp)
                        .border(2.dp, if (selected) Ink.Accent else Ink.Outline, CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .clickable { state.color = argb }
                )
            }
        }
    }
    ScText("The last swatch is a soft shadow, handy for outlines.", size = 11.sp, color = Ink.Muted)

    LabeledSlider(
        label = if (state.tool == Tool.Label) "Text size" else "Stroke width",
        valueText = "${state.strokeWidth.roundToInt()}",
        value = state.strokeWidth,
        range = 1f..24f,
        onChange = { state.strokeWidth = it }
    )

    SectionTitle("Symmetry")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SymmetryModes.forEachIndexed { index, label ->
            Chip(label, selected = state.symmetry == index, onClick = { state.symmetry = index })
        }
    }
    ScText(
        "Mirrors new marks across the centre, ideal for crosshairs.",
        size = 11.sp,
        color = Ink.Muted
    )

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            ScText("Snap to grid", size = 14.sp, weight = FontWeight.SemiBold)
            ScText("Keeps points on a 4-unit grid.", size = 11.sp, color = Ink.Muted)
        }
        ScSwitch(state.snap) { state.snap = it }
    }
}

@Composable
private fun ImagePane(state: EditorState, onImport: () -> Unit) {
    val image = state.image
    if (image == null) {
        ScText(
            "Add a transparent PNG as a base layer, like the custom sights on PC. Draw over it with the tools.",
            size = 13.sp,
            color = Ink.Muted,
            lineHeight = 18.sp
        )
        ScButton("Import PNG", onClick = onImport, glyph = GlyphKind.Import, modifier = Modifier.fillMaxWidth())
    } else {
        LabeledSlider(
            label = "Scale",
            valueText = "${(state.imageScale() * 100).roundToInt()}%",
            value = state.imageScale(),
            range = 0.1f..4f,
            onChange = { state.setImageScale(it) }
        )
        SectionTitle("Image colour")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Original", selected = image.tint == null, onClick = { state.setImageTint(null) })
        }
        Palette.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { argb ->
                    val selected = image.tint == argb
                    Box(
                        Modifier
                            .size(34.dp)
                            .border(2.dp, if (selected) Ink.Accent else Ink.Outline, CircleShape)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .clickable { state.setImageTint(argb) }
                    )
                }
            }
        }
        ScButton("Centre", onClick = { state.centerImage() }, modifier = Modifier.fillMaxWidth(), compact = true)
        ScButton("Reset size", onClick = { state.resetImage() }, modifier = Modifier.fillMaxWidth(), compact = true)
        ScButton("Replace image", onClick = onImport, modifier = Modifier.fillMaxWidth(), compact = true)
        ScButton(
            "Remove image",
            onClick = { state.replaceImage(null) },
            modifier = Modifier.fillMaxWidth(),
            compact = true,
            danger = true,
            glyph = GlyphKind.Trash
        )
        ScText("Choose the Select tool, then drag the image on the canvas to move it.", size = 11.sp, color = Ink.Muted)
    }
}

private fun layerName(mark: SightMark, index: Int): String {
    val base = when (mark.type) {
        "PEN" -> "Pen"
        "LINE" -> "Line"
        "RECTANGLE" -> "Rectangle"
        "ELLIPSE" -> "Ellipse"
        else -> "Text \u201C${mark.text}\u201D"
    }
    return "$base ${index + 1}"
}

@Composable
private fun LayersPane(state: EditorState) {
    if (state.marks.isEmpty() && state.image == null) {
        ScText("Nothing here yet. Pick a tool and start drawing.", size = 13.sp, color = Ink.Muted)
        return
    }
    // Top-most first, like a layers panel.
    state.marks.indices.reversed().forEach { index ->
        val mark = state.marks[index]
        Row(
            Modifier
                .fillMaxWidth()
                .panel(radius = 10.dp, fill = Ink.SurfaceHigh)
                .padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .border(1.dp, Ink.Outline, CircleShape)
                    .background(Color(mark.color), CircleShape)
            )
            Spacer(Modifier.width(8.dp))
            ScText(layerName(mark, index), size = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
            IconBtn(GlyphKind.Trash, onClick = { state.removeMark(index) }, size = 38.dp, tint = Ink.Muted)
        }
    }
    if (state.image != null) {
        Row(
            Modifier
                .fillMaxWidth()
                .panel(radius = 10.dp, fill = Ink.SurfaceHigh)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Glyph(GlyphKind.Import, size = 16.dp, tint = Ink.Muted)
            Spacer(Modifier.width(8.dp))
            ScText("Base image", size = 13.sp)
        }
    }
    if (state.marks.isNotEmpty()) {
        ScButton(
            "Clear all marks",
            onClick = { state.clearMarks() },
            modifier = Modifier.fillMaxWidth(),
            compact = true,
            danger = true
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Dialogs
// -------------------------------------------------------------------------------------------------

@Composable
private fun TextDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.SurfaceHigh,
        titleContentColor = Ink.Text,
        title = { ScText("Add text", size = 18.sp, weight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { ScText("Label", size = 12.sp, color = Ink.Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Ink.Text,
                    unfocusedTextColor = Ink.Text,
                    focusedBorderColor = Ink.Accent,
                    unfocusedBorderColor = Ink.Outline,
                    cursorColor = Ink.Accent
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) { ScText("Add", color = Ink.Accent, weight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { ScText("Cancel", color = Ink.Muted) }
        }
    )
}
