package com.scoped.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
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
    private var imageFile: File? = null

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
                    val scale = intent.getFloatExtra(EXTRA_SCALE, 0.9f).coerceIn(0.25f, 1.5f)
                    windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                    val view = SightOverlayView(this, bitmap, scale)
                    overlayView = view
                    windowManager?.addView(view, overlayLayoutParams())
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
            .addAction(0, "Stop overlay", stopIntent)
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
        alpha = 0.75f
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: IllegalArgumentException) {
                // The system may already have removed the overlay window.
            }
            view.release()
        }
        overlayView = null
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
        private val bitmap: android.graphics.Bitmap,
        private val scale: Float
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            contentDescription = "Custom sight overlay"
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val side = min(width, height) * scale
            val left = (width - side) / 2f
            val top = (height - side) / 2f
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + side, top + side), paint)
        }

        fun release() {
            bitmap.recycle()
        }
    }

    companion object {
        private val _active = MutableStateFlow(false)
        val active = _active.asStateFlow()

        const val ACTION_SHOW = "com.scoped.app.action.SHOW_SIGHT"
        const val ACTION_STOP = "com.scoped.app.action.STOP_SIGHT"
        const val EXTRA_IMAGE_PATH = "image_path"
        const val EXTRA_SCALE = "scale"
        private const val NOTIFICATION_ID = 401

        fun show(context: android.content.Context, imageFile: File, scale: Float = 0.9f) {
            val intent = Intent(context, SightOverlayService::class.java)
                .setAction(ACTION_SHOW)
                .putExtra(EXTRA_IMAGE_PATH, imageFile.absolutePath)
                .putExtra(EXTRA_SCALE, scale)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: android.content.Context) {
            context.startService(
                Intent(context, SightOverlayService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
