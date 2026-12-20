package com.scoped.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.max
import kotlin.math.min

/**
 * Turns a text War Thunder sight `.blk` into a still picture.
 *
 * Only the static drawing sections are read: `drawLines`, `drawQuads` and `drawTexts`.
 * Everything that reacts in game (range marks, distance correction, rangefinder, zoom,
 * animation) is ignored on purpose, because the app has its own zoom and the user only
 * wants the artwork.
 */
internal object BlkSightImporter {

    class BlkException(message: String) : Exception(message)

    private const val MAX_SIDE = 1536
    private const val PAD = 0.02f

    private val lineEntry = Regex("""\bline\s*\{([^}]*)\}""")
    private val quadEntry = Regex("""\bquad\s*\{([^}]*)\}""")
    private val textEntry = Regex("""\btext\s*\{([^}]*)\}""")
    private val num = """(-?\d*\.?\d+(?:[eE][-+]?\d+)?)"""
    private val p4 = Regex("""line\s*:\s*p4\s*=\s*$num\s*,\s*$num\s*,\s*$num\s*,\s*$num""")
    private val colorField = Regex("""\bcolor\s*:\s*c\s*=\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)""")
    private val sizeField = Regex("""\bsize\s*:\s*r\s*=\s*$num""")
    private val posField = Regex("""\bpos\s*:\s*p2\s*=\s*$num\s*,\s*$num""")
    private val glyphField = Regex("""\btext\s*:\s*t\s*=\s*\x22([^\x22]*)\x22""")
    private val lineMult = Regex("""\blineSizeMult\s*:\s*r\s*=\s*$num""")

    private fun corner(entry: String, key: String): Pair<Float, Float>? =
        Regex("""\b$key\s*:\s*p2\s*=\s*$num\s*,\s*$num""").find(entry)?.let {
            it.groupValues[1].toFloat() to it.groupValues[2].toFloat()
        }

    private class Seg(val x1: Float, val y1: Float, val x2: Float, val y2: Float)
    private class Quad(val pts: List<Pair<Float, Float>>)
    private class Glyph(val x: Float, val y: Float, val size: Float, val color: Int, val text: String)

    fun looksBinary(bytes: ByteArray): Boolean {
        val n = min(bytes.size, 256)
        for (i in 0 until n) if (bytes[i] == 0.toByte()) return true
        return false
    }

    fun render(text: String): Bitmap {
        val lineScale = lineMult.find(text)?.groupValues?.get(1)?.toFloatOrNull() ?: 1f
        // Colours are ignored on purpose: the picture is a single white tint that the
        // editor can recolour, so it never fights the look of the sight.
        val base = Color.WHITE

        val segs = ArrayList<Seg>()
        for (m in lineEntry.findAll(text)) {
            val f = p4.find(m.groupValues[1]) ?: continue
            val v = f.groupValues.drop(1).map { it.toFloat() }
            segs += Seg(v[0], v[1], v[2], v[3])
        }
        val quads = ArrayList<Quad>()
        for (m in quadEntry.findAll(text)) {
            val e = m.groupValues[1]
            val pts = listOf("tl", "tr", "br", "bl").map { corner(e, it) ?: return@map null }
            if (pts.any { it == null }) continue
            quads += Quad(pts.filterNotNull())
        }
        val glyphs = ArrayList<Glyph>()
        for (m in textEntry.findAll(text)) {
            val e = m.groupValues[1]
            val pos = posField.find(e) ?: continue
            val glyph = glyphField.find(e)?.groupValues?.get(1) ?: continue
            val size = sizeField.find(e)?.groupValues?.get(1)?.toFloatOrNull() ?: 1f
            val col = colorField.find(e)?.let {
                Color.argb(it.groupValues[4].toInt().coerceIn(0, 255), 255, 255, 255)
            } ?: base
            glyphs += Glyph(pos.groupValues[1].toFloat(), pos.groupValues[2].toFloat(), size, col, glyph)
        }
        if (segs.isEmpty() && quads.isEmpty() && glyphs.isEmpty()) {
            throw BlkException("No drawLines, drawQuads or drawTexts found in this .blk.")
        }

        // A box-drawing piece is a hook-shaped glyph, so it is painted as a small square
        // of the same colour. That keeps the picture without needing the game's font.
        fun glyphHalf(g: Glyph) = g.size * 0.0035f / 2f

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun grow(x: Float, y: Float, r: Float = 0f) {
            minX = min(minX, x - r); maxX = max(maxX, x + r)
            minY = min(minY, y - r); maxY = max(maxY, y + r)
        }
        segs.forEach { grow(it.x1, it.y1); grow(it.x2, it.y2) }
        quads.forEach { q -> q.pts.forEach { grow(it.first, it.second) } }
        glyphs.forEach { grow(it.x, it.y, glyphHalf(it)) }

        val w = max(maxX - minX, 1e-4f)
        val h = max(maxY - minY, 1e-4f)
        val unit = MAX_SIDE * (1f - 2 * PAD) / max(w, h)
        val bw = (w * unit + 2 * PAD * MAX_SIDE).toInt().coerceAtLeast(8)
        val bh = (h * unit + 2 * PAD * MAX_SIDE).toInt().coerceAtLeast(8)
        val ox = PAD * MAX_SIDE - minX * unit
        val oy = PAD * MAX_SIDE - minY * unit

        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.style = Paint.Style.FILL
        paint.color = base
        for (q in quads) {
            val path = Path()
            q.pts.forEachIndexed { i, p ->
                val px = p.first * unit + ox
                val py = p.second * unit + oy
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            c.drawPath(path, paint)
        }

        for (g in glyphs) {
            paint.color = g.color
            val px = g.x * unit + ox
            val py = g.y * unit + oy
            if (g.text.isNotEmpty() && g.text[0] in '\u2500'..'\u257F') {
                val r = glyphHalf(g) * unit
                c.drawRect(px - r, py - r, px + r, py + r, paint)
            } else if (g.text.isNotBlank()) {
                paint.textSize = g.size * 0.035f * unit
                c.drawText(g.text, px, py, paint)
            }
        }

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = base
        paint.strokeWidth = max(2f, 0.0017f * unit * lineScale.coerceIn(0.3f, 3f))
        for (s in segs) {
            c.drawLine(s.x1 * unit + ox, s.y1 * unit + oy, s.x2 * unit + ox, s.y2 * unit + oy, paint)
        }
        return bmp
    }
}
