package com.scoped.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

class ScreenReaderService : Service() {
    companion object {
        private const val ACTION_START = "com.scoped.app.screenreader.START"
        private const val ACTION_STOP = "com.scoped.app.screenreader.STOP"
        private const val ACTION_SAMPLE = "com.scoped.app.screenreader.SAMPLE"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_RESULT_DATA = "resultData"
        private const val EXTRA_SCOPED = "scoped"
        private const val CHANNEL_ID = "scoped_screen_reader"
        private const val NOTIFICATION_ID = 28
        private const val PREFS = "scoped_scope_detector"
        private const val GRID = 12

        fun start(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, ScreenReaderService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, resultData)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenReaderService::class.java).setAction(ACTION_STOP))
        }

        fun recordSample(context: Context, scoped: Boolean) {
            context.startService(
                Intent(context, ScreenReaderService::class.java)
                    .setAction(ACTION_SAMPLE)
                    .putExtra(EXTRA_SCOPED, scoped)
            )
        }

        fun isCalibrated(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return prefs.getString("off", null) != null && prefs.getString("on", null) != null
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    @Volatile
    private var pendingSample: Boolean? = null
    private var lastAnalysisAt = 0L
    private var lastDetectedState: Boolean? = null
    private var sameStateFrames = 0
    private var lastReportedState: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent ?: return START_NOT_STICKY
        when (command.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SAMPLE -> {
                pendingSample = command.getBooleanExtra(EXTRA_SCOPED, false)
                Toast.makeText(
                    this,
                    "Hold the game in the requested scope state while the sample is captured.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            ACTION_START -> if (projection == null) {
                try {
                    startCapture(command)
                } catch (e: SecurityException) {
                    failCapture("Screen-reading permission was rejected: ${e.message}")
                } catch (e: IllegalStateException) {
                    failCapture("Could not start screen reading: ${e.message}")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = intent.intentExtra(EXTRA_RESULT_DATA)
        if (resultCode == 0 || resultData == null) {
            stopSelf()
            return
        }
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = manager.getMediaProjection(resultCode, resultData)
        projection = mediaProjection
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (width, height, densityDpi) = screenMetrics(wm)
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = imageReader
        worker = HandlerThread("ScopedScreenReader").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        imageReader.setOnImageAvailableListener({ source -> onFrame(source, width, height) }, workerHandler)
        mediaProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, main)
        display = mediaProjection.createVirtualDisplay(
            "Scoped screen reader",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            workerHandler
        ) ?: throw IllegalStateException("Android did not create a screen-capture display.")
        ScreenReaderStatus.running = true
    }

    private fun failCapture(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    private fun onFrame(source: ImageReader, width: Int, height: Int) {
        val now = SystemClock.elapsedRealtime()
        val sampleRequested = pendingSample != null
        if (!sampleRequested && now - lastAnalysisAt < 300) return
        lastAnalysisAt = now
        val image = try {
            source.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        } ?: return
        image.use {
            val bitmap = imageToBitmap(image, width, height) ?: return
            val config = ConfigStore.load(this)
            val vector = sampleRegion(bitmap, config.controlButtonX, config.controlButtonY)
            bitmap.recycle()
            val target = pendingSample
            if (target != null) {
                pendingSample = null
                saveSample(target, vector)
            }
            detect(vector)
        }
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        val offset = (paddedWidth - width).coerceAtLeast(0) / 2
        val cropped = Bitmap.createBitmap(padded, offset, 0, width.coerceAtMost(padded.width - offset), height)
        if (cropped !== padded) padded.recycle()
        return cropped
    }

    private fun sampleRegion(bitmap: Bitmap, centerX: Float, centerY: Float): IntArray {
        val density = resources.displayMetrics.density
        val radius = (34f * density).roundToInt().coerceAtLeast(8)
        val cx = (bitmap.width * centerX).roundToInt().coerceIn(0, bitmap.width - 1)
        val cy = (bitmap.height * centerY).roundToInt().coerceIn(0, bitmap.height - 1)
        return IntArray(GRID * GRID) { i ->
            val gx = i % GRID
            val gy = i / GRID
            val x = (cx - radius + (gx + 0.5f) * (radius * 2f / GRID)).roundToInt()
                .coerceIn(0, bitmap.width - 1)
            val y = (cy - radius + (gy + 0.5f) * (radius * 2f / GRID)).roundToInt()
                .coerceIn(0, bitmap.height - 1)
            val color = bitmap.getPixel(x, y)
            ((android.graphics.Color.red(color) * 3 +
                android.graphics.Color.green(color) * 6 +
                android.graphics.Color.blue(color)) / 10)
        }
    }

    private fun saveSample(scoped: Boolean, vector: IntArray) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val otherKey = if (scoped) "off" else "on"
        val other = prefs.getString(otherKey, null)?.toIntArray()
        if (other != null && distance(vector, other) < 7f) {
            main.post {
                Toast.makeText(this, "Samples look too similar. Capture distinct scope states.", Toast.LENGTH_LONG).show()
            }
            return
        }
        prefs.edit().putString(if (scoped) "on" else "off", vector.joinToString(",")).apply()
        main.post {
            Toast.makeText(this, if (scoped) "Scoped reference saved." else "Unscoped reference saved.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun detect(vector: IntArray) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val off = prefs.getString("off", null)?.toIntArray() ?: return
        val on = prefs.getString("on", null)?.toIntArray() ?: return
        val offDistance = distance(vector, off)
        val onDistance = distance(vector, on)
        if (abs(offDistance - onDistance) < 5f || minOf(offDistance, onDistance) > 48f) {
            lastDetectedState = null
            sameStateFrames = 0
            return
        }
        val candidate = onDistance < offDistance
        if (candidate == lastDetectedState) {
            sameStateFrames++
        } else {
            lastDetectedState = candidate
            sameStateFrames = 1
        }
        if (sameStateFrames >= 2 && candidate != lastReportedState) {
            lastReportedState = candidate
            OverlayService.reportScopeState(this, candidate)
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Screen reading (Beta)", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.scoped.app.R.drawable.ic_stat_reticle)
            .setContentTitle("Scoped screen reading (Beta)")
            .setContentText("Analyzing the calibrated scope-button area on this device.")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        ScreenReaderStatus.running = false
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        reader?.close()
        projection?.stop()
        worker?.quitSafely()
        super.onDestroy()
    }

    private fun screenMetrics(wm: WindowManager): Triple<Int, Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        return Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    private fun String.toIntArray(): IntArray? =
        split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == GRID * GRID }?.toIntArray()

    private fun distance(a: IntArray, b: IntArray): Float =
        a.indices.sumOf { abs(a[it] - b[it]) }.toFloat() / a.size

    @Suppress("DEPRECATION")
    private fun Intent.intentExtra(key: String): Intent? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, Intent::class.java)
        else getParcelableExtra(key)
}

internal object ScreenReaderStatus {
    var running by mutableStateOf(false)
}
