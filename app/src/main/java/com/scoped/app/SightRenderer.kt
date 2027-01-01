package com.scoped.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

private class SightDrawScratch {
    val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val tintedPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val path = Path()
    val bounds = RectF()
    var tintColor: Int? = null
}

private val drawScratch = ThreadLocal.withInitial { SightDrawScratch() }

/**
 * Draws a sight in world units. The caller must already have translated the canvas origin to
 * the centre of the sight and scaled it so one unit is one world unit.
 *
 * This single function is used by the editor canvas, PNG export, gallery thumbnails and the
 * in-game overlay, so what you design is exactly what you get.
 */
internal fun drawSightContent(canvas: Canvas, image: ImportedPng?, marks: List<SightMark>) {
    val scratch = drawScratch.get()
    if (image != null) {
        val paint = if (image.tint != null) {
            if (scratch.tintColor != image.tint) {
                scratch.tintColor = image.tint
                scratch.tintedPaint.colorFilter = android.graphics.PorterDuffColorFilter(
                    image.tint,
                    android.graphics.PorterDuff.Mode.SRC_IN
                )
            }
            scratch.tintedPaint
        } else {
            scratch.imagePaint
        }
        scratch.bounds.set(
            image.x,
            image.y,
            image.x + image.width,
            image.y + image.height
        )
        canvas.drawBitmap(
            image.bitmap.asAndroidBitmap(),
            null,
            scratch.bounds,
            paint
        )
    }

    val paint = scratch.markPaint
    val path = scratch.path
    val bounds = scratch.bounds
    for (mark in marks) {
        paint.reset()
        paint.isAntiAlias = true
        paint.color = mark.color
        paint.strokeWidth = mark.strokeWidth
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.STROKE

        when (mark.type) {
            "PEN", "LINE" -> {
                if (mark.points.size == 1) {
                    val point = mark.points.first()
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(point.x, point.y, mark.strokeWidth / 2f, paint)
                } else if (mark.points.size > 1) {
                    path.reset()
                    path.moveTo(mark.points.first().x, mark.points.first().y)
                    for (i in 1 until mark.points.size) {
                        path.lineTo(mark.points[i].x, mark.points[i].y)
                    }
                    canvas.drawPath(path, paint)
                }
            }
            "RECTANGLE", "ELLIPSE" -> if (mark.points.size >= 2) {
                val first = mark.points.first()
                val last = mark.points.last()
                bounds.set(
                    minOf(first.x, last.x),
                    minOf(first.y, last.y),
                    maxOf(first.x, last.x),
                    maxOf(first.y, last.y)
                )
                if (mark.type == "RECTANGLE") canvas.drawRect(bounds, paint)
                else canvas.drawOval(bounds, paint)
            }
            "TEXT" -> mark.points.firstOrNull()?.let { point ->
                paint.style = Paint.Style.FILL
                paint.textSize = textSizeFor(mark)
                canvas.drawText(mark.text, point.x, point.y, paint)
            }
        }
    }
}

/** Text marks reuse the stroke width as a size hint (width 3 -> 18 units, as before). */
internal fun textSizeFor(mark: SightMark): Float = maxOf(8f, mark.strokeWidth * 6f)

/** Renders a sight into a transparent bitmap with the selected frame aspect ratio. */
internal fun renderSightBitmap(
    image: ImportedPng?,
    marks: List<SightMark>,
    size: Int,
    frameAspectRatio: Float = 1f
): Bitmap {
    val height = (size / frameAspectRatio).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.translate(size / 2f, height / 2f)
    val scale = size / SIGHT_FRAME
    canvas.scale(scale, scale)
    drawSightContent(canvas, image, marks)
    return bitmap
}

/** Transparent 1024-pixel-wide PNG, centred, for use anywhere that accepts custom sight images. */
internal fun renderSightPng(
    image: ImportedPng?,
    marks: List<SightMark>,
    frameAspectRatio: Float = 1f
): ByteArray {
    val bitmap = renderSightBitmap(image, marks, 1024, frameAspectRatio)
    return try {
        ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                "Could not encode the exported PNG."
            }
            output.toByteArray()
        }
    } finally {
        bitmap.recycle()
    }
}
