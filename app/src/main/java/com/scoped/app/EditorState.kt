package com.scoped.app

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class Tool(val label: String, val glyph: GlyphKind, val type: String?, val hint: String) {
    Select("Select", GlyphKind.Select, null, "Tap the image to select it, then drag to move it"),
    Pan("Pan", GlyphKind.Pan, null, "Drag to move the view. Pinch with two fingers to zoom"),
    Pen("Pen", GlyphKind.Pen, "PEN", "Draw freehand. A single tap makes a dot"),
    Line("Line", GlyphKind.Line, "LINE", "Drag from one end of the line to the other"),
    Rect("Rectangle", GlyphKind.Rect, "RECTANGLE", "Drag from corner to corner"),
    Oval("Ellipse", GlyphKind.Oval, "ELLIPSE", "Drag across the bounding box"),
    Label("Text", GlyphKind.Label, "TEXT", "Tap where the text should go")
}

internal val Backdrops = listOf("Checker", "Dark", "Light", "Terrain")
internal val SymmetryModes = listOf("Off", "\u2194", "\u2195", "4-way")

private data class Snapshot(
    val image: ImportedPng?,
    val marks: List<SightMark>,
    val frameAspectRatio: Float
)

/** Everything the editor edits, with undo/redo. One object so the UI just reads and writes it. */
internal class EditorState(project: SightProject) {
    val name: String = project.name
    var frameAspectRatio by mutableFloatStateOf(project.frameAspectRatio)

    var image by mutableStateOf(project.image)
    var marks by mutableStateOf(project.marks)
    var preview by mutableStateOf(emptyList<SightMark>())

    var tool by mutableStateOf(Tool.Pen)
    var color by mutableIntStateOf(0xFFFFFFFF.toInt())
    var strokeWidth by mutableFloatStateOf(3f)
    var symmetry by mutableIntStateOf(0)
    var snap by mutableStateOf(false)
    var imageSelected by mutableStateOf(false)
    var textAt by mutableStateOf<Offset?>(null)

    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var canvasSize by mutableStateOf(IntSize.Zero)
    var fitted = false
    var backdrop by mutableIntStateOf(0)

    var dirty by mutableStateOf(false)
    var undoCount by mutableIntStateOf(0)
    var redoCount by mutableIntStateOf(0)

    private val undoStack = ArrayList<Snapshot>()
    private val redoStack = ArrayList<Snapshot>()
    private var lastKey: String? = null
    private var lastAt = 0L

    fun toProject() = SightProject(name, image, marks, frameAspectRatio)

    /** Call before every change. Repeated calls with the same [key] close together share one undo step. */
    fun checkpoint(key: String? = null) {
        val now = SystemClock.uptimeMillis()
        if (key != null && key == lastKey && now - lastAt < 700) {
            lastAt = now
            dirty = true
            return
        }
        undoStack.add(Snapshot(image, marks, frameAspectRatio))
        if (undoStack.size > 80) undoStack.removeAt(0)
        redoStack.clear()
        lastKey = key
        lastAt = now
        dirty = true
        syncCounts()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(Snapshot(image, marks, frameAspectRatio))
        val s = undoStack.removeAt(undoStack.lastIndex)
        image = s.image
        marks = s.marks
        frameAspectRatio = s.frameAspectRatio
        if (image == null) imageSelected = false
        lastKey = null
        dirty = true
        syncCounts()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(Snapshot(image, marks, frameAspectRatio))
        val s = redoStack.removeAt(redoStack.lastIndex)
        image = s.image
        marks = s.marks
        frameAspectRatio = s.frameAspectRatio
        lastKey = null
        dirty = true
        syncCounts()
    }

    private fun syncCounts() {
        undoCount = undoStack.size
        redoCount = redoStack.size
    }

    fun fit() {
        val s = canvasSize
        if (s.width <= 0 || s.height <= 0) return
        val frameHeight = SIGHT_FRAME / frameAspectRatio
        zoom = min(s.width / SIGHT_FRAME, s.height / frameHeight)
            .div(1.12f)
            .coerceIn(0.2f, 6f)
        pan = Offset.Zero
    }

    fun snapped(p: Offset): Offset {
        if (!snap) return p
        val step = 4f
        return Offset((p.x / step).roundToInt() * step, (p.y / step).roundToInt() * step)
    }

    /** A mark plus its mirror images, according to the symmetry mode. */
    fun withSymmetry(mark: SightMark): List<SightMark> {
        if (mark.type == "TEXT" || symmetry == 0) return listOf(mark)
        fun flip(fx: Boolean, fy: Boolean) = mark.copy(points = mark.points.map {
            Offset(if (fx) -it.x else it.x, if (fy) -it.y else it.y)
        })
        return when (symmetry) {
            1 -> listOf(mark, flip(true, false))
            2 -> listOf(mark, flip(false, true))
            else -> listOf(mark, flip(true, false), flip(false, true), flip(true, true))
        }
    }

    fun addMark(mark: SightMark) {
        checkpoint()
        marks = marks + withSymmetry(mark)
    }

    fun removeMark(index: Int) {
        checkpoint()
        marks = marks.filterIndexed { i, _ -> i != index }
    }

    fun clearMarks() {
        checkpoint()
        marks = emptyList()
    }

    fun replaceImage(png: ImportedPng?) {
        checkpoint()
        image = png
        imageSelected = png != null
    }

    // The image is shown at a base size that fits the frame; "scale" is relative to that size.
    private fun baseSize(img: ImportedPng): Pair<Float, Float> {
        val f = 384f / max(img.bitmap.width, img.bitmap.height).toFloat()
        return Pair(img.bitmap.width * f, img.bitmap.height * f)
    }

    fun imageScale(): Float {
        val img = image ?: return 1f
        return img.width / baseSize(img).first
    }

    fun setImageScale(scale: Float) {
        val img = image ?: return
        checkpoint("scale")
        val base = baseSize(img)
        val cx = img.x + img.width / 2f
        val cy = img.y + img.height / 2f
        val w = base.first * scale
        val h = base.second * scale
        image = img.copy(x = cx - w / 2f, y = cy - h / 2f, width = w, height = h)
    }

    fun setImageTint(tint: Int?) {
        val img = image ?: return
        checkpoint()
        image = img.copy(tint = tint)
    }

    fun centerImage() {
        val img = image ?: return
        checkpoint()
        image = img.copy(x = -img.width / 2f, y = -img.height / 2f)
    }

    fun resetImage() {
        val img = image ?: return
        checkpoint()
        val base = baseSize(img)
        image = img.copy(x = -base.first / 2f, y = -base.second / 2f, width = base.first, height = base.second)
    }

    companion object {
        fun importedFor(bitmap: androidx.compose.ui.graphics.ImageBitmap): ImportedPng {
            val f = 384f / max(bitmap.width, bitmap.height).toFloat()
            val w = bitmap.width * f
            val h = bitmap.height * f
            return ImportedPng(bitmap, -w / 2f, -h / 2f, w, h)
        }
    }
}
