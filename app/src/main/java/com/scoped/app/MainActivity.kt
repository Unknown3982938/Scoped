
package com.scoped.app

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.graphics.Paint
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.app.Activity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.runtime.DisposableEffect

private val BG = Color(0xFF090D12)
private val PANEL = Color(0xFF111923)
private val PANEL2 = Color(0xFF1A2632)
private val CYAN = Color(0xFF49C8E8)
private val TEXT = Color(0xFFE5EDF4)
private val MUTED = Color(0xFF8193A5)
private val LINE = Color(0xFF293B4B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            ScopedTheme {
                ScopedApp()
            }
        }
    }
}

@Composable
fun ScopedTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = BG,
            surface = PANEL,
            primary = CYAN,
            onPrimary = BG,
            onBackground = TEXT,
            onSurface = TEXT,
            secondary = MUTED
        ),
        content = content
    )
}

@Composable
fun ScopedApp() {
    var inWorkspace by remember { mutableStateOf(false) }
    var activeProject by remember { mutableStateOf(SightProject("Untitled Project")) }
    var savedProjects by remember { mutableStateOf(emptyList<String>()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val projectDirectory = remember(context) { java.io.File(context.filesDir, "projects") }
    val scope = rememberCoroutineScope()
    val projectImport = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            ProjectStore.decode(stream)
                        } ?: error("Could not read the selected project.")
                    }
                    val projects = withContext(Dispatchers.IO) {
                        ProjectStore.save(projectDirectory, imported)
                        ProjectStore.list(projectDirectory)
                    }
                    savedProjects = projects
                    activeProject = imported
                    inWorkspace = true
                } catch (error: Exception) {
                    Toast.makeText(context, "Project import failed: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(projectDirectory) {
        savedProjects = withContext(Dispatchers.IO) {
            ProjectStore.list(projectDirectory)
        }
    }

    if (inWorkspace) {
        WorkspaceScreen(
            project = activeProject,
            onSave = { project ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { ProjectStore.save(projectDirectory, project) }
                        savedProjects = withContext(Dispatchers.IO) { ProjectStore.list(projectDirectory) }
                        Toast.makeText(context, "Project saved", Toast.LENGTH_SHORT).show()
                    } catch (error: Exception) {
                        Toast.makeText(context, "Save failed: ${error.message}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onExit = { inWorkspace = false }
        )
    } else {
        HomeScreen(
            onCreate = { name ->
                activeProject = SightProject(name)
                inWorkspace = true
            },
            projects = savedProjects,
            onImport = { projectImport.launch(arrayOf("*/*")) },
            onOpen = { name ->
                scope.launch {
                    try {
                        activeProject = withContext(Dispatchers.IO) {
                            ProjectStore.load(projectDirectory, name)
                        }
                        inWorkspace = true
                    } catch (error: Exception) {
                        Toast.makeText(context, "Could not open project: ${error.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }
}

@Composable
fun ImmersiveMode(enabled: Boolean) {
    val view = LocalView.current

    DisposableEffect(enabled) {
        val activity = view.context as? Activity
        val window = activity?.window

        if (window != null) {
            val controller = WindowCompat.getInsetsController(
                window,
                window.decorView
            )

            if (enabled) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
        }

        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(
                    window,
                    window.decorView
                ).show(WindowInsetsCompat.Type.systemBars())

                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
        }
    }
}

@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ambient")

    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(14000, easing = LinearEasing),
            RepeatMode.Reverse
        ),
        label = "drift"
    )

    Canvas(modifier) {
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color(0x2435B8D8),
                    Color.Transparent
                ),
                center = androidx.compose.ui.geometry.Offset(
                    size.width * (0.15f + drift * 0.7f),
                    size.height * 0.3f
                ),
                radius = size.width * 0.8f
            )
        )
    }
}

// HOME ENVIRONMENT

@Composable
fun HomeScreen(
    onCreate: (String) -> Unit,
    projects: List<String>,
    onImport: () -> Unit,
    onOpen: (String) -> Unit
) {
    var section by remember { mutableStateOf("OVERVIEW") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(BG)
    ) {
        val compact = maxWidth < 600.dp
        AmbientBackground(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(PANEL)
                    .border(1.dp, LINE)
                    .padding(horizontal = if (compact) 14.dp else 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("S/", color = CYAN, fontSize = if (compact) 22.sp else 27.sp)
                Spacer(Modifier.width(12.dp))
                Text("SCOPED", color = TEXT, fontSize = if (compact) 18.sp else 21.sp)
                Spacer(Modifier.weight(1f))
                Text("GRAPHICS SYSTEM", color = MUTED, fontSize = 10.sp)
            }

            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(if (compact) 12.dp else 22.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 22.dp)
            ) {
                Column(
                    Modifier
                        .width(if (compact) 100.dp else 175.dp)
                        .fillMaxHeight()
                ) {
                    Text(
                        "APPLICATION",
                        color = MUTED,
                        fontSize = if (compact) 9.sp else 10.sp
                    )

                    Spacer(Modifier.height(18.dp))

                    listOf(
                        "OVERVIEW",
                        "PROJECTS",
                        "SETTINGS"
                    ).forEach {
                        HomeNavItem(
                            label = it,
                            selected = section == it,
                            onClick = { section = it }
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Text("SCOPED / 0.2.0", color = MUTED, fontSize = 10.sp)
                }

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp)
                ) {
                    Text(
                        section,
                        color = CYAN,
                        fontSize = 11.sp
                    )

                    Spacer(Modifier.height(8.dp))

                    Text(
                        when (section) {
                            "PROJECTS" -> "Project library"
                            "SETTINGS" -> "System configuration"
                            else -> "Creative workspace."
                        },
                        color = TEXT,
                        fontSize = if (compact) 21.sp else 29.sp
                    )

                    Spacer(Modifier.height(8.dp))

                    Text(
                        "DESIGN  /  CREATE  /  ORGANIZE",
                        color = MUTED,
                        fontSize = 10.sp
                    )

                    Spacer(Modifier.height(28.dp))

                    when (section) {
                        "SETTINGS" -> {
                            Text(
                                "APPLICATION SETTINGS",
                                color = MUTED,
                                fontSize = 11.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Appearance and workspace preferences will be configured here.",
                                color = TEXT,
                                fontSize = 13.sp
                            )
                        }

                        else -> {
                            if (compact) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    HomeAction(
                                        title = "NEW PROJECT",
                                        description = "Start with an empty canvas",
                                        width = 185.dp,
                                        onClick = {
                                            newProjectName = ""
                                            showCreateDialog = true
                                        }
                                    )
                                    HomeAction(
                                        title = "IMPORT PROJECT",
                                        description = "Open a .scoped project file",
                                        width = 185.dp,
                                        onClick = onImport
                                    )
                                }
                            } else Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                HomeAction(
                                    title = "NEW PROJECT",
                                    description = "Start with an empty canvas",
                                    onClick = {
                                        newProjectName = ""
                                        showCreateDialog = true
                                    }
                                )
                                HomeAction(
                                    title = "IMPORT PROJECT",
                                    description = "Open a .scoped project file",
                                    onClick = onImport
                                )
                            }

                            Spacer(Modifier.height(30.dp))

                            Text(
                                "RECENT PROJECTS",
                                color = MUTED,
                                fontSize = 11.sp
                            )

                            Spacer(Modifier.height(12.dp))

                            if (projects.isEmpty()) {
                                Text("No saved projects yet.", color = MUTED, fontSize = 13.sp)
                            } else {
                                projects.forEach { name ->
                                    Text(
                                        "▧  $name",
                                        color = TEXT,
                                        fontSize = 13.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpen(name) }
                                            .padding(vertical = 10.dp)
                                    )
                                }

                            }
                        }
                    }
                }

                if (showCreateDialog) {
                    AlertDialog(
                        onDismissRequest = { showCreateDialog = false },
                        title = { Text("New sight project") },
                        text = {
                            OutlinedTextField(
                                value = newProjectName,
                                onValueChange = { newProjectName = it },
                                singleLine = true,
                                label = { Text("Project name") }
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val name = newProjectName.trim()
                                if (name.isNotEmpty()) onCreate(name)
                                showCreateDialog = false
                            }) { Text("CREATE") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCreateDialog = false }) { Text("CANCEL") }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun HomeNavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(20.dp)
                .background(if (selected) CYAN else Color.Transparent)
        )

        Spacer(Modifier.width(12.dp))

        Text(
            label,
            color = if (selected) CYAN else MUTED,
            fontSize = 11.sp
        )
    }
}

