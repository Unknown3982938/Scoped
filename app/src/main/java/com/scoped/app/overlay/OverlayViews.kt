package com.scoped.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.scoped.app.ImportedPng
import com.scoped.app.SIGHT_FRAME
import com.scoped.app.SightMark
import com.scoped.app.drawSightContent
import kotlin.math.abs
import kotlin.math.min

/**
 * The crosshair itself. It is drawn with the same code as the editor, so it is always identical
 * to what was designed. The window that holds it is click-through, so every touch reaches the game.
 */
internal class SightView(context: Context) : View(context) {
    private var image: ImportedPng? = null
    private var marks: List<SightMark> = emptyList()
    private var frameAspectRatio = 1f

    /** Window is this many times bigger than the base sight, to leave room to grow (dynamic zoom). */
    var headroom = 1f
        set(value) {
            field = value.coerceAtLeast(1f)
            invalidate()
        }

    /** Extra scale from the zoom slider (1 = normal). */
    var zoom = 1f
        set(value) {
            field = value
            invalidate()
        }

    fun setSight(image: ImportedPng?, marks: List<SightMark>, frameAspectRatio: Float = 1f) {
        this.image = image
        this.marks = marks
        this.frameAspectRatio = frameAspectRatio
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = min(width / SIGHT_FRAME, height / (SIGHT_FRAME / frameAspectRatio)) /
            headroom * zoom
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        drawSightContent(canvas, image, marks)
        canvas.restore()
    }
}

/**
 * The scope button that sits over the game's own scope control.
 *
 * Outside edit mode it is invisible and only reports a tap (finger down and up on it, without
 * wandering) or a long press (used to flip Scoped's idea of the scope state if it ever drifts).
 * It follows a single pointer, so a second finger elsewhere (or a joystick finger the game owns)
 * never confuses it. In edit mode it draws a ring and can be dragged.
 */
internal class ScopeControlButton(
    context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onMove: (Float, Float) -> Unit
) : View(context) {
    var editMode = false
        set(value) {
            field = value
            cancelPress()
            invalidate()
        }
    var active = false
        set(value) {
            field = value
            invalidate()
        }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF2EAF0F6.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB020.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var longPressed = false
    private var moved = false
    private val longPress = Runnable {
        if (pointerId != -1 && !moved) {
            longPressed = true
            onLongPress()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!editMode) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.43f
        canvas.drawCircle(cx, cy, radius, ring)
        val triangleSize = radius * if (active) 0.46f else 0.28f
        val triangle = Path().apply {
            moveTo(cx, cy - triangleSize)
            lineTo(cx - triangleSize * 0.85f, cy + triangleSize * 0.7f)
            lineTo(cx + triangleSize * 0.85f, cy + triangleSize * 0.7f)
            close()
        }
        mark.style = Paint.Style.FILL
        canvas.drawPath(triangle, mark)
        mark.style = Paint.Style.STROKE
        canvas.drawCircle(cx, cy, radius * 1.12f, mark)
    }

    private fun cancelPress() {
        removeCallbacks(longPress)
        pointerId = -1
        moved = false
        longPressed = false
    }

    /** Screen position of one pointer. (getRawX(int) needs API 29; this works everywhere.) */
    private fun rawX(event: MotionEvent, index: Int) = event.rawX - event.getX(0) + event.getX(index)
    private fun rawY(event: MotionEvent, index: Int) = event.rawY - event.getY(0) + event.getY(index)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPress()
                pointerId = event.getPointerId(0)
                downX = event.rawX
                downY = event.rawY
                lastX = downX
                lastY = downY
                if (!editMode) postDelayed(longPress, LONG_PRESS_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointerId)
                if (index < 0) return true
                val x = rawX(event, index)
                val y = rawY(event, index)
                if (editMode) {
                    val dx = x - lastX
                    val dy = y - lastY
                    if (dx != 0f || dy != 0f) onMove(dx, dy)
                } else if (!moved && (abs(x - downX) > slop * 2 || abs(y - downY) > slop * 2)) {
                    moved = true
                    removeCallbacks(longPress)
                }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Only our own finger ends the press; other fingers are ignored.
                if (event.getPointerId(event.actionIndex) == pointerId) finishPress(cancelled = false)
            }
            MotionEvent.ACTION_UP -> finishPress(cancelled = false)
            MotionEvent.ACTION_CANCEL -> finishPress(cancelled = true)
        }
        return true
    }

    private fun finishPress(cancelled: Boolean) {
        val wasTap = pointerId != -1 && !moved && !longPressed && !editMode && !cancelled
        cancelPress()
        if (wasTap) onTap()
    }

    private companion object {
        const val LONG_PRESS_MS = 700L
    }
}

