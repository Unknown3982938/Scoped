package com.scoped.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/** What Screen reading currently believes about the game. */
internal enum class ScopeReading { UNKNOWN, UNSCOPED, SCOPED }

/** Process-wide state shared between the reader, the overlay and the Compose UI. */
internal object ScreenReaderStatus {
    var running by mutableStateOf(false)

    /** Debounced result (what the sight actually follows). */
    var reading by mutableStateOf(ScopeReading.UNKNOWN)

    /** One line of live numbers, shown in the tuner so calibration can be judged. */
    var debug by mutableStateOf("")
    var onSamples by mutableIntStateOf(0)
    var offSamples by mutableIntStateOf(0)

    /** Set by the overlay while the sampled area is edited or covered; detection holds still. */
    @Volatile var paused = false

    /** Centre of the sampled area as a fraction of the screen (the scope button's position). */
    @Volatile var regionX = 0.91f
    @Volatile var regionY = 0.75f

    /** 0..1, see [OverlayConfig.readerTolerance]. */
    @Volatile var tolerance = 0.35f

    /** Milliseconds between checks (the tuner's speed slider). */
    @Volatile var intervalMs = 80L

    // Dynamic zoom (kept separate from the scope detection above).
    @Volatile var zoomEnabled = false

    /** True: the zoom slider being visible decides "scoped" (instead of the button's look). */
    @Volatile var cueSlider = false
    var zoomReady by mutableStateOf(false)
    /** Last slider position seen, 0..1 (1 = top), or -1 when not seen. */
    var zoomValue by mutableStateOf(-1f)
    var zoomDebug by mutableStateOf("")
    @Volatile var zoomVersion = 0

    /** Bumped when the calibration is cleared so a running reader reloads it. */
    @Volatile var calibrationVersion = 0
}

/**
 * Screen reading (Beta). Looks at two things on each captured frame, all locally and only as a
 * few averaged colours (no screenshot is stored or sent anywhere):
 *  - a grid of colours over the scope button, where the game shows its scoped / unscoped state;
 *  - a handful of patches around the screen edges, which change a lot between scoped view, normal
 *    view and menus.
 * The player calibrates by capturing bursts of frames in each state. For every number we learn the
 * average and how much it wanders (backgrounds move, the button icon does not). A frame is then
 * compared with both states, weighting steady numbers heavily and wandering ones lightly. A frame
 * that matches neither state (a menu, a loading screen) reads as UNKNOWN, which hides the sight.
 */
class ScreenReaderService : Service() {
    companion object {
        private const val ACTION_START = "com.scoped.app.screenreader.START"
        private const val ACTION_STOP = "com.scoped.app.screenreader.STOP"
        private const val ACTION_SAMPLE = "com.scoped.app.screenreader.SAMPLE"
        private const val ACTION_ZOOM = "com.scoped.app.screenreader.ZOOM"
        private const val ACTION_START_A11Y = "com.scoped.app.screenreader.START_A11Y"
        private const val EXTRA_TOP = "top"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_RESULT_DATA = "resultData"
        private const val EXTRA_SCOPED = "scoped"
        private const val CHANNEL_ID = "scoped_screen_reader"
        private const val NOTIFICATION_ID = 28
        private const val PREFS = "scoped_scope_detector"

        // Features.
        private const val GRID = 12
        private const val BUTTON_FEATURES = GRID * GRID * 3
        private val PATCHES = arrayOf(
            floatArrayOf(0.04f, 0.06f), floatArrayOf(0.96f, 0.06f),
            floatArrayOf(0.04f, 0.94f), floatArrayOf(0.96f, 0.94f),
            floatArrayOf(0.50f, 0.04f), floatArrayOf(0.50f, 0.96f)
        )
        private val PATCH_FEATURES = PATCHES.size * 3
        private val FEATURES = BUTTON_FEATURES + PATCH_FEATURES

        /** The capture is taken at half size: plenty for averaged colours, far cheaper. */
        private const val SCALE = 0.5f
        private const val BUTTON_RADIUS_DP = 27f

        private const val VARIANCE_FLOOR = 150f
        private const val MIN_SAMPLES = 8
        private const val MAX_SAMPLES = 240
        private const val BURST_FRAMES = 14
        private const val A11Y_BURST_FRAMES = 8
        /** Android allows an accessibility screenshot about every 333 ms. */
        private const val A11Y_MIN_INTERVAL_MS = 340L
        private const val CAPTURE_MS = 100L
        private const val CAPTURE_SETTLE_MS = 350L
        private const val MIN_CONFIDENCE = 0.58f

        fun start(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, ScreenReaderService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, resultData)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Starts reading through accessibility screenshots: no capture session, no consent prompt. */
        fun startAccessibility(context: Context) {
            context.startService(
                Intent(context, ScreenReaderService::class.java).setAction(ACTION_START_A11Y)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenReaderService::class.java).setAction(ACTION_STOP))
        }