@Composable
fun HomeAction(
    title: String,
    description: String,
    width: androidx.compose.ui.unit.Dp = 210.dp,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .width(width)
            .background(PANEL, RoundedCornerShape(7.dp))
            .border(1.dp, LINE, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(17.dp)
    ) {
        Text(title, color = CYAN, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Text(description, color = MUTED, fontSize = 11.sp)
        Spacer(Modifier.height(18.dp))
        Text("OPEN  →", color = TEXT, fontSize = 10.sp)
    }
}

// WORKSPACE ENVIRONMENT

internal data class ImportedPng(
    val bitmap: ImageBitmap,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

@Composable
internal fun WorkspaceScreen(
    project: SightProject,
    onSave: (SightProject) -> Unit,
    onExit: () -> Unit
) {
    var toolsOpen by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var propertiesOpen by remember { mutableStateOf(false) }
    var selectedTool by remember { mutableStateOf("SELECT") }
    var selectedColor by remember { mutableIntStateOf(0xFFFFFFFF.toInt()) }
    var orthographicGuide by remember { mutableStateOf(true) }
    var importedPng by remember(project.name) { mutableStateOf(project.image) }
    var marks by remember(project.name) { mutableStateOf(project.marks) }
    var previewMark by remember { mutableStateOf<SightMark?>(null) }
    var imageSelected by remember { mutableStateOf(false) }
    var viewportOffset by remember { mutableStateOf(Offset.Zero) }
    var viewportZoom by remember { mutableFloatStateOf(1f) }
    var textPosition by remember { mutableStateOf<Offset?>(null) }
    var textValue by remember { mutableStateOf("") }
    val overlayActive by SightOverlayService.active.collectAsState()
    var overlayScale by remember { mutableFloatStateOf(0.9f) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val leaveWorkspace = {
        onSave(project.copy(image = importedPng, marks = marks))
        onExit()
    }

    val projectExport = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val snapshot = project.copy(image = importedPng, marks = marks)
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) { ProjectStore.encode(snapshot) }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: error("Could not open the selected export location.")
                    }
                    Toast.makeText(context, "Editable project exported", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context, "Project export failed: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val overlayPermission = rememberLauncherForActivityResult(StartActivityForResult()) {
        if (Settings.canDrawOverlays(context)) {
            Toast.makeText(context, "Permission granted. Tap OVERLAY to start.", Toast.LENGTH_SHORT).show()
        }
    }

    val startOverlay: () -> Unit = {
        if (!Settings.canDrawOverlays(context)) {
            overlayPermission.launch(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            )
        } else {
            val overlayImage = importedPng
            val overlayMarks = marks
            scope.launch {
                try {
                    val imageFile = withContext(Dispatchers.IO) {
                        val file = java.io.File(
                            context.cacheDir,
                            "sight-${System.currentTimeMillis()}.png"
                        )
                        file.writeBytes(renderSightPng(overlayImage, overlayMarks))
                        file
                    }
                    SightOverlayService.show(context, imageFile, overlayScale)
                } catch (error: Exception) {
                    Toast.makeText(context, "Overlay failed: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(RequestPermission()) {
        startOverlay()
    }

    val toggleOverlay = {
        if (overlayActive) {
            SightOverlayService.stop(context)
        } else if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startOverlay()
        }
    }

    val exportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val exportImage = importedPng
            val exportMarks = marks
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        renderSightPng(exportImage, exportMarks)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: error("Could not open the selected export location.")
                    }
                    Toast.makeText(context, "Transparent sight PNG exported", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context, "Export failed: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val pngPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val decoded = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            ProjectStore.decodePng(stream)
                        } ?: error("Could not read the selected PNG.")
                    }
                    val maxDimension = 420f
                    val factor = minOf(
                        1f,
                        maxDimension / maxOf(decoded.width, decoded.height).toFloat()
                    )
                    val width = decoded.width * factor
                    val height = decoded.height * factor
                    importedPng = ImportedPng(
                        bitmap = decoded,
                        x = -width / 2f,
                        y = -height / 2f,
                        width = width,
                        height = height
                    )
                    imageSelected = true
                    selectedTool = "SELECT"
                    propertiesOpen = true
                    layersOpen = false
                    toolsOpen = false
                } catch (error: Exception) {
                    Toast.makeText(context, "Import failed: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    ImmersiveMode(true)

    BackHandler {
        when {
            toolsOpen -> toolsOpen = false
            layersOpen -> layersOpen = false
            propertiesOpen -> propertiesOpen = false
            else -> leaveWorkspace()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(BG)) {
        val compact = maxWidth < 760.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).background(PANEL)
                    .border(1.dp, LINE).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarItem("← HOME", leaveWorkspace, CYAN)
                ToolbarDivider()
                Text(
                    project.name.uppercase(),
                    color = TEXT,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 130.dp)
                )
                ToolbarItem("IMPORT PNG", { pngPicker.launch(arrayOf("image/png")) }, CYAN)
                ToolbarItem("SAVE", {
                    onSave(project.copy(image = importedPng, marks = marks))
                }, CYAN)
                ToolbarItem("PROJECT FILE", {
                    projectExport.launch("${project.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.scoped")
                }, CYAN)
                ToolbarItem("EXPORT PNG", {
                    exportPicker.launch("${project.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.png")
                }, CYAN)
                ToolbarItem(if (orthographicGuide) "ORTHO ON" else "ORTHO OFF", {
                    orthographicGuide = !orthographicGuide
                })
                ToolbarItem(if (overlayActive) "STOP OVERLAY" else "OVERLAY", toggleOverlay, CYAN)
                ToolbarItem("${(viewportZoom * 100).roundToInt()}%", {
                    viewportZoom = 1f
                    viewportOffset = Offset.Zero
                })
                ToolbarItem("TOOLS", {
                    toolsOpen = !toolsOpen
                    layersOpen = false
                })
                ToolbarItem("LAYERS", {
                    layersOpen = !layersOpen
                    toolsOpen = false
                })
                ToolbarItem("PROPERTIES", { propertiesOpen = !propertiesOpen })
            }

            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    EditorCanvas(
                        modifier = Modifier.fillMaxSize(),
                        image = importedPng,
                        imageSelected = imageSelected,
                        selectedTool = selectedTool,
                        markColor = selectedColor,
                        orthographicGuide = orthographicGuide,
                        viewportOffset = viewportOffset,
                        viewportZoom = viewportZoom,
                        marks = marks,
                        previewMark = previewMark,
                        onViewportChange = { offset, zoom ->
                            viewportOffset = offset
                            viewportZoom = zoom
                        },
                        onImageChange = { importedPng = it },
                        onImageSelected = { imageSelected = it },
                        onMarksChange = { marks = it },
                        onPreviewChange = { previewMark = it },
                        onTextPlacement = { position ->
                            textValue = ""
                            textPosition = position
                        }
                    )
                    Text(
                        "CANVAS / ${if (importedPng == null && marks.isEmpty()) "EMPTY" else "SIGHT"}",
                        color = MUTED,
                        fontSize = 9.sp,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    )
                }

                if (!compact) {
                    AnimatedVisibility(
                        visible = propertiesOpen,
                        enter = slideInHorizontally { it } + fadeIn(),
                        exit = slideOutHorizontally { it } + fadeOut()
                    ) {
                        ImagePropertiesPanel(
                            image = importedPng,
                            imageSelected = imageSelected,
                            onImageChange = { importedPng = it },
                            onImageSelected = { imageSelected = it },
                            modifier = Modifier.width(230.dp).fillMaxHeight()
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().height(27.dp).background(PANEL).border(1.dp, LINE),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SCOPED", color = CYAN, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 12.dp))
                Spacer(Modifier.weight(1f))
                Text("$selectedTool  /  ${listOfNotNull(importedPng).size + marks.size} OBJECTS",
                    color = MUTED, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }

        if (compact) {
            AnimatedVisibility(
                visible = propertiesOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 27.dp).zIndex(1f)
            ) {
                ImagePropertiesPanel(
                    image = importedPng,
                    imageSelected = imageSelected,
                    onImageChange = { importedPng = it },
                    onImageSelected = { imageSelected = it },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = toolsOpen || layersOpen,
            enter = slideInHorizontally { -it } + fadeIn(),
            exit = slideOutHorizontally { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).padding(top = 56.dp).zIndex(2f)
        ) {
            if (toolsOpen) {
                Column(
                    Modifier.width(if (compact) 155.dp else 185.dp).fillMaxHeight()
                        .background(PANEL).border(1.dp, LINE).verticalScroll(rememberScrollState()).padding(14.dp)
                ) {
                    Text("TOOLKIT", color = CYAN, fontSize = 12.sp)
                    Spacer(Modifier.height(16.dp))
                    listOf("SELECT", "HAND", "PEN", "LINE", "RECTANGLE", "ELLIPSE", "TEXT").forEach { tool ->
                        Text(
                            (if (selectedTool == tool) "●  " else "   ") + tool,
                            color = if (selectedTool == tool) CYAN else MUTED,
                            fontSize = 11.sp,
                            modifier = Modifier.fillMaxWidth().clickable { selectedTool = tool }.padding(vertical = 12.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("INK", color = MUTED, fontSize = 9.sp)
                    Row(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(
                            0xFFFFFFFF.toInt(),
                            0xFFFF4B4B.toInt(),
                            0xFF63FF8A.toInt(),
                            0xFFFFD75E.toInt()
                        ).forEach { color ->
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .background(Color(color), RoundedCornerShape(50))
                                    .border(
                                        if (selectedColor == color) 2.dp else 1.dp,
                                        if (selectedColor == color) CYAN else LINE,
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { selectedColor = color }
                            )
                        }
                    }
                    Text("Drag to draw. Select moves images; Hand pans and zooms.", color = MUTED, fontSize = 9.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "OVERLAY SIZE  ${(overlayScale * 100).roundToInt()}%",
                        color = MUTED,
                        fontSize = 9.sp
                    )
                    Slider(
                        value = overlayScale,
                        onValueChange = { overlayScale = it },
                        valueRange = 0.25f..1.5f
                    )
                    TextButton(onClick = toggleOverlay) {
                        Text(if (overlayActive) "STOP OVERLAY" else "ENABLE OVERLAY")
                    }
                }
            } else {
                Column(
                    Modifier.width(if (compact) 190.dp else 210.dp).fillMaxHeight()
                        .background(PANEL).border(1.dp, LINE).verticalScroll(rememberScrollState()).padding(14.dp)
                ) {
                    Text("LAYER STRUCTURE", color = CYAN, fontSize = 12.sp)
                    Spacer(Modifier.height(18.dp))
                    if (importedPng == null && marks.isEmpty()) {
                        Text("No objects in this project.", color = MUTED, fontSize = 11.sp)
                    } else {
                        importedPng?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("▧  Imported PNG", color = TEXT, fontSize = 10.sp, modifier = Modifier.weight(1f).clickable { imageSelected = true })
                                Text("×", color = MUTED, modifier = Modifier.clickable { importedPng = null; imageSelected = false }.padding(6.dp))
                            }
                        }
                        marks.forEachIndexed { index, mark ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${mark.type} ${index + 1}",
                                    color = TEXT,
                                    fontSize = 10.sp,
                                    modifier = Modifier.weight(1f).padding(vertical = 7.dp)
                                )
                                Text("×", color = MUTED, modifier = Modifier.clickable {
                                    marks = marks.toMutableList().also { it.removeAt(index) }
                                }.padding(6.dp))
                            }
                        }
                    }
                }
            }
        }

        if (textPosition != null) {
            AlertDialog(
                onDismissRequest = { textPosition = null },
                title = { Text("Add sight label") },
                text = {
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        singleLine = true,
                        label = { Text("Text") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (textValue.isNotBlank()) {
                            marks = marks + SightMark(
                                type = "TEXT",
                                points = listOf(textPosition!!),
                                color = selectedColor,
                                text = textValue,
                                strokeWidth = 18f
                            )
                        }
                        textPosition = null
                    }) { Text("ADD") }
                },
                dismissButton = {
                    TextButton(onClick = { textPosition = null }) { Text("CANCEL") }
                }
            )
        }
    }
}

@Composable
private fun ImagePropertiesPanel(
    image: ImportedPng?,
    imageSelected: Boolean,
    onImageChange: (ImportedPng?) -> Unit,
    onImageSelected: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.background(PANEL).border(1.dp, LINE).verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("PROPERTIES", color = CYAN, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        if (image == null || !imageSelected) {
            Text("NO SELECTION", color = MUTED, fontSize = 10.sp)
            Text("Select an image layer to transform it.", color = MUTED, fontSize = 11.sp)
        } else {
            Text("PNG IMAGE", color = TEXT, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            PropertyLine("WIDTH", "${image.width.roundToInt()} px")
            PropertyLine("HEIGHT", "${image.height.roundToInt()} px")
            Spacer(Modifier.height(10.dp))
            Text("TRANSFORM", color = MUTED, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = {
                        onImageChange(image.copy(width = image.width * 0.9f, height = image.height * 0.9f))
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text("−10%") }
                Button(
                    onClick = {
                        onImageChange(image.copy(width = image.width * 1.1f, height = image.height * 1.1f))
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text("+10%") }
            }
            TextButton(onClick = {
                val ratio = image.bitmap.width.toFloat() / image.bitmap.height.toFloat()
                val width = minOf(420f, maxOf(image.bitmap.width, image.bitmap.height).toFloat())
                val normalizedWidth = if (image.bitmap.width >= image.bitmap.height) width else width * ratio
                onImageChange(image.copy(width = normalizedWidth, height = normalizedWidth / ratio))
            }) { Text("RESET SIZE") }
            TextButton(onClick = {
                onImageChange(null)
                onImageSelected(false)
            }) { Text("REMOVE IMAGE", color = Color(0xFFFF8A8A)) }
        }
    }
}

@Composable
private fun EditorCanvas(
    modifier: Modifier,
    image: ImportedPng?,
    imageSelected: Boolean,
    selectedTool: String,
    markColor: Int,
    orthographicGuide: Boolean,
    viewportOffset: Offset,
    viewportZoom: Float,
    marks: List<SightMark>,
    previewMark: SightMark?,
    onViewportChange: (Offset, Float) -> Unit,
    onImageChange: (ImportedPng?) -> Unit,
    onImageSelected: (Boolean) -> Unit,
    onMarksChange: (List<SightMark>) -> Unit,
    onPreviewChange: (SightMark?) -> Unit,
    onTextPlacement: (Offset) -> Unit
) {
    val currentImage by rememberUpdatedState(image)
    val currentImageSelected by rememberUpdatedState(imageSelected)
    val currentTool by rememberUpdatedState(selectedTool)
    val currentColor by rememberUpdatedState(markColor)
    val currentOrthographicGuide by rememberUpdatedState(orthographicGuide)
    val currentViewportOffset by rememberUpdatedState(viewportOffset)
    val currentViewportZoom by rememberUpdatedState(viewportZoom)
    val currentMarks by rememberUpdatedState(marks)
    val currentOnImageChange by rememberUpdatedState(onImageChange)
    val currentOnImageSelected by rememberUpdatedState(onImageSelected)
    val currentOnViewportChange by rememberUpdatedState(onViewportChange)
    val currentOnMarksChange by rememberUpdatedState(onMarksChange)
    val currentOnPreviewChange by rememberUpdatedState(onPreviewChange)
    val currentOnTextPlacement by rememberUpdatedState(onTextPlacement)

    Canvas(
        modifier = modifier
            .background(Color(0xFF080C11))
            .pointerInput(selectedTool) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val origin = Offset(size.width / 2f, size.height / 2f)
                    fun worldPoint(position: Offset): Offset =
                        (position - origin - currentViewportOffset) / currentViewportZoom

                    val start = worldPoint(down.position)
                    val activeTool = currentTool
                    val startImage = currentImage
                    var movingImage = startImage
                    val hitImage = startImage != null &&
                        start.x >= startImage.x && start.x <= startImage.x + startImage.width &&
                        start.y >= startImage.y && start.y <= startImage.y + startImage.height
                    val drawingTool = activeTool in setOf("PEN", "LINE", "RECTANGLE", "ELLIPSE")
                    var previous = down.position
                    var lastWorld = start
                    var points = listOf(start)
                    var previousSpan = 0f
                    var moved = false

                    if (activeTool == "SELECT") currentOnImageSelected(hitImage)
                    if (activeTool == "TEXT") {
                        currentOnTextPlacement(start)
                    } else if (drawingTool) {
                        currentOnPreviewChange(SightMark(activeTool, points, currentColor))
                    }

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - previous
                        val world = worldPoint(change.position)

                        if (pressed.size > 1) {
                            val centroid = pressed.map { it.position }.reduce { a, b -> a + b } / pressed.size.toFloat()
                            val span = pressed.map { (it.position - centroid).getDistance() }.average().toFloat() * 2f
                            val zoomFactor = if (previousSpan > 0f && span > 0f) span / previousSpan else 1f
                            currentOnViewportChange(
                                currentViewportOffset + (centroid - previous),
                                (currentViewportZoom * zoomFactor).coerceIn(0.2f, 5f)
                            )
                            previousSpan = span
                        } else {
                            if (delta.getDistance() > 0f) moved = true
                            when (activeTool) {
                                "HAND" -> currentOnViewportChange(currentViewportOffset + delta, currentViewportZoom)
                                "SELECT" -> {
                                    if (hitImage && currentImageSelected) {
                                        movingImage?.let { activeImage ->
                                            val updated = activeImage.copy(
                                                x = activeImage.x + (world.x - lastWorld.x),
                                                y = activeImage.y + (world.y - lastWorld.y)
                                            )
                                            movingImage = updated
                                            currentOnImageChange(updated)
                                        }
                                    }
                                }
                                else -> if (drawingTool) {
                                    val drawPoint = if (activeTool == "LINE" && currentOrthographicGuide) {
                                        val dx = world.x - start.x
                                        val dy = world.y - start.y
                                        if (kotlin.math.abs(dx) >= kotlin.math.abs(dy)) {
                                            Offset(world.x, start.y)
                                        } else {
                                            Offset(start.x, world.y)
                                        }
                                    } else world
                                    points = if (activeTool == "PEN") points + drawPoint else listOf(start, drawPoint)
                                    currentOnPreviewChange(SightMark(activeTool, points, currentColor))
                                }
                            }
                            previousSpan = 0f
                        }
                        lastWorld = world
                        previous = change.position
                        change.consume()
                    }

                    if (drawingTool && (moved || activeTool == "PEN")) {
                        currentOnMarksChange(currentMarks + SightMark(activeTool, points, currentColor))
                    }
                    currentOnPreviewChange(null)
                }
            }
    ) {
        // Checkerboard makes transparent pixels visibly distinct from opaque pixels.
        val cell = 18.dp.toPx()
        val light = Color(0xFF202A34)
        val dark = Color(0xFF151D26)
        var row = 0
        var y = 0f
        while (y < size.height) {
            var col = 0
            var x = 0f
            while (x < size.width) {
                drawRect(if ((row + col) % 2 == 0) light else dark, Offset(x, y), androidx.compose.ui.geometry.Size(cell, cell))
                x += cell
                col++
            }
            y += cell
            row++
        }

        val gridSpacing = 30.dp.toPx() * viewportZoom
        if (gridSpacing >= 8f) {
            val startX = ((viewportOffset.x % gridSpacing) + gridSpacing) % gridSpacing
            val startY = ((viewportOffset.y % gridSpacing) + gridSpacing) % gridSpacing
            var gx = startX
            while (gx < size.width) {
                drawLine(Color(0x183B6579), Offset(gx, 0f), Offset(gx, size.height), 0.7f)
                gx += gridSpacing
            }
            var gy = startY
            while (gy < size.height) {
                drawLine(Color(0x183B6579), Offset(0f, gy), Offset(size.width, gy), 0.7f)
                gy += gridSpacing
            }
        }

        if (orthographicGuide) {
            val center = Offset(size.width / 2f, size.height / 2f) + viewportOffset
            val radius = 20.dp.toPx()
            val guide = Color(0x7449C8E8)
            drawLine(guide, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), 1.dp.toPx())
            drawLine(guide, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), 1.dp.toPx())
            drawCircle(guide, radius = 2.dp.toPx(), center = center)
        }

        fun screen(point: Offset) =
            Offset(size.width / 2f, size.height / 2f) + viewportOffset + point * viewportZoom

        fun drawMark(mark: SightMark) {
            val color = Color(mark.color)
            val stroke = mark.strokeWidth * viewportZoom
            val points = mark.points.map(::screen)
            when (mark.type) {
                "PEN", "LINE" -> {
                    if (mark.type == "PEN" && points.size == 1) {
                        drawCircle(color, radius = stroke / 2f, center = points.first())
                    }
                    points.zipWithNext().forEach { (from, to) ->
                        drawLine(color, from, to, strokeWidth = stroke)
                    }
                }
                "RECTANGLE" -> if (points.size >= 2) {
                    val a = points.first()
                    val b = points.last()
                    drawRect(color, Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                        androidx.compose.ui.geometry.Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)),
                        style = Stroke(stroke))
                }
                "ELLIPSE" -> if (points.size >= 2) {
                    val a = points.first()
                    val b = points.last()
                    drawOval(color, Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                        androidx.compose.ui.geometry.Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)),
                        style = Stroke(stroke))
                }
                "TEXT" -> points.firstOrNull()?.let { point ->
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(
                            mark.text,
                            point.x,
                            point.y,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                this.color = mark.color
                                textSize = mark.strokeWidth * viewportZoom
                            }
                        )
                    }
                }
            }
        }

        if (image != null) {
            val topLeft = screen(Offset(image.x, image.y))
            val width = image.width * viewportZoom
            val height = image.height * viewportZoom
            drawImage(image.bitmap, IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)))
            if (selectedTool == "SELECT" && imageSelected) {
                drawRect(CYAN, topLeft, androidx.compose.ui.geometry.Size(width, height), style = Stroke(1.5f))
            }
        }
        marks.forEach(::drawMark)
        previewMark?.let(::drawMark)
    }
}