/**
 * The box Screen reading watches, shown while it is being placed. Drag the box to move it, drag
 * the square in its bottom-right corner to resize it.
 */
internal class ZoneView(
    context: Context,
    private val onMove: (Float, Float) -> Unit,
    private val onResize: (Float, Float) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB020.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val fill = Paint().apply { color = 0x26FFB020 }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB020.toInt() }
    private val handleSize = 30f * density
    private var pointerId = -1
    private var resizing = false
    private var lastX = 0f
    private var lastY = 0f

    override fun onDraw(canvas: Canvas) {
        val inset = line.strokeWidth / 2f
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        canvas.drawRect(inset, inset, width - inset, height - inset, line)
        canvas.drawRect(width - handleSize, height - handleSize, width.toFloat(), height.toFloat(), handlePaint)
    }

    private fun rawX(event: MotionEvent, index: Int) = event.rawX - event.getX(0) + event.getX(index)
    private fun rawY(event: MotionEvent, index: Int) = event.rawY - event.getY(0) + event.getY(index)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                resizing = event.x > width - handleSize * 1.4f && event.y > height - handleSize * 1.4f
                lastX = event.rawX
                lastY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointerId)
                if (index < 0) return true
                val x = rawX(event, index)
                val y = rawY(event, index)
                val dx = x - lastX
                val dy = y - lastY
                if (dx != 0f || dy != 0f) {
                    if (resizing) onResize(dx, dy) else onMove(dx, dy)
                }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pointerId = -1
        }
        return true
    }
}

/**
 * Hosts the Compose tuner. Touches that start on the drag handle (the header, minus its buttons)
 * are claimed here so the whole window can be dragged; everything else goes to Compose.
 */
internal class PanelHost(
    context: Context,
    private val handleHeightPx: Int,
    private val buttonsWidthPx: Int,
    private val listener: Listener
) : FrameLayout(context) {

    interface Listener {
        /** Raw movement since the previous event, in screen pixels. */
        fun onDrag(dx: Float, dy: Float)
        /** Finger lifted; velocity is in pixels per second. */
        fun onRelease(vx: Float, vy: Float)
    }

    private var tracking = false
    private var lastX = 0f
    private var lastY = 0f
    private val times = LongArray(SAMPLES)
    private val xs = FloatArray(SAMPLES)
    private val ys = FloatArray(SAMPLES)
    private var count = 0

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            return ev.y <= handleHeightPx && ev.x <= width - buttonsWidthPx
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                lastX = ev.rawX
                lastY = ev.rawY
                count = 0
                record(ev)
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                listener.onDrag(ev.rawX - lastX, ev.rawY - lastY)
                lastX = ev.rawX
                lastY = ev.rawY
                record(ev)
            }
            MotionEvent.ACTION_UP -> if (tracking) {
                tracking = false
                record(ev)
                val v = velocity()
                listener.onRelease(v.first, v.second)
            }
            MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                listener.onRelease(0f, 0f)
            }
        }
        return true
    }

    // The window moves with the finger, so the framework's VelocityTracker (which works in
    // window coordinates) would always read ~0. Track raw screen positions ourselves instead.
    private fun record(ev: MotionEvent) {
        if (count == SAMPLES) {
            for (i in 1 until SAMPLES) {
                times[i - 1] = times[i]
                xs[i - 1] = xs[i]
                ys[i - 1] = ys[i]
            }
            count--
        }
        times[count] = SystemClock.uptimeMillis()
        xs[count] = ev.rawX
        ys[count] = ev.rawY
        count++
    }

    private fun velocity(): Pair<Float, Float> {
        if (count < 2) return Pair(0f, 0f)
        val newest = count - 1
        var oldest = newest
        while (oldest > 0 && times[newest] - times[oldest - 1] <= 100L) oldest--
        val dt = (times[newest] - times[oldest]).coerceAtLeast(1L) / 1000f
        return Pair((xs[newest] - xs[oldest]) / dt, (ys[newest] - ys[oldest]) / dt)
    }

    private companion object {
        const val SAMPLES = 8
    }
}

