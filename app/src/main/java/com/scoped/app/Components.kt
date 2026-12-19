package com.scoped.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
// Text
// ---------------------------------------------------------------------------------------------

@Composable
fun ScText(
    text: String,
    size: TextUnit = 14.sp,
    color: Color = Ink.Text,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        letterSpacing = letterSpacing,
        textAlign = align,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    ScText(
        text.uppercase(),
        size = 11.sp,
        color = Ink.Muted,
        weight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        modifier = modifier
    )
}

// ---------------------------------------------------------------------------------------------
// Surfaces and controls
// ---------------------------------------------------------------------------------------------

fun Modifier.panel(radius: Dp = 16.dp, fill: Color = Ink.Surface): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(fill)
        .border(1.dp, Ink.Outline, shape)
}

@Composable
fun ScButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    glyph: GlyphKind? = null,
    danger: Boolean = false,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(12.dp)
    val background = when {
        !enabled -> Ink.SurfaceHigh
        primary -> Ink.Accent
        else -> Ink.SurfaceHigh
    }
    val foreground = when {
        !enabled -> Ink.Muted
        primary -> Ink.OnAccent
        danger -> Ink.Danger
        else -> Ink.Text
    }
    Row(
        modifier = modifier
            .heightIn(min = if (compact) 36.dp else 46.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, if (primary && enabled) Ink.Accent else Ink.Outline, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (glyph != null) {
            Glyph(glyph, tint = foreground, size = if (compact) 16.dp else 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        ScText(
            text,
            size = if (compact) 13.sp else 15.sp,
            color = foreground,
            weight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun IconBtn(
    glyph: GlyphKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color = Ink.Text
) {
    val shape = RoundedCornerShape(10.dp)
    val color = when {
        !enabled -> Ink.Muted.copy(alpha = 0.4f)
        selected -> Ink.Accent
        else -> tint
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (selected) Ink.AccentDim else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Glyph(glyph, tint = color, size = 22.dp)
    }
}

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) Ink.AccentDim else Ink.SurfaceHigh)
            .border(1.dp, if (selected) Ink.Accent else Ink.Outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        ScText(
            text,
            size = 12.sp,
            color = if (selected) Ink.Accent else Ink.Text,
            weight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ScText(label, size = 12.sp, color = Ink.Muted)
            ScText(valueText, size = 12.sp, color = Ink.Text, weight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Ink.Accent,
                activeTrackColor = Ink.Accent,
                inactiveTrackColor = Ink.Outline
            )
        )
    }
}

@Composable
fun ScSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Ink.OnAccent,
            checkedTrackColor = Ink.Accent,
            checkedBorderColor = Ink.Accent,
            uncheckedThumbColor = Ink.Muted,
            uncheckedTrackColor = Ink.SurfaceHigh,
            uncheckedBorderColor = Ink.Outline
        )
    )
}

@Composable
fun StatusDot(color: Color, size: Dp = 10.dp) {
    Box(
        Modifier
            .size(size)
            .background(color, CircleShape)
    )
}

// ---------------------------------------------------------------------------------------------
// Sight previews
// ---------------------------------------------------------------------------------------------

internal fun DrawScope.drawChecker(cell: Float, base: Color, alt: Color) {
    drawRect(base)
    var row = 0
    var y = 0f
    while (y < size.height) {
        var col = 0
        var x = 0f
        while (x < size.width) {
            if ((row + col) % 2 == 1) {
                drawRect(alt, Offset(x, y), Size(cell, cell))
            }
            x += cell
            col++
        }
        y += cell
        row++
    }
}

/** A sight thumbnail on a transparency checkerboard. */
@Composable
internal fun SightThumb(bitmap: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp))) {
        Canvas(Modifier.matchParentSize()) {
            drawChecker(10.dp.toPx(), Color(0xFF10161D), Color(0xFF171F28))
        }
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.matchParentSize())
        }
    }
}

/** The Scoped mark: the same reticle as the launcher icon. */
@Composable
fun ReticleLogo(size: Dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.minDimension / 108f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF212C38), Color(0xFF0B0F14))),
            cornerRadius = CornerRadius(24f * u, 24f * u)
        )
        val c = Offset(54f * u, 54f * u)
        val amber = Color(0xFFFFB020)
        val white = Color(0xFFEAF0F6)
        drawCircle(amber, radius = 18f * u, center = c, style = Stroke(3.5f * u))
        val round = StrokeCap.Round
        // Long outer ticks.
        drawLine(amber, Offset(54f * u, 28f * u), Offset(54f * u, 22f * u), 3.5f * u, round)
        drawLine(amber, Offset(54f * u, 80f * u), Offset(54f * u, 86f * u), 3.5f * u, round)
        drawLine(amber, Offset(28f * u, 54f * u), Offset(22f * u, 54f * u), 3.5f * u, round)
        drawLine(amber, Offset(80f * u, 54f * u), Offset(86f * u, 54f * u), 3.5f * u, round)
        // Short inner ticks.
        drawLine(white, Offset(54f * u, 42f * u), Offset(54f * u, 47f * u), 3f * u, round)
        drawLine(white, Offset(54f * u, 61f * u), Offset(54f * u, 66f * u), 3f * u, round)
        drawLine(white, Offset(42f * u, 54f * u), Offset(47f * u, 54f * u), 3f * u, round)
        drawLine(white, Offset(61f * u, 54f * u), Offset(66f * u, 54f * u), 3f * u, round)
        drawCircle(Color(0xFFFF5A4D), radius = 2.8f * u, center = c)
    }
}

