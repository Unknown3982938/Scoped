package com.scoped.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.min

class SightOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var overlayView: SightOverlayView? = null
    private var toolboxView: OverlayToolboxView? = null
    private var imageFile: File? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var toolboxParams: WindowManager.LayoutParams? = null
    private var scale = 0.9f
    private var opacity = 0.75f
    private var offsetX = 0f
    private var offsetY = 0f
    private var orthographicGuide = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        when (intent?.action) {
            ACTION_STOP -> stopOverlay()
            ACTION_SHOW -> {
                try {
                    if (!android.provider.Settings.canDrawOverlays(this)) {
                        stopOverlay()
                        showFailure("Allow display-over-apps permission in Android Settings.")
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    imageFile?.delete()
                    imageFile = null
                    removeOverlay()
                    val path = intent.getStringExtra(EXTRA_IMAGE_PATH) ?: error("No sight image supplied.")
                    val file = File(path).canonicalFile
                    check(file.parentFile == cacheDir.canonicalFile && file.isFile) {
                        "Sight image is not in the app cache."
                    }
                    imageFile = file
                    val bitmap = BitmapFactory.decodeFile(file.path) ?: error("Invalid sight image.")
                    scale = intent.getFloatExtra(EXTRA_SCALE, 0.9f).coerceIn(0.25f, 1.5f)
                    opacity = intent.getFloatExtra(EXTRA_OPACITY, 0.75f).coerceIn(0.2f, 1f)
                    offsetX = 0f
                    offsetY = 0f
                    orthographicGuide = true
                    windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                    val view = SightOverlayView(this, bitmap)
                    overlayView = view
                    val sightParams = overlayLayoutParams()
                    overlayParams = sightParams
                    windowManager?.addView(view, sightParams)
                    val toolbox = OverlayToolboxView(this)
                    toolboxView = toolbox
                    val controlsParams = toolboxLayoutParams()
                    toolboxParams = controlsParams
                    windowManager?.addView(toolbox, controlsParams)
                    toolbox.post {
                        toolboxParams?.let { params ->
                            val display = resources.displayMetrics
                            params.x = (display.widthPixels - toolbox.width - dp(16)).coerceAtLeast(0)
                            params.y = (display.heightPixels - toolbox.height - dp(32)).coerceAtLeast(0)
                            windowManager?.updateViewLayout(toolbox, params)
                        }
                    }
                    _active.value = true
                } catch (error: Exception) {
                    stopOverlay()
                    showFailure(error.message ?: "Could not start the sight overlay.")
                }
            }
            else -> stopOverlay()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopOverlay()
        super.onDestroy()
    }

    private fun startInForeground() {
        val channelId = "sight_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Sight overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SightOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Scoped sight overlay is active")
            .setContentText("Tap Stop to remove the sight.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop overlay", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun overlayLayoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        alpha = 1f
    }

    private fun toolboxLayoutParams() = WindowManager.LayoutParams(
        dp(224),
        dp(310),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun refreshOverlay() {
        overlayView?.update(offsetX, offsetY, scale, opacity, orthographicGuide)
    }

    private fun moveToolbox(deltaX: Float, deltaY: Float) {
        val view = toolboxView ?: return
        val params = toolboxParams ?: return
        params.x = (params.x + deltaX.toInt()).coerceIn(0, resources.displayMetrics.widthPixels - view.width)
        params.y = (params.y + deltaY.toInt()).coerceIn(0, resources.displayMetrics.heightPixels - view.height)
        windowManager?.updateViewLayout(view, params)
    }

    private fun removeOverlay() {
        toolboxView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: IllegalArgumentException) {
                // The system may already have removed the overlay window.
            }
        }
        toolboxView = null
        toolboxParams = null
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: IllegalArgumentException) {
                // The system may already have removed the overlay window.
            }
            view.release()
        }
        overlayView = null
        overlayParams = null
        windowManager = null
        _active.value = false
    }

    private fun stopOverlay() {
        removeOverlay()
        imageFile?.delete()
        imageFile = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun showFailure(message: String) {
        val notification = NotificationCompat.Builder(this, "sight_overlay")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Scoped overlay stopped")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, notification)
    }

    private class SightOverlayView(
        context: android.content.Context,
        private val bitmap: android.graphics.Bitmap
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 75, 215, 245)
            strokeWidth = context.resources.displayMetrics.density
        }
        private var offsetX = 0f
        private var offsetY = 0f
        private var scale = 0.9f
        private var opacity = 0.75f
        private var orthographicGuide = true

        init {
            contentDescription = "Custom sight overlay"
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val side = min(width, height) * scale
            val centerX = width / 2f + offsetX
            val centerY = height / 2f + offsetY
            val left = centerX - side / 2f
            val top = centerY - side / 2f
            paint.alpha = (opacity * 255).toInt()
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + side, top + side), paint)
            if (orthographicGuide) {
                val centerScreenX = width / 2f
                val centerScreenY = height / 2f
                val radius = 16f * resources.displayMetrics.density
                canvas.drawLine(centerScreenX - radius, centerScreenY, centerScreenX + radius, centerScreenY, guidePaint)
                canvas.drawLine(centerScreenX, centerScreenY - radius, centerScreenX, centerScreenY + radius, guidePaint)
            }
        }

        fun update(offsetX: Float, offsetY: Float, scale: Float, opacity: Float, guide: Boolean) {
            this.offsetX = offsetX
            this.offsetY = offsetY
            this.scale = scale
            this.opacity = opacity
            this.orthographicGuide = guide
            invalidate()
        }

        fun release() {
            bitmap.recycle()
        }
    }

    private inner class OverlayToolboxView(context: android.content.Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(230, 15, 23, 31) }
        private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(38, 57, 72) }
        private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(33, 116, 135) }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            textAlign = Paint.Align.CENTER
        }
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRoundRect(RectF(0f, 0f, w, h), 12f * density, 12f * density, panelPaint)
            canvas.drawText("SCOPED • DRAG TO MOVE", w / 2f, 22f * density, textPaint)
            drawButton(canvas, RectF(12f * density, 34f * density, w - 12f * density, 64f * density),
                if (orthographicGuide) "ORTHO GUIDE: ON" else "ORTHO GUIDE: OFF", orthographicGuide)
            drawButton(canvas, RectF(12f * density, 72f * density, w - 12f * density, 102f * density),
                "CENTER RETICLE", false)

            val buttonWidth = 48f * density
            val gap = 8f * density
            val rowCenter = w / 2f
            drawButton(canvas, RectF(rowCenter - buttonWidth / 2f, 110f * density, rowCenter + buttonWidth / 2f, 142f * density), "↑", false)
            drawButton(canvas, RectF(rowCenter - buttonWidth - gap, 146f * density, rowCenter - gap, 178f * density), "←", false)
            drawButton(canvas, RectF(rowCenter + gap, 146f * density, rowCenter + buttonWidth + gap, 178f * density), "→", false)
            drawButton(canvas, RectF(rowCenter - buttonWidth / 2f, 182f * density, rowCenter + buttonWidth / 2f, 214f * density), "↓", false)

            canvas.drawText("OPACITY  ${(opacity * 100).toInt()}%", w / 2f, 231f * density, textPaint)
            drawButton(canvas, RectF(12f * density, 238f * density, w / 2f - 4f * density, 264f * density), "OPACITY −", false)
            drawButton(canvas, RectF(w / 2f + 4f * density, 238f * density, w - 12f * density, 264f * density), "OPACITY +", false)
            canvas.drawText("SIZE  ${(scale * 100).toInt()}%", w / 2f, 282f * density, textPaint)
            drawButton(canvas, RectF(12f * density, 288f * density, w / 2f - 4f * density, h - 8f * density), "SIZE −", false)
            drawButton(canvas, RectF(w / 2f + 4f * density, 288f * density, w - 12f * density, h - 8f * density), "SIZE +", false)
        }

        private fun drawButton(canvas: Canvas, rect: RectF, label: String, selected: Boolean) {
            canvas.drawRoundRect(rect, 6f * density, 6f * density, if (selected) selectedPaint else buttonPaint)
            canvas.drawText(label, rect.centerX(), rect.centerY() + 4f * density, textPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = event.y < 30f * density
                    return true
                }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    moveToolbox(event.rawX - downX, event.rawY - downY)
                    downX = event.rawX
                    downY = event.rawY
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) handleTap(event.x, event.y)
                    dragging = false
                    return true
                }
            }
            return true
        }

        private fun handleTap(x: Float, y: Float) {
            val px = x / density
            val py = y / density
            when {
                py in 34f..64f -> orthographicGuide = !orthographicGuide
                py in 72f..102f -> {
                    offsetX = 0f
                    offsetY = 0f
                }
                py in 110f..142f -> offsetY -= dp(4).toFloat()
                py in 146f..178f && px < width / density / 2f -> offsetX -= dp(4).toFloat()
                py in 146f..178f -> offsetX += dp(4).toFloat()
                py in 182f..214f -> offsetY += dp(4).toFloat()
                py in 238f..264f && px < width / density / 2f -> opacity = (opacity - 0.1f).coerceAtLeast(0.2f)
                py in 238f..264f -> opacity = (opacity + 0.1f).coerceAtMost(1f)
                py in 288f..310f && px < width / density / 2f -> scale = (scale - 0.05f).coerceAtLeast(0.25f)
                py in 288f..310f -> scale = (scale + 0.05f).coerceAtMost(1.5f)
                else -> return
            }
            refreshOverlay()
            invalidate()
        }
    }

    companion object {
        private val _active = MutableStateFlow(false)
        val active = _active.asStateFlow()

        const val ACTION_SHOW = "com.scoped.app.action.SHOW_SIGHT"
        const val ACTION_STOP = "com.scoped.app.action.STOP_SIGHT"
        const val EXTRA_IMAGE_PATH = "image_path"
        const val EXTRA_SCALE = "scale"
        const val EXTRA_OPACITY = "opacity"
        private const val NOTIFICATION_ID = 401

        fun show(
            context: android.content.Context,
            imageFile: File,
            scale: Float = 0.9f,
            opacity: Float = 0.75f
        ) {
            val intent = Intent(context, SightOverlayService::class.java)
                .setAction(ACTION_SHOW)
                .putExtra(EXTRA_IMAGE_PATH, imageFile.absolutePath)
                .putExtra(EXTRA_SCALE, scale)
                .putExtra(EXTRA_OPACITY, opacity)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: android.content.Context) {
            context.startService(
                Intent(context, SightOverlayService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