/**
 * The small tab left on the screen edge when the tuner is tucked away. Tap it, or pull it toward
 * the middle of the screen, to bring the tuner back; drag it up or down to move it along the edge.
 */
internal class NotchView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onTap()
        fun onDragY(dy: Float)
        fun onPull()
    }

    /** Which screen edge the notch is attached to: Dock.LEFT or Dock.RIGHT. */
    var side: Int = Dock.RIGHT
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val pullDistance = 26f * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2141A21.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFB020
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val amber = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB020.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5A4D.toInt() }
    private val body = RectF()
    private val chevron = Path()

    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var mode = IDLE

    init {
        alpha = IDLE_ALPHA
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val left = side == Dock.LEFT
        // Draw a rounded pill that is twice as wide as the view and slid half off the screen
        // edge, so only the inward-facing half is visible and the outer side sits flush.
        if (left) body.set(-w, 0f, w, h) else body.set(0f, 0f, w * 2f, h)
        val radius = w
        canvas.drawRoundRect(body, radius, radius, fill)
        canvas.drawRoundRect(body, radius, radius, edge)

        val cx = w / 2f
        // Mini reticle.
        val r = 4.2f * density
        val cy = h * 0.34f
        canvas.drawCircle(cx, cy, r, amber)
        canvas.drawCircle(cx, cy, 1.1f * density, dotPaint)

        // Chevron pointing the way the tuner will come out.
        val ty = h * 0.7f
        val a = 3.4f * density
        chevron.reset()
        if (left) {
            chevron.moveTo(cx - a / 2f, ty - a)
            chevron.lineTo(cx + a / 2f, ty)
            chevron.lineTo(cx - a / 2f, ty + a)
        } else {
            chevron.moveTo(cx + a / 2f, ty - a)
            chevron.lineTo(cx - a / 2f, ty)
            chevron.lineTo(cx + a / 2f, ty + a)
        }
        canvas.drawPath(chevron, amber)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                lastY = ev.rawY
                mode = UNDECIDED
                animate().cancel()
                animate().alpha(1f).setStartDelay(0).setDuration(80).start()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                val inward = if (side == Dock.LEFT) dx else -dx
                if (mode == UNDECIDED && (abs(dx) > slop || abs(dy) > slop)) {
                    mode = if (abs(dy) > inward.coerceAtLeast(0f)) VERTICAL else PULL
                }
                if (mode == VERTICAL) {
                    listener.onDragY(ev.rawY - lastY)
                    lastY = ev.rawY
                } else if (mode == PULL && inward > pullDistance) {
                    mode = DONE
                    listener.onPull()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mode == UNDECIDED) listener.onTap()
                settle()
            }
            MotionEvent.ACTION_CANCEL -> settle()
        }
        return true
    }

    private fun settle() {
        mode = IDLE
        animate().cancel()
        animate().alpha(IDLE_ALPHA).setStartDelay(1800).setDuration(400).start()
    }

    private companion object {
        const val IDLE = 0
        const val UNDECIDED = 1
        const val VERTICAL = 2
        const val PULL = 3
        const val DONE = 4
        const val IDLE_ALPHA = 0.55f
    }
}