        /** Captures a burst of frames for the given state. Only works while the reader runs. */
        fun recordSample(context: Context, scoped: Boolean) {
            if (!ScreenReaderStatus.running) return
            context.startService(
                Intent(context, ScreenReaderService::class.java)
                    .setAction(ACTION_SAMPLE)
                    .putExtra(EXTRA_SCOPED, scoped)
            )
        }

        /** Captures one frame of the zoom slider at its top or bottom end. */
        fun recordZoom(context: Context, top: Boolean) {
            if (!ScreenReaderStatus.running) return
            context.startService(
                Intent(context, ScreenReaderService::class.java)
                    .setAction(ACTION_ZOOM)
                    .putExtra(EXTRA_TOP, top)
            )
        }

        fun resetZoom(context: Context) {
            context.getSharedPreferences("scoped_zoom", Context.MODE_PRIVATE).edit().clear().apply()
            ScreenReaderStatus.zoomReady = false
            ScreenReaderStatus.zoomValue = -1f
            ScreenReaderStatus.zoomVersion++
        }

        fun resetCalibration(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            ScreenReaderStatus.onSamples = 0
            ScreenReaderStatus.offSamples = 0
            ScreenReaderStatus.calibrationVersion++
        }

        /** Calibrated means both states have enough samples, taken at the button's current spot. */
        fun isCalibrated(context: Context): Boolean {
            val c = ConfigStore.load(context)
            return isCalibrated(context, c.controlButtonX, c.controlButtonY, c.scopeCueSlider)
        }

