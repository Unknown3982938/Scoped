package com.scoped.app

import androidx.compose.ui.geometry.Offset

/**
 * Built-in example sights. They are ordinary projects made of editable marks, so players can
 * open them in the editor and use them as a starting point.
 *
 * Every line is drawn twice - a soft dark outline underneath and the coloured stroke on top -
 * so the sight stays readable over both bright sky and dark terrain.
 */
internal object Samples {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val RED = 0xFFFF3B30.toInt()
    private const val GREEN = 0xFF63FF8A.toInt()
    private const val SHADOW = 0x99000000.toInt()

    fun all(): List<SightProject> = listOf(ringAndDot(), milDotRanger())

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) = listOf(
        SightMark("LINE", listOf(Offset(x1, y1), Offset(x2, y2)), SHADOW, width + 2.6f),
        SightMark("LINE", listOf(Offset(x1, y1), Offset(x2, y2)), color, width)
    )

    private fun dot(x: Float, y: Float, color: Int, width: Float) = listOf(
        SightMark("PEN", listOf(Offset(x, y)), SHADOW, width + 3f),
        SightMark("PEN", listOf(Offset(x, y)), color, width)
    )

    private fun ring(radius: Float, color: Int, width: Float) = listOf(
        SightMark(
            "ELLIPSE",
            listOf(Offset(-radius, -radius), Offset(radius, radius)),
            SHADOW,
            width + 2.6f
        ),
        SightMark(
            "ELLIPSE",
            listOf(Offset(-radius, -radius), Offset(radius, radius)),
            color,
            width
        )
    )

    /** Clean modern reticle: ring, short inner ticks, long outer ticks and a red centre dot. */
    private fun ringAndDot(): SightProject {
        val marks = buildList {
            addAll(ring(72f, WHITE, 2f))
            // Long outer ticks.
            addAll(line(0f, -72f, 0f, -122f, WHITE, 2f))
            addAll(line(0f, 72f, 0f, 122f, WHITE, 2f))
            addAll(line(-72f, 0f, -122f, 0f, WHITE, 2f))
            addAll(line(72f, 0f, 122f, 0f, WHITE, 2f))
            // Short inner ticks that leave the centre clear.
            addAll(line(0f, -46f, 0f, -18f, WHITE, 2f))
            addAll(line(0f, 18f, 0f, 46f, WHITE, 2f))
            addAll(line(-46f, 0f, -18f, 0f, WHITE, 2f))
            addAll(line(18f, 0f, 46f, 0f, WHITE, 2f))
            addAll(dot(0f, 0f, RED, 5f))
        }
        return SightProject("Ring & Dot", null, marks)
    }

    /** Ranging reticle for long shots: T-shaped stadia lines with mil dots and a centre ring. */
    private fun milDotRanger(): SightProject {
        val marks = buildList {
            // Horizontal stadia, broken around the centre.
            addAll(line(-232f, 0f, -16f, 0f, GREEN, 2f))
            addAll(line(16f, 0f, 232f, 0f, GREEN, 2f))
            // Vertical stadia: a short post above, a long one below.
            addAll(line(0f, -34f, 0f, -16f, GREEN, 2f))
            addAll(line(0f, 16f, 0f, 232f, GREEN, 2f))
            // Mil dots along each arm.
            for (step in 1..5) {
                val d = step * 40f
                addAll(dot(-d, 0f, GREEN, 5f))
                addAll(dot(d, 0f, GREEN, 5f))
                addAll(dot(0f, d, GREEN, 5f))
            }
            // Longer ticks every second dot help read the ranging marks quickly.
            for (d in listOf(80f, 160f)) {
                addAll(line(-d, -9f, -d, 9f, GREEN, 2f))
                addAll(line(d, -9f, d, 9f, GREEN, 2f))
                addAll(line(-9f, d, 9f, d, GREEN, 2f))
            }
            addAll(ring(7f, GREEN, 2f))
            addAll(dot(0f, 0f, RED, 4f))
        }
        return SightProject("Mil-Dot Ranger", null, marks)
    }
}