@Composable
fun WorkspaceToolbar(
    projectName: String,
    onHome: () -> Unit,
    onTools: () -> Unit,
    onLayers: () -> Unit,
    onProperties: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(PANEL)
            .border(1.dp, LINE)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarItem("← HOME", onHome, CYAN)
        ToolbarDivider()

        Text(
            projectName.uppercase(),
            color = TEXT,
            fontSize = 11.sp
        )

        Spacer(Modifier.weight(1f))

        ToolbarItem("TOOLS", onTools)
        ToolbarItem("LAYERS", onLayers)
        ToolbarItem("PROPERTIES", onProperties)
    }
}

@Composable
fun ToolbarItem(
    label: String,
    onClick: () -> Unit,
    color: Color = MUTED
) {
    Text(
        label,
        color = color,
        fontSize = 10.sp,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp)
    )
}

@Composable
fun ToolbarDivider() {
    Box(
        Modifier
            .padding(horizontal = 10.dp)
            .width(1.dp)
            .height(22.dp)
            .background(LINE)
    )
}

@Composable
fun CanvasWorkspace(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier.background(Color(0xFF080C11))
    ) {
        val spacing = 30.dp.toPx()
        val grid = Color(0x183B6579)

        var x = 0f
        while (x < size.width) {
            drawLine(
                grid,
                androidx.compose.ui.geometry.Offset(x, 0f),
                androidx.compose.ui.geometry.Offset(x, size.height),
                0.7f
            )
            x += spacing
        }

        var y = 0f
        while (y < size.height) {
            drawLine(
                grid,
                androidx.compose.ui.geometry.Offset(0f, y),
                androidx.compose.ui.geometry.Offset(size.width, y),
                0.7f
            )
            y += spacing
        }
    }
}