        fun isCalibrated(
            context: Context,
            buttonX: Float,
            buttonY: Float,
            sliderCue: Boolean = false
        ): Boolean {
            if (sliderCue) {
                // The slider cue needs only the zoom slider calibration.
                return context.getSharedPreferences("scoped_zoom", Context.MODE_PRIVATE)
                    .getInt("r", 0) > 0
            }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getInt("on_n", 0) < MIN_SAMPLES || prefs.getInt("off_n", 0) < MIN_SAMPLES) {
                return false
            }
            val moved = abs(prefs.getFloat("calX", -1f) - buttonX) > 0.012f ||
                abs(prefs.getFloat("calY", -1f) - buttonY) > 0.012f
            return !moved
        }
    }

    private class Stats {
        var n = 0
        val mean = FloatArray(FEATURES)
        val m2 = FloatArray(FEATURES)

        fun add(x: FloatArray) {
            n++
            for (i in 0 until FEATURES) {
                val d = x[i] - mean[i]
                mean[i] += d / n
                m2[i] += d * (x[i] - mean[i])
            }
        }

        fun variance(i: Int): Float = if (n > 1) m2[i] / (n - 1) else 0f

        fun serialize(): String {
            val sb = StringBuilder().append(n).append('|')
            for (i in 0 until FEATURES) sb.append(if (i == 0) "" else ",").append("%.1f".format(java.util.Locale.US, mean[i]))
            sb.append('|')
            for (i in 0 until FEATURES) sb.append(if (i == 0) "" else ",").append("%.1f".format(java.util.Locale.US, m2[i]))
            return sb.toString()
        }

        companion object {
            fun parse(text: String?): Stats? {
                if (text == null) return null
                val parts = text.split('|')
                if (parts.size != 3) return null
                val n = parts[0].toIntOrNull() ?: return null
                val means = parts[1].split(',').mapNotNull { it.toFloatOrNull() }
                val m2s = parts[2].split(',').mapNotNull { it.toFloatOrNull() }
                if (means.size != FEATURES || m2s.size != FEATURES) return null
                return Stats().also { s ->
                    s.n = n
                    for (i in 0 until FEATURES) {
                        s.mean[i] = means[i]
                        s.m2[i] = m2s[i]
                    }
                }
            }
        }
    }

    private class Capture(val scoped: Boolean, val startAt: Long, var remaining: Int) {
        var checked = false
    }

    private class ZoomJob(val top: Boolean, val startAt: Long)

    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null

    // Worker-thread state.
    private val features = FloatArray(FEATURES)
    private var on = Stats()
    private var off = Stats()
    private var loadedVersion = -1
    private var calX = -1f
    private var calY = -1f
    @Volatile private var capture: Capture? = null
    @Volatile private var zoomJob: ZoomJob? = null
    private var zoomTracker: ZoomTracker? = null
    private var zoomLoadedVersion = -1
    private var a11yLoop = false
    private var a11yBuffer: java.nio.ByteBuffer? = null
    private var a11yFailures = 0
    private var lastAnalysisAt = 0L
    private var lastDebugAt = 0L
    private var lastZoomDebugAt = 0L
    private var stable = ScopeReading.UNKNOWN
    private var candidate = ScopeReading.UNKNOWN
    private var candidateFrames = 0
    private var imageW = 0
    private var imageH = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent ?: return START_NOT_STICKY
        when (command.action) {
            ACTION_STOP -> {
                stopSelf()
            }
            ACTION_START_A11Y -> if (!a11yLoop && projection == null) startAccessibilityCapture()
            ACTION_SAMPLE -> {
                if (projection == null && !a11yLoop) {
                    toast("Screen reading is not running.")
                } else {
                    val scoped = command.getBooleanExtra(EXTRA_SCOPED, false)
                    capture = Capture(
                        scoped,
                        SystemClock.elapsedRealtime() + CAPTURE_SETTLE_MS,
                        if (a11yLoop) A11Y_BURST_FRAMES else BURST_FRAMES
                    )
                }
            }
            ACTION_ZOOM -> {
                if (projection == null && !a11yLoop) {
                    toast("Screen reading is not running.")
                } else {
                    zoomJob = ZoomJob(
                        command.getBooleanExtra(EXTRA_TOP, true),
                        SystemClock.elapsedRealtime() + CAPTURE_SETTLE_MS
                    )
                }
            }
            ACTION_START -> if (projection != null) {
                // Already running; a repeated start must still satisfy startForegroundService().
                enterForeground()
            } else {
                try {
                    startCapture(command)
                } catch (e: SecurityException) {
                    failCapture("Screen-reading permission was rejected: ${e.message}")
                } catch (e: IllegalStateException) {
                    failCapture("Could not start screen reading: ${e.message}")
                } catch (e: RuntimeException) {
                    failCapture("Could not start screen reading: ${e.message}")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        val resultCode = intent.getIntExtra("resultCode", 0)
        val resultData = intent.intentExtra("resultData")
        // Every start through startForegroundService() must reach startForeground().
        enterForeground()
        if (resultCode == 0 || resultData == null) {
            stopSelf()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = manager.getMediaProjection(resultCode, resultData)
        projection = mediaProjection
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val (width, height, densityDpi) = screenMetrics(wm)
        imageW = (width * SCALE).roundToInt().coerceAtLeast(16)
        imageH = (height * SCALE).roundToInt().coerceAtLeast(16)
        val imageReader = ImageReader.newInstance(imageW, imageH, PixelFormat.RGBA_8888, 2)
        reader = imageReader
        worker = HandlerThread("ScopedScreenReader").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        imageReader.setOnImageAvailableListener({ source -> onFrame(source) }, workerHandler)
        // Android 14+ requires the callback to be registered before the display is created.
        mediaProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, main)
        display = mediaProjection.createVirtualDisplay(
            "Scoped screen reader",
            imageW,
            imageH,
            (densityDpi * SCALE).roundToInt().coerceAtLeast(60),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            workerHandler
        ) ?: throw IllegalStateException("Android did not create a screen-capture display.")
        initPipeline()
        ScreenReaderStatus.running = true
    }

    private fun initPipeline() {
        val config = ConfigStore.load(this)
        ScreenReaderStatus.regionX = config.controlButtonX
        ScreenReaderStatus.regionY = config.controlButtonY
        ScreenReaderStatus.tolerance = config.readerTolerance
        ScreenReaderStatus.intervalMs = config.readerIntervalMs.toLong()
        ScreenReaderStatus.zoomEnabled = config.zoomEnabled
        ScreenReaderStatus.cueSlider = config.scopeCueSlider
        zoomTracker = ZoomTracker(this).also { it.load() }
        zoomLoadedVersion = ScreenReaderStatus.zoomVersion
        ScreenReaderStatus.zoomReady = zoomTracker?.ready == true
        reloadModel()
    }

    // ---------------------------------------------------------------------------------------
    // Accessibility screenshots (works alongside screen recorders; about 3 frames a second)
    // ---------------------------------------------------------------------------------------

    private fun startAccessibilityCapture() {
        if (Build.VERSION.SDK_INT < 30) {
            toast("Reading through accessibility needs Android 11 or newer.")
            stopSelf()
            return
        }
        if (!GameInputAccessibilityService.connected()) {
            toast("Turn on the Scoped accessibility service first.")
            stopSelf()
            return
        }
        worker = HandlerThread("ScopedScreenReader").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        initPipeline()
        a11yLoop = true
        a11yFailures = 0
        ScreenReaderStatus.running = true
        workerHandler?.post { pollScreenshot() }
    }

    private fun pollScreenshot() {
        if (!a11yLoop) return
        val handler = workerHandler ?: return
        val started = SystemClock.elapsedRealtime()
        val queued = GameInputAccessibilityService.screenshot({ task -> handler.post(task) }) { bitmap ->
            try {
                if (bitmap != null && a11yLoop) {
                    a11yFailures = 0
                    processFrame(frameOfBitmap(bitmap))
                } else if (bitmap == null) {
                    a11yFailures++
                }
            } finally {
                bitmap?.recycle()
            }
            scheduleNextPoll(started)
        }
        if (!queued) {
            a11yFailures++
            scheduleNextPoll(started)
        }
    }

    private fun scheduleNextPoll(started: Long) {
        if (!a11yLoop) return
        if (a11yFailures == 12) {
            toast("Screenshots keep failing. Check that the Scoped accessibility service is on.")
        }
        val interval = maxOf(A11Y_MIN_INTERVAL_MS, ScreenReaderStatus.intervalMs)
        val elapsed = SystemClock.elapsedRealtime() - started
        val floor = if (a11yFailures > 0) 500L else 0L
        workerHandler?.postDelayed({ pollScreenshot() }, maxOf(interval - elapsed, floor))
    }

    /** Shrinks a screenshot to the same half-size RGBA layout the screen-capture path produces. */
    private fun frameOfBitmap(bitmap: Bitmap): ZoomFrame {
        val w = (bitmap.width * SCALE).roundToInt().coerceAtLeast(16)
        val h = (bitmap.height * SCALE).roundToInt().coerceAtLeast(16)
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, false)
        val need = w * h * 4
        var buffer = a11yBuffer
        if (buffer == null || buffer.capacity() != need) {
            buffer = java.nio.ByteBuffer.allocateDirect(need)
            a11yBuffer = buffer
        }
        buffer.clear()
        scaled.copyPixelsToBuffer(buffer)
        buffer.rewind()
        if (scaled !== bitmap) scaled.recycle()
        return ZoomFrame(buffer, w * 4, 4, w, h)
    }

    private fun enterForeground() {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun failCapture(message: String) {
        toast(message)
        stopSelf()
    }

    // ---------------------------------------------------------------------------------------
    // Frames
    // ---------------------------------------------------------------------------------------

    private fun onFrame(source: ImageReader) {
        // Always take the frame, even when we skip it, so the capture pipeline never stalls.
        val image = try {
            source.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        } ?: return
        try {
            processFrame(frameOf(image))
        } finally {
            image.close()
        }
    }

    private fun frameOf(image: Image): ZoomFrame {
        val plane = image.planes[0]
        return ZoomFrame(plane.buffer, plane.rowStride, plane.pixelStride, image.width, image.height)
    }

    /** Everything that happens to a frame, whichever way it was captured. */
    private fun processFrame(f: ZoomFrame) {
        val now = SystemClock.elapsedRealtime()
        val zj = zoomJob
        if (zj != null) {
            if (now < zj.startAt) return
            zoomJob = null
            val tracker = ensureZoomLoaded()
            val message = tracker?.capture(zj.top, f) ?: "Zoom is not ready."
            val ready = tracker?.ready == true
            main.post { ScreenReaderStatus.zoomReady = ready }
            toast(message)
            OverlayService.captureFinished()
            return
        }
        val job = capture
        val interval = if (job != null) CAPTURE_MS else ScreenReaderStatus.intervalMs
        if (now - lastAnalysisAt < interval) return
        if (job == null && ScreenReaderStatus.paused) return
        if (job != null && now < job.startAt) return
        lastAnalysisAt = now
        if (loadedVersion != ScreenReaderStatus.calibrationVersion) reloadModel()
        if (job != null) {
            if (!extract(f)) return
            recordCapture(job)
            return
        }
        if (ScreenReaderStatus.cueSlider) {
            detectBySlider(f, now)
            return
        }
        if (!extract(f)) return
        detect(now)
        if (ScreenReaderStatus.zoomEnabled && stable == ScopeReading.SCOPED) trackZoom(f, now)
    }

    private fun ensureZoomLoaded(): ZoomTracker? {
        val tracker = zoomTracker ?: return null
        if (zoomLoadedVersion != ScreenReaderStatus.zoomVersion) {
            tracker.load()
            zoomLoadedVersion = ScreenReaderStatus.zoomVersion
            val ready = tracker.ready
            main.post { ScreenReaderStatus.zoomReady = ready }
        }
        return tracker
    }

    private fun trackZoom(f: ZoomFrame, now: Long) {
        val tracker = ensureZoomLoaded() ?: return
        if (!tracker.ready) return
        val result = tracker.track(f) ?: return
        publishZoom(result, now)
    }

    private fun publishZoom(result: ZoomTracker.Result, now: Long) {
        if (now - lastZoomDebugAt >= 250) {
            lastZoomDebugAt = now
            val text = if (result.value < 0f) "slider not found (match %.0f)".format(result.score)
            else "slider %d%% (match %.0f)".format((result.value * 100).roundToInt(), result.score)
            main.post { ScreenReaderStatus.zoomDebug = text }
        }
        if (result.value < 0f) return
        val v = result.value
        main.post {
            ScreenReaderStatus.zoomValue = v
            OverlayService.reportZoom(v)
        }
    }

    /** "Scoped" = the zoom slider is on screen. It only exists in the scope view, so it is a clean cue. */
    private fun detectBySlider(f: ZoomFrame, now: Long) {
        val tracker = ensureZoomLoaded()
        if (tracker == null || !tracker.ready) {
            publishDebug(now, "Zoom slider not calibrated yet")
            return
        }
        val result = tracker.track(f) ?: return
        val present = result.value >= 0f
        publishDebug(now, "slider %s (match %.0f)".format(if (present) "seen" else "not seen", result.score))
        if (present && ScreenReaderStatus.zoomEnabled) publishZoom(result, now)
        feed(
            if (present) ScopeReading.SCOPED else ScopeReading.UNSCOPED,
            strong = present && result.score < ZoomTracker.ACCEPT_SCORE / 2f
        )
    }

    /** Debounces a per-frame sample into the steady reading the sight follows. */
    private fun feed(sample: ScopeReading, strong: Boolean) {
        if (sample == candidate) candidateFrames++ else {
            candidate = sample
            candidateFrames = 1
        }
        val needed = when {
            candidate == ScopeReading.UNKNOWN -> 5
            strong -> 1
            else -> 2
        }
        if (candidate != stable && candidateFrames >= needed) stable = candidate
        val result = stable
        main.post {
            ScreenReaderStatus.reading = result
            OverlayService.reportReading(result)
        }
    }

    /** Fills [features] from the frame. Reads the pixels in place; no bitmap is made. */
    private fun extract(f: ZoomFrame): Boolean {
        val buffer = f.buffer
        val pixelStride = f.pixelStride
        val rowStride = f.rowStride
        val w = f.w
        val h = f.h
        if (w < 16 || h < 16) return false

        val radius = BUTTON_RADIUS_DP * resources.displayMetrics.density * SCALE
        val cx = w * ScreenReaderStatus.regionX
        val cy = h * ScreenReaderStatus.regionY
        val cell = radius * 2f / GRID
        val spread = (cell / 3f).coerceAtLeast(1f)
        var k = 0
        for (gy in 0 until GRID) {
            for (gx in 0 until GRID) {
                val px = cx - radius + (gx + 0.5f) * cell
                val py = cy - radius + (gy + 0.5f) * cell
                averageAt(buffer, rowStride, pixelStride, w, h, px, py, spread, k)
                k += 3
            }
        }
        val patchSpread = (w * 0.01f).coerceAtLeast(1f)
        for (p in PATCHES) {
            averageAt(buffer, rowStride, pixelStride, w, h, w * p[0], h * p[1], patchSpread, k)
            k += 3
        }
        return true
    }

    /** Average of a 3x3 spread of pixels around (px, py), written to [features] at [at]. */
    private fun averageAt(
        buffer: java.nio.ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        w: Int,
        h: Int,
        px: Float,
        py: Float,
        spread: Float,
        at: Int
    ) {
        var r = 0
        var g = 0
        var b = 0
        for (oy in -1..1) {
            val y = (py + oy * spread).roundToInt().coerceIn(0, h - 1)
            for (ox in -1..1) {
                val x = (px + ox * spread).roundToInt().coerceIn(0, w - 1)
                val i = y * rowStride + x * pixelStride
                r += buffer.get(i).toInt() and 0xFF
                g += buffer.get(i + 1).toInt() and 0xFF
                b += buffer.get(i + 2).toInt() and 0xFF
            }
        }
        features[at] = r / 9f
        features[at + 1] = g / 9f
        features[at + 2] = b / 9f
    }

    // ---------------------------------------------------------------------------------------
    // Calibration
    // ---------------------------------------------------------------------------------------

    private fun reloadModel() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        on = Stats.parse(prefs.getString("v2_on", null)) ?: Stats()
        off = Stats.parse(prefs.getString("v2_off", null)) ?: Stats()
        calX = prefs.getFloat("calX", -1f)
        calY = prefs.getFloat("calY", -1f)
        loadedVersion = ScreenReaderStatus.calibrationVersion
        stable = ScopeReading.UNKNOWN
        candidate = ScopeReading.UNKNOWN
        candidateFrames = 0
        postCounts()
    }

    private fun postCounts() {
        val onN = on.n
        val offN = off.n
        main.post {
            ScreenReaderStatus.onSamples = onN
            ScreenReaderStatus.offSamples = offN
        }
    }

    private fun spotMoved(): Boolean =
        calX >= 0f && (abs(calX - ScreenReaderStatus.regionX) > 0.012f ||
            abs(calY - ScreenReaderStatus.regionY) > 0.012f)

    private fun recordCapture(job: Capture) {
        if (!job.checked) {
            job.checked = true
            // Samples taken at another spot would poison the model, so start over if the spot moved.
            if (spotMoved()) {
                on = Stats()
                off = Stats()
            }
        }
        val target = if (job.scoped) on else off
        if (target.n < MAX_SAMPLES) target.add(features)
        job.remaining--
        if (job.remaining > 0) return
        capture = null

        calX = ScreenReaderStatus.regionX
        calY = ScreenReaderStatus.regionY
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("v2_on", on.serialize())
            .putString("v2_off", off.serialize())
            .putInt("on_n", on.n)
            .putInt("off_n", off.n)
            .putFloat("calX", calX)
            .putFloat("calY", calY)
            .apply()
        postCounts()

        val separation = separation()
        val label = if (job.scoped) "Scoped" else "Unscoped"
        val total = if (job.scoped) on.n else off.n
        val message = when {
            on.n < MIN_SAMPLES || off.n < MIN_SAMPLES ->
                "$label saved ($total samples). Now capture the other state."
            separation < 1.2f ->
                "$label saved, but both states look almost the same here. Move the ring so it covers the part of the button that changes."
            else -> "$label saved ($total samples). Calibration is ready."
        }
        toast(message)
        OverlayService.captureFinished()
    }

    /** How different the two states are, in "wander" units. Below about 1 they cannot be told apart. */
    private fun separation(): Float {
        if (on.n < 3 || off.n < 3) return Float.MAX_VALUE
        var sum = 0f
        for (i in 0 until FEATURES) {
            val d = on.mean[i] - off.mean[i]
            sum += d * d / (on.variance(i) + off.variance(i) + VARIANCE_FLOOR)
        }
        return sum / FEATURES * 10f
    }

    // ---------------------------------------------------------------------------------------
    // Detection
    // ---------------------------------------------------------------------------------------

    private fun distance(stats: Stats): Float {
        var button = 0f
        for (i in 0 until BUTTON_FEATURES) {
            val d = features[i] - stats.mean[i]
            button += d * d / (stats.variance(i) + VARIANCE_FLOOR)
        }
        var patches = 0f
        for (i in BUTTON_FEATURES until FEATURES) {
            val d = features[i] - stats.mean[i]
            patches += d * d / (stats.variance(i) + VARIANCE_FLOOR)
        }
        return (button / BUTTON_FEATURES + patches / PATCH_FEATURES) / 2f
    }

    private fun detect(now: Long) {
        if (on.n < MIN_SAMPLES || off.n < MIN_SAMPLES) {
            publishDebug(now, "Not calibrated yet")
            return
        }
        if (spotMoved()) {
            publishDebug(now, "Button moved: capture both states again")
            return
        }
        val dOn = distance(on)
        val dOff = distance(off)
        val unknownAt = 6f + 24f * ScreenReaderStatus.tolerance
        val best = minOf(dOn, dOff)
        val worse = maxOf(dOn, dOff)
        val sample: ScopeReading
        if (best > unknownAt) {
            sample = ScopeReading.UNKNOWN
        } else {
            val confidence = worse / (best + worse + 0.0001f)
            if (confidence < MIN_CONFIDENCE) {
                // Too close to call: change nothing this frame.
                publishDebug(now, "scoped %.1f  not scoped %.1f  (unsure)".format(dOn, dOff))
                return
            }
            sample = if (dOn < dOff) ScopeReading.SCOPED else ScopeReading.UNSCOPED
        }
        publishDebug(
            now,
            "scoped %.1f  not scoped %.1f  limit %.0f".format(dOn, dOff, unknownAt)
        )
        feed(sample, strong = false)
    }

    private fun publishDebug(now: Long, text: String) {
        if (now - lastDebugAt < 250) return
        lastDebugAt = now
        main.post { ScreenReaderStatus.debug = text }
    }

    // ---------------------------------------------------------------------------------------
    // Service plumbing
    // ---------------------------------------------------------------------------------------

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Screen reading (Beta)", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.scoped.app.R.drawable.ic_stat_reticle)
            .setContentTitle("Scoped screen reading (Beta)")
            .setContentText("Comparing a few screen colours on this device to tell when you are scoped.")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        a11yLoop = false
        ScreenReaderStatus.running = false
        ScreenReaderStatus.reading = ScopeReading.UNKNOWN
        if (capture != null) {
            capture = null
            OverlayService.captureFinished()
        }
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        reader?.close()
        projection?.stop()
        worker?.quitSafely()
        super.onDestroy()
    }

    private fun toast(message: String) {
        main.post { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
    }

    private fun screenMetrics(wm: WindowManager): Triple<Int, Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        return Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    @Suppress("DEPRECATION")
    private fun Intent.intentExtra(key: String): Intent? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, Intent::class.java)
        else getParcelableExtra(key)
}
