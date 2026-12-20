package com.scoped.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap

/** Side length, in world units, of the square a sight is designed in. */
internal const val SIGHT_FRAME = 512f

internal data class ImportedPng(
    val bitmap: ImageBitmap,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    /** When set, every visible pixel of the image is painted this colour (alpha is kept). */
    val tint: Int? = null
)

internal data class SightMark(
    val type: String,
    val points: List<Offset>,
    val color: Int = 0xFFFFFFFF.toInt(),
    val strokeWidth: Float = 3f,
    val text: String = ""
)

internal data class SightProject(
    val name: String,
    val image: ImportedPng? = null,
    val marks: List<SightMark> = emptyList(),
    val frameAspectRatio: Float = 1f
)