@Composable
fun ToolsDrawer() {
    Column(
        Modifier
            .width(185.dp)
            .fillMaxHeight()
            .background(PANEL)
            .border(1.dp, LINE)
            .padding(14.dp)
    ) {
        Text("TOOLKIT", color = CYAN, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))

        listOf(
            "SELECT",
            "MOVE",
            "LINE",
            "RECTANGLE",
            "ELLIPSE",
            "TEXT",
            "PEN"
        ).forEachIndexed { index, name ->
            Text(
                "${index + 1}   $name",
                color = MUTED,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { }
                    .padding(vertical = 12.dp)
            )
        }
    }
}

@Composable
fun LayersDrawer() {
    Column(
        Modifier
            .width(210.dp)
            .fillMaxHeight()
            .background(PANEL)
            .border(1.dp, LINE)
            .padding(14.dp)
    ) {
        Text("LAYER STRUCTURE", color = CYAN, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        Text("No objects in this project.", color = MUTED, fontSize = 11.sp)
    }
}

@Composable
fun PropertiesDrawer() {
    Column(
        Modifier
            .width(230.dp)
            .fillMaxHeight()
            .background(PANEL)
            .border(1.dp, LINE)
            .padding(14.dp)
    ) {
        Text("PROPERTIES", color = CYAN, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        Text("NO SELECTION", color = MUTED, fontSize = 10.sp)
        Spacer(Modifier.height(16.dp))
        Text("POSITION", color = MUTED, fontSize = 10.sp)
        PropertyLine("X", "—")
        PropertyLine("Y", "—")
        Spacer(Modifier.height(14.dp))
        Text("DIMENSIONS", color = MUTED, fontSize = 10.sp)
        PropertyLine("WIDTH", "—")
        PropertyLine("HEIGHT", "—")
        Spacer(Modifier.height(14.dp))
        Text("APPEARANCE", color = MUTED, fontSize = 10.sp)
        PropertyLine("OPACITY", "—")
    }
}

@Composable
fun PropertyLine(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = MUTED, fontSize = 10.sp)
        Text(value, color = TEXT, fontSize = 10.sp)
    }
}
