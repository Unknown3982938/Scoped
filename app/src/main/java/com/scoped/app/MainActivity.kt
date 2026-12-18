
package com.scoped.app

import android.os.Bundle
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.app.Activity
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
    var projectName by remember { mutableStateOf("Untitled Project") }

    if (inWorkspace) {
        WorkspaceScreen(
            projectName = projectName,
            onExit = { inWorkspace = false }
        )
    } else {
        HomeScreen(
            onCreate = {
                projectName = "Untitled Project"
                inWorkspace = true
            },
            onOpen = { name ->
                projectName = name
                inWorkspace = true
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
    onCreate: () -> Unit,
    onOpen: (String) -> Unit
) {
    var section by remember { mutableStateOf("OVERVIEW") }

    Box(
        Modifier
            .fillMaxSize()
            .background(BG)
    ) {
        AmbientBackground(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(PANEL)
                    .border(1.dp, LINE)
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("S/", color = CYAN, fontSize = 27.sp)
                Spacer(Modifier.width(12.dp))
                Text("SCOPED", color = TEXT, fontSize = 21.sp)
                Spacer(Modifier.weight(1f))
                Text("GRAPHICS SYSTEM", color = MUTED, fontSize = 10.sp)
            }

            Row(
                Modifier
                    .fillMaxSize()
                    .padding(22.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                Column(
                    Modifier
                        .width(175.dp)
                        .fillMaxHeight()
                ) {
                    Text(
                        "APPLICATION",
                        color = MUTED,
                        fontSize = 10.sp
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
                        fontSize = 29.sp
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                HomeAction(
                                    title = "NEW PROJECT",
                                    description = "Start with an empty canvas",
                                    onClick = onCreate
                                )

                                HomeAction(
                                    title = "OPEN PROJECT",
                                    description = "Open a recent project",
                                    onClick = { onOpen("Untitled Project") }
                                )
                            }

                            Spacer(Modifier.height(30.dp))

                            Text(
                                "RECENT PROJECTS",
                                color = MUTED,
                                fontSize = 11.sp
                            )

                            Spacer(Modifier.height(12.dp))

                            Text(
                                "No saved projects yet.",
                                color = MUTED,
                                fontSize = 13.sp
                            )
                        }
                    }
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
    onClick: () -> Unit
) {
    Column(
        Modifier
            .width(210.dp)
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

@Composable
fun WorkspaceScreen(
    projectName: String,
    onExit: () -> Unit
) {
    var toolsOpen by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var propertiesOpen by remember { mutableStateOf(false) }

    ImmersiveMode(true)

    BackHandler {
        when {
            toolsOpen -> toolsOpen = false
            layersOpen -> layersOpen = false
            propertiesOpen -> propertiesOpen = false
            else -> onExit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(BG)
    ) {
        Column(Modifier.fillMaxSize()) {
            WorkspaceToolbar(
                projectName = projectName,
                onHome = onExit,
                onTools = {
                    toolsOpen = !toolsOpen
                    layersOpen = false
                },
                onLayers = {
                    layersOpen = !layersOpen
                    toolsOpen = false
                },
                onProperties = {
                    propertiesOpen = !propertiesOpen
                }
            )

            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    CanvasWorkspace(Modifier.fillMaxSize())

                    Text(
                        "CANVAS  /  001",
                        color = MUTED,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    )

                    Text(
                        "100%",
                        color = CYAN,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                    )
                }

                AnimatedVisibility(
                    visible = propertiesOpen,
                    enter = slideInHorizontally { it } + fadeIn(),
                    exit = slideOutHorizontally { it } + fadeOut()
                ) {
                    PropertiesDrawer()
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(27.dp)
                    .background(PANEL)
                    .border(1.dp, LINE),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "SCOPED",
                    color = CYAN,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Spacer(Modifier.weight(1f))

                Text(
                    "READY  /  $projectName",
                    color = MUTED,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = toolsOpen || layersOpen,
            enter = slideInHorizontally { -it } + fadeIn(),
            exit = slideOutHorizontally { -it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 58.dp)
                .zIndex(2f)
        ) {
            if (toolsOpen) {
                ToolsDrawer()
            } else {
                LayersDrawer()
            }
        }

        // Swipe from the left edge toward the right to leave the editor.
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(24.dp)
                .fillMaxHeight()
                .zIndex(3f)
                .pointerInput(Unit) {
                    var distance = 0f

                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, amount ->
                            distance += amount
                        },
                        onDragEnd = {
                            if (distance > 110f) {
                                onExit()
                            }
                            distance = 0f
                        },
                        onHorizontalDragCancel = {
                            distance = 0f
                        }
                    )
                }
        )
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
