
package com.scoped.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF090D12)
private val Panel = Color(0xFF111923)
private val PanelLight = Color(0xFF182330)
private val Cyan = Color(0xFF49C8E8)
private val Muted = Color(0xFF8193A5)
private val White = Color(0xFFE5EDF4)
private val BorderColor = Color(0xFF253747)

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
            background = Background,
            surface = Panel,
            primary = Cyan,
            onPrimary = Background,
            onBackground = White,
            onSurface = White,
            secondary = Muted
        ),
        content = content
    )
}

@Composable
fun ScopedApp() {
    var selectedSection by remember { mutableStateOf("WORKSPACE") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
    ) {
        TopBar()

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NavigationPanel(
                selected = selectedSection,
                onSelect = { selectedSection = it }
            )

            WorkspacePanel(
                modifier = Modifier.weight(1f)
            )

            InspectorPanel()
        }

        BottomBar()
    }
}

@Composable
fun TopBar() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .background(Panel)
            .border(
                width = 1.dp,
                color = BorderColor
            )
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "S/",
            color = Cyan,
            fontSize = 24.sp
        )

        Spacer(Modifier.width(10.dp))

        Text(
            "SCOPED",
            color = White,
            fontSize = 19.sp
        )

        Spacer(Modifier.width(18.dp))

        Text(
            "GRAPHICS WORKSPACE",
            color = Muted,
            fontSize = 10.sp
        )

        Spacer(Modifier.weight(1f))

        Text(
            "SYSTEM READY",
            color = Cyan,
            fontSize = 10.sp
        )

        Spacer(Modifier.width(16.dp))

        Text(
            "0.2.0",
            color = Muted,
            fontSize = 11.sp
        )
    }
}

@Composable
fun NavigationPanel(
    selected: String,
    onSelect: (String) -> Unit
) {
    val items = listOf(
        "WORKSPACE",
        "PROJECTS",
        "OBJECTS",
        "SETTINGS"
    )

    Column(
        modifier = Modifier
            .width(145.dp)
            .fillMaxHeight()
            .background(Panel, RoundedCornerShape(8.dp))
            .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
            .padding(9.dp)
    ) {
        Text(
            "NAVIGATION",
            color = Muted,
            fontSize = 10.sp,
            modifier = Modifier.padding(8.dp)
        )

        Spacer(Modifier.height(8.dp))

        items.forEach { item ->
            val active = selected == item

            Surface(
                onClick = { onSelect(item) },
                color = if (active) PanelLight else Color.Transparent,
                shape = RoundedCornerShape(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .background(
                                if (active) Cyan else Muted,
                                RoundedCornerShape(50)
                            )
                    )

                    Spacer(Modifier.width(9.dp))

                    Text(
                        item,
                        color = if (active) Cyan else Muted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Text(
            "SCOPED PROJECT",
            color = Muted,
            fontSize = 9.sp
        )
        Text(
            "LOCAL SESSION",
            color = Cyan,
            fontSize = 9.sp
        )
    }
}

@Composable
fun WorkspacePanel(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(Panel, RoundedCornerShape(8.dp))
            .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "WORKSPACE",
                color = White,
                fontSize = 12.sp
            )

            Spacer(Modifier.weight(1f))

            Text(
                "1920 × 1080",
                color = Muted,
                fontSize = 10.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(
                    Color(0xFF080C11),
                    RoundedCornerShape(5.dp)
                )
                .border(
                    1.dp,
                    BorderColor,
                    RoundedCornerShape(5.dp)
                )
        ) {
            AmbientCanvas(
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "NO ACTIVE DOCUMENT",
                    color = Cyan,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(7.dp))

                Text(
                    "Create or open a project to begin.",
                    color = Muted,
                    fontSize = 10.sp
                )
            }

            Text(
                "CANVAS / 001",
                color = Muted,
                fontSize = 9.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("ZOOM 100%", color = Muted, fontSize = 9.sp)
            Text("GRID ENABLED", color = Cyan, fontSize = 9.sp)
        }
    }
}

@Composable
fun AmbientCanvas(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ambient")

    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 12000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambientDrift"
    )

    Canvas(modifier = modifier) {
        val center = Offset(
            x = size.width * (0.2f + drift * 0.6f),
            y = size.height * 0.35f
        )

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x1835B8D8),
                    Color.Transparent
                ),
                center = center,
                radius = size.width * 0.75f
            )
        )

        val gridSpacing = 28.dp.toPx()
        val gridColor = Color(0x183B6579)

        var x = 0f
        while (x < size.width) {
            drawLine(
                gridColor,
                Offset(x, 0f),
                Offset(x, size.height),
                strokeWidth = 0.6f
            )
            x += gridSpacing
        }

        var y = 0f
        while (y < size.height) {
            drawLine(
                gridColor,
                Offset(0f, y),
                Offset(size.width, y),
                strokeWidth = 0.6f
            )
            y += gridSpacing
        }
    }
}

@Composable
fun InspectorPanel() {
    Column(
        modifier = Modifier
            .width(190.dp)
            .fillMaxHeight()
            .background(Panel, RoundedCornerShape(8.dp))
            .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        Text(
            "INSPECTOR",
            color = White,
            fontSize = 12.sp
        )

        Spacer(Modifier.height(16.dp))

        Text("OBJECT PROPERTIES", color = Cyan, fontSize = 9.sp)

        Spacer(Modifier.height(10.dp))

        Text("Position", color = Muted, fontSize = 10.sp)
        PropertyPlaceholder("X: —")
        PropertyPlaceholder("Y: —")

        Spacer(Modifier.height(12.dp))

        Text("Dimensions", color = Muted, fontSize = 10.sp)
        PropertyPlaceholder("Width: —")
        PropertyPlaceholder("Height: —")

        Spacer(Modifier.height(12.dp))

        Text("Appearance", color = Muted, fontSize = 10.sp)
        PropertyPlaceholder("Opacity: —")

        Spacer(Modifier.weight(1f))

        Text(
            "NO OBJECT SELECTED",
            color = Muted,
            fontSize = 9.sp
        )
    }
}

@Composable
fun PropertyPlaceholder(value: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 5.dp)
            .background(
                PanelLight,
                RoundedCornerShape(4.dp)
            )
            .padding(8.dp)
    ) {
        Text(
            value,
            color = Muted,
            fontSize = 10.sp
        )
    }
}

@Composable
fun BottomBar() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(29.dp)
            .background(Panel)
            .border(1.dp, BorderColor)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "SCOPED",
            color = Cyan,
            fontSize = 9.sp
        )

        Spacer(Modifier.weight(1f))

        Text(
            "READY  |  NO DOCUMENT",
            color = Muted,
            fontSize = 9.sp
        )
    }
}
