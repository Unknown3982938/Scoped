package com.scoped.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream

internal fun renderSightPng(image: ImportedPng?, marks: List<SightMark>): ByteArray {
    val bitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.save()
    canvas.translate(512f, 512f)
    canvas.scale(2f, 2f)

    image?.let {
        canvas.drawBitmap(
            it.bitmap.asAndroidBitmap(),
            null,
            RectF(it.x, it.y, it.x + it.width, it.y + it.height),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
    }

    marks.forEach { mark ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mark.color
            strokeWidth = mark.strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        when (mark.type) {
            "PEN", "LINE" -> {
                if (mark.type == "PEN" && mark.points.size == 1) {
                    val point = mark.points.first()
                    canvas.drawCircle(point.x, point.y, mark.strokeWidth / 2f, paint.apply {
                        style = Paint.Style.FILL
                    })
                } else if (mark.points.isNotEmpty()) {
                    val path = Path().apply {
                        moveTo(mark.points.first().x, mark.points.first().y)
                        mark.points.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    canvas.drawPath(path, paint)
                }
            }
            "RECTANGLE", "ELLIPSE" -> if (mark.points.size >= 2) {
                val first = mark.points.first()
                val last = mark.points.last()
                val bounds = RectF(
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
                paint.textSize = mark.strokeWidth
                canvas.drawText(mark.text, point.x, point.y, paint)
            }
        }
    }

    canvas.restore()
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