// ---------------------------------------------------------------------------------------------
// Glyphs: a small hand-drawn icon set so the app needs no icon library.
// ---------------------------------------------------------------------------------------------

enum class GlyphKind {
    Select, Pan, Pen, Line, Rect, Oval, Label,
    Undo, Redo, Import, Save, Export,
    Back, Close, ChevronLeft, ChevronRight, ChevronUp, ChevronDown,
    Eye, EyeOff, Layers, Reticle, Trash, Check, Play, Stop,
    Plus, Minus, Grip, Fit, Backdrop, Gear
}

@Composable
fun Glyph(kind: GlyphKind, modifier: Modifier = Modifier, tint: Color = Ink.Text, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val line = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun seg(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), 2f * u, StrokeCap.Round)

        fun poly(vararg pts: Float, close: Boolean = false) {
            val path = Path()
            path.moveTo(pts[0] * u, pts[1] * u)
            var i = 2
            while (i < pts.size) {
                path.lineTo(pts[i] * u, pts[i + 1] * u)
                i += 2
            }
            if (close) path.close()
            drawPath(path, tint, style = line)
        }

        when (kind) {
            GlyphKind.Select -> poly(5f, 3f, 5f, 18f, 9f, 14.5f, 12f, 21f, 14.5f, 20f, 11.5f, 13.5f, 17f, 13f, close = true)
            GlyphKind.Pan -> {
                seg(12f, 3f, 12f, 21f)
                seg(3f, 12f, 21f, 12f)
                poly(9f, 6f, 12f, 3f, 15f, 6f)
                poly(9f, 18f, 12f, 21f, 15f, 18f)
                poly(6f, 9f, 3f, 12f, 6f, 15f)
                poly(18f, 9f, 21f, 12f, 18f, 15f)
            }
            GlyphKind.Pen -> {
                poly(4f, 20f, 5f, 15f, 16f, 4f, 20f, 8f, 9f, 19f, close = true)
                seg(13f, 7f, 17f, 11f)
            }
            GlyphKind.Line -> {
                seg(5f, 19f, 19f, 5f)
                drawCircle(tint, 2f * u, p(5f, 19f))
                drawCircle(tint, 2f * u, p(19f, 5f))
            }
            GlyphKind.Rect -> drawRoundRect(
                tint, p(4f, 6f), Size(16f * u, 12f * u), CornerRadius(1.5f * u, 1.5f * u), style = line
            )
            GlyphKind.Oval -> drawOval(tint, p(3.5f, 6f), Size(17f * u, 12f * u), style = line)
            GlyphKind.Label -> {
                seg(6f, 6f, 18f, 6f)
                seg(12f, 6f, 12f, 19f)
                seg(9f, 19f, 15f, 19f)
            }
            GlyphKind.Undo -> {
                poly(9f, 7f, 5f, 11f, 9f, 15f)
                val path = Path()
                path.moveTo(5f * u, 11f * u)
                path.lineTo(14f * u, 11f * u)
                path.cubicTo(20f * u, 11f * u, 20f * u, 19f * u, 14f * u, 19f * u)
                path.lineTo(10f * u, 19f * u)
                drawPath(path, tint, style = line)
            }
            GlyphKind.Redo -> {
                poly(15f, 7f, 19f, 11f, 15f, 15f)
                val path = Path()
                path.moveTo(19f * u, 11f * u)
                path.lineTo(10f * u, 11f * u)
                path.cubicTo(4f * u, 11f * u, 4f * u, 19f * u, 10f * u, 19f * u)
                path.lineTo(14f * u, 19f * u)
                drawPath(path, tint, style = line)
            }
            GlyphKind.Import -> {
                drawRoundRect(
                    tint, p(3.5f, 4.5f), Size(17f * u, 15f * u), CornerRadius(2f * u, 2f * u), style = line
                )
                drawCircle(tint, 1.6f * u, p(8.5f, 9.5f))
                poly(4f, 18f, 10f, 12f, 14f, 16f, 16.5f, 13.5f, 20f, 17f)
            }
            GlyphKind.Save -> {
                poly(5f, 4f, 17f, 4f, 20f, 7f, 20f, 20f, 4f, 20f, 4f, 5f, close = true)
                poly(8f, 4f, 8f, 9f, 15f, 9f, 15f, 4f)
                poly(7.5f, 20f, 7.5f, 14f, 16.5f, 14f, 16.5f, 20f)
            }
            GlyphKind.Export -> {
                seg(12f, 15f, 12f, 4f)
                poly(7f, 9f, 12f, 4f, 17f, 9f)
                poly(5f, 14f, 5f, 19f, 19f, 19f, 19f, 14f)
            }
            GlyphKind.Back -> poly(15f, 5f, 8f, 12f, 15f, 19f)
            GlyphKind.Close -> {
                seg(6f, 6f, 18f, 18f)
                seg(18f, 6f, 6f, 18f)
            }
            GlyphKind.ChevronLeft -> poly(15f, 5f, 8f, 12f, 15f, 19f)
            GlyphKind.ChevronRight -> poly(9f, 5f, 16f, 12f, 9f, 19f)
            GlyphKind.ChevronUp -> poly(5f, 15f, 12f, 8f, 19f, 15f)
            GlyphKind.ChevronDown -> poly(5f, 9f, 12f, 16f, 19f, 9f)
            GlyphKind.Eye -> {
                drawOval(tint, p(2.5f, 6.5f), Size(19f * u, 11f * u), style = line)
                drawCircle(tint, 2.6f * u, p(12f, 12f))
            }
            GlyphKind.EyeOff -> {
                drawOval(tint, p(2.5f, 6.5f), Size(19f * u, 11f * u), style = line)
                seg(4f, 20f, 20f, 4f)
            }
            GlyphKind.Layers -> {
                poly(12f, 4f, 21f, 9f, 12f, 14f, 3f, 9f, close = true)
                poly(3f, 13f, 12f, 18f, 21f, 13f)
            }
            GlyphKind.Reticle -> {
                drawCircle(tint, 6.5f * u, p(12f, 12f), style = line)
                seg(12f, 2.5f, 12f, 7f)
                seg(12f, 17f, 12f, 21.5f)
                seg(2.5f, 12f, 7f, 12f)
                seg(17f, 12f, 21.5f, 12f)
                drawCircle(tint, 1.2f * u, p(12f, 12f))
            }
            GlyphKind.Trash -> {
                seg(4.5f, 7f, 19.5f, 7f)
                poly(9f, 7f, 9f, 4.5f, 15f, 4.5f, 15f, 7f)
                poly(6.5f, 7f, 7.5f, 19.5f, 16.5f, 19.5f, 17.5f, 7f)
                seg(10f, 10.5f, 10f, 16f)
                seg(14f, 10.5f, 14f, 16f)
            }
            GlyphKind.Check -> poly(5f, 12.5f, 10f, 17.5f, 19f, 7f)
            GlyphKind.Play -> {
                val path = Path()
                path.moveTo(7f * u, 4.5f * u)
                path.lineTo(19f * u, 12f * u)
                path.lineTo(7f * u, 19.5f * u)
                path.close()
                drawPath(path, tint)
            }
            GlyphKind.Stop -> drawRoundRect(
                tint, p(6f, 6f), Size(12f * u, 12f * u), CornerRadius(2f * u, 2f * u)
            )
            GlyphKind.Plus -> {
                seg(12f, 5f, 12f, 19f)
                seg(5f, 12f, 19f, 12f)
            }
            GlyphKind.Minus -> seg(5f, 12f, 19f, 12f)
            GlyphKind.Grip -> {
                for (x in listOf(9f, 15f)) {
                    for (y in listOf(6f, 12f, 18f)) {
                        drawCircle(tint, 1.6f * u, p(x, y))
                    }
                }
            }
            GlyphKind.Fit -> {
                poly(4f, 9f, 4f, 4f, 9f, 4f)
                poly(15f, 4f, 20f, 4f, 20f, 9f)
                poly(20f, 15f, 20f, 20f, 15f, 20f)
                poly(9f, 20f, 4f, 20f, 4f, 15f)
            }
            GlyphKind.Backdrop -> {
                drawRoundRect(
                    tint, p(4f, 4f), Size(16f * u, 16f * u), CornerRadius(2.5f * u, 2.5f * u), style = line
                )
                drawRect(tint, p(4f, 4f), Size(8f * u, 8f * u))
                drawRect(tint, p(12f, 12f), Size(8f * u, 8f * u))
            }
            GlyphKind.Gear -> {
                drawCircle(tint, 3.4f * u, p(12f, 12f), style = line)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val dx = Math.cos(a).toFloat()
                    val dy = Math.sin(a).toFloat()
                    seg(12f + dx * 6.5f, 12f + dy * 6.5f, 12f + dx * 9f, 12f + dy * 9f)
                }
                drawCircle(tint, 6.5f * u, p(12f, 12f), style = Stroke(width = 1.6f * u))
            }
        }
    }
}
