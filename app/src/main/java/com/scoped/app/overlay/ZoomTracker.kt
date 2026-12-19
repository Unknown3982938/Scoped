package com.scoped.app.overlay

import android.content.Context
import android.content.SharedPreferences
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One captured frame, read in place. */
internal class ZoomFrame(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int,
    val w: Int,
    val h: Int
) {
    fun channel(x: Int, y: Int, c: Int): Int =
        buffer.get(y * rowStride + x * pixelStride + c).toInt() and 0xFF
}

/**
 * Dynamic zoom (Beta). Finds the handle of the game's zoom slider and reports where it sits as
 * 0..1 (1 = top). It is deliberately self-contained: it has its own calibration, its own storage
 * and its own on/off switch, so it can be tested and debugged without touching the sight toggle.
 *
 * Calibration: with the game scoped and the camera held still, the player captures one frame with
 * the handle at the very top and one with it at the very bottom. Only the handle differs between
 * the two, so the difference shows where it is, how big it is, and how far it travels. A small
 * round picture of the handle is kept and searched for along the track on later frames.
 */
internal class ZoomTracker(context: Context) {
    companion object {
        private const val PREFS = "scoped_zoom"
        /** The part of the screen scanned for the slider, as fractions of the frame. */
        private const val STRIP_X0 = 0.86f
        private const val STRIP_X1 = 0.995f
        private const val STRIP_Y0 = 0.15f
        private const val STRIP_Y1 = 0.95f
        private const val DIFF_THRESHOLD = 90
        private const val MIN_BLOB_PIXELS = 25
        private const val MIN_TRAVEL_PX = 20
        /** Average per-channel difference above which a match is rejected. */
        const val ACCEPT_SCORE = 60f
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private class Shot(
        val rgb: ByteArray,
        val stripW: Int,
        val stripH: Int,
        val x0: Int,
        val y0: Int,
        val imgW: Int,
        val imgH: Int
    )

    private var topShot: Shot? = null
    private var bottomShot: Shot? = null

    var ready = false
        private set
    private var xFrac = 0f
    private var yTopFrac = 0f
    private var yBotFrac = 0f
    private var radius = 0
    private var template = IntArray(0)

    class Result(val value: Float, val score: Float)

    fun load() {
        ready = false
        val r = prefs.getInt("r", 0)
        val tpl = prefs.getString("tpl", null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        if (r <= 0 || tpl == null || tpl.size != (2 * r + 1) * (2 * r + 1) * 3) return
        xFrac = prefs.getFloat("x", -1f)
        yTopFrac = prefs.getFloat("yTop", -1f)
        yBotFrac = prefs.getFloat("yBot", -1f)
        if (xFrac < 0f || yBotFrac - yTopFrac <= 0f) return
        radius = r
        template = tpl.toIntArray()
        ready = true
    }

    fun clear() {
        prefs.edit().clear().apply()
        topShot = null
        bottomShot = null
        ready = false
    }

    /** Stores a frame for one end of the slider. Returns a message for the player. */
    fun capture(top: Boolean, f: ZoomFrame): String {
        val x0 = (f.w * STRIP_X0).toInt()
        val x1 = (f.w * STRIP_X1).toInt().coerceAtMost(f.w)
        val y0 = (f.h * STRIP_Y0).toInt()
        val y1 = (f.h * STRIP_Y1).toInt().coerceAtMost(f.h)
        val sw = x1 - x0
        val sh = y1 - y0
        if (sw < 8 || sh < 8) return "Zoom capture failed: frame too small."
        val rgb = ByteArray(sw * sh * 3)
        var i = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            rgb[i++] = f.channel(x, y, 0).toByte()
            rgb[i++] = f.channel(x, y, 1).toByte()
            rgb[i++] = f.channel(x, y, 2).toByte()
        }
        val shot = Shot(rgb, sw, sh, x0, y0, f.w, f.h)
        if (top) topShot = shot else bottomShot = shot
        val other = if (top) bottomShot else topShot
        if (other == null) {
            return (if (top) "Top" else "Bottom") + " saved. Now move the slider to the " +
                (if (top) "very bottom" else "very top") + ", keep the camera still, and capture it."
        }
        return calibrate()
    }

    private fun calibrate(): String {
        val a = topShot ?: return "Capture the top first."
        val b = bottomShot ?: return "Capture the bottom first."
        if (a.stripW != b.stripW || a.stripH != b.stripH) return "Zoom capture failed: screen size changed."
        val w = a.stripW
        val h = a.stripH
        var count = 0
        var sumY = 0L
        for (p in 0 until w * h) {
            if (diff(a, b, p) > DIFF_THRESHOLD) {
                count++
                sumY += p / w
            }
        }
        if (count < MIN_BLOB_PIXELS * 2) {
            return "Could not see the slider handle move. Keep the camera still and try again."
        }
        val midY = (sumY / count).toInt()
        var cu = 0L
        var cl = 0L
        var sxU = 0L
        var syU = 0L
        var sxL = 0L
        var syL = 0L
        for (p in 0 until w * h) {
            if (diff(a, b, p) <= DIFF_THRESHOLD) continue
            val x = p % w
            val y = p / w
            if (y < midY) {
                cu++; sxU += x; syU += y
            } else {
                cl++; sxL += x; syL += y
            }
        }
        if (cu < MIN_BLOB_PIXELS || cl < MIN_BLOB_PIXELS) {
            return "Could not tell the two handle positions apart. Move it fully top and bottom."
        }
        val xU = sxU / cu.toFloat()
        val yU = syU / cu.toFloat()
        val xL = sxL / cl.toFloat()
        val yL = syL / cl.toFloat()
        if (yL - yU < MIN_TRAVEL_PX) return "The handle barely moved. Drag it fully top and bottom."
        val r = sqrt(maxOf(cu, cl) / PI.toFloat()).roundToInt().coerceIn(4, 14)
        val cx = ((xU + xL) / 2f).roundToInt()
        val cy = yU.roundToInt()
        if (cx - r < 0 || cx + r >= w || cy - r < 0 || cy + r >= h) {
            return "The handle is too close to the edge of the scanned area."
        }
        val side = 2 * r + 1
        val tpl = IntArray(side * side * 3)
        var k = 0
        for (dy in -r..r) for (dx in -r..r) {
            val p = ((cy + dy) * w + (cx + dx)) * 3
            tpl[k++] = a.rgb[p].toInt() and 0xFF
            tpl[k++] = a.rgb[p + 1].toInt() and 0xFF
            tpl[k++] = a.rgb[p + 2].toInt() and 0xFF
        }
        prefs.edit()
            .putInt("r", r)
            .putFloat("x", (a.x0 + cx) / a.imgW.toFloat())
            .putFloat("yTop", (a.y0 + yU) / a.imgH.toFloat())
            .putFloat("yBot", (a.y0 + yL) / a.imgH.toFloat())
            .putString("tpl", tpl.joinToString(","))
            .apply()
        topShot = null
        bottomShot = null
        load()
        return "Zoom slider calibrated."
    }

    private fun diff(a: Shot, b: Shot, p: Int): Int {
        val i = p * 3
        return abs((a.rgb[i].toInt() and 0xFF) - (b.rgb[i].toInt() and 0xFF)) +
            abs((a.rgb[i + 1].toInt() and 0xFF) - (b.rgb[i + 1].toInt() and 0xFF)) +
            abs((a.rgb[i + 2].toInt() and 0xFF) - (b.rgb[i + 2].toInt() and 0xFF))
    }

    /** Finds the handle on this frame. Null when it cannot be found (hold the last value). */
    fun track(f: ZoomFrame): Result? {
        if (!ready) return null
        val cx = (xFrac * f.w).roundToInt()
        val yTop = (yTopFrac * f.h).roundToInt()
        val yBot = (yBotFrac * f.h).roundToInt()
        var bestY = -1
        var bestScore = Float.MAX_VALUE
        var y = yTop - radius
        while (y <= yBot + radius) {
            for (dx in -3..3 step 3) {
                val s = score(f, cx + dx, y)
                if (s < bestScore) {
                    bestScore = s
                    bestY = y
                }
            }
            y += 2
        }
        if (bestY < 0) return null
        // Refine around the coarse best.
        var refinedY = bestY
        for (yy in bestY - 1..bestY + 1) {
            val s = score(f, cx, yy)
            if (s < bestScore) {
                bestScore = s
                refinedY = yy
            }
        }
        if (bestScore > ACCEPT_SCORE) return Result(-1f, bestScore)
        val t = ((refinedY - yTop).toFloat() / (yBot - yTop)).coerceIn(0f, 1f)
        return Result(1f - t, bestScore)
    }

    /** Mean absolute colour difference between the handle picture and the frame centred here. */
    private fun score(f: ZoomFrame, cx: Int, cy: Int): Float {
        val r = radius
        if (cx - r < 0 || cx + r >= f.w || cy - r < 0 || cy + r >= f.h) return Float.MAX_VALUE
        val side = 2 * r + 1
        var sum = 0
        var n = 0
        var dy = -r
        while (dy <= r) {
            var dx = -r
            while (dx <= r) {
                if (dx * dx + dy * dy <= r * r) {
                    val t = ((dy + r) * side + (dx + r)) * 3
                    val x = cx + dx
                    val y = cy + dy
                    sum += abs(f.channel(x, y, 0) - template[t]) +
                        abs(f.channel(x, y, 1) - template[t + 1]) +
                        abs(f.channel(x, y, 2) - template[t + 2])
                    n += 3
                }
                dx += 2
            }
            dy += 2
        }
        return if (n == 0) Float.MAX_VALUE else sum.toFloat() / n
    }
}
