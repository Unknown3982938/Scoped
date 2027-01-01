package com.scoped.app.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.scoped.app.MainActivity
import com.scoped.app.ProjectStore
import com.scoped.app.R
import com.scoped.app.ScopedTheme
import com.scoped.app.renderSightBitmap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the sight over the game and hosts the floating tuner.
 *
 * The overlay uses a click-through sight, a tuner, and optional game-control windows:
 *  - the sight: click-through, so touches reach the game;
 *  - the tuner panel: touchable, sized exactly to the panel, so the rest of the screen stays playable;
 *  - the notch: a tiny tab on the screen edge that recalls the tuner after it has been tucked away;
 *  - optional controls: touchable windows that forward explicit user gestures through accessibility.
 */
class OverlayService : Service() {

    companion object {
        private const val PREFIX = "com.scoped.app.overlay."
        const val ACTION_STOP = PREFIX + "STOP"
        const val ACTION_TOGGLE_SIGHT = PREFIX + "TOGGLE_SIGHT"
        const val ACTION_SHOW_TUNER = PREFIX + "SHOW_TUNER"
        const val ACTION_RELOAD = PREFIX + "RELOAD"
        private const val ACTION_START = PREFIX + "START"
        private const val CHANNEL_ID = "scoped_overlay"
        private const val NOTIFICATION_ID = 17

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, OverlayService::class.java).setAction(ACTION_START)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }

        /** Tells a running overlay to re-read its settings and sight library. */
        fun reload(context: Context) {
            if (OverlayStatus.running) {
                context.startService(
                    Intent(context, OverlayService::class.java).setAction(ACTION_RELOAD)
                )
            }
        }

        /** How long after a button press Screen reading is ignored (its frames may be stale). */
        private const val SETTLE_MS = 900L
        private const val TAP_START_DELAY_MS = 35L
        private const val TAP_RETRY_MS = 60L
        private const val TAP_ATTEMPTS = 4

        @Volatile
        private var live: OverlayService? = null

        /** Called by Screen reading (any thread) with its debounced result. */
        internal fun reportReading(reading: ScopeReading, decisionAtNanos: Long) {
            val service = live ?: return
            service.main.post { service.onReading(reading, decisionAtNanos) }
        }

        /** Called on the main thread with the zoom slider position, 0..1 (1 = top). */
        internal fun reportZoom(value: Float) {
            val service = live ?: return
            service.main.post { service.onZoom(value) }
        }

        /** Called by Screen reading (any thread) when a calibration burst has ended. */
        internal fun captureFinished() {
            val service = live ?: return
            service.main.post { service.finishCapture() }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val owner = OverlayOwner()
    private lateinit var wm: WindowManager
    private lateinit var model: OverlayModel

    private var ready = false
    private var ownerStarted = false
    private var destroyed = false

    private var density = 1f
    private var screenW = 0
    private var screenH = 0
    private var panelW = 0
    private var panelH = 0
    private var notchW = 0
    private var notchH = 0

    private var sightView: SightView? = null
    private var sightLp: WindowManager.LayoutParams? = null
    private var panelHost: PanelHost? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var notchView: NotchView? = null
    private var notchLp: WindowManager.LayoutParams? = null
    private var scopeControlView: ScopeControlButton? = null
    private var scopeControlLp: WindowManager.LayoutParams? = null
    private var zoneView: ZoneView? = null
    private var zoneLp: WindowManager.LayoutParams? = null

    /** Resting x/y of the expanded panel, in pixels. */
    private var panelXf = 0f
    private var panelYf = 0f
    private var dock = Dock.EXPANDED
    private var animating = false
    private var animator: ValueAnimator? = null

    private var hasSight = false
    private var sightFrameAspectRatio = 1f
    private var gameForeground = true

    // Scope state. `scoped` is what the sight follows when the scope gate is on.
    private var scoped = false
    private var settleUntil = 0L
    private var forwarding = false
    private var tapFailure = ""

    // Dynamic zoom (Beta). Kept apart from the scope state above.
    private var zoomValue = 0.5f
    private var zoomTarget = 1f
    private var zoomCurrent = 1f
    private val zoomTick = object : Runnable {
        override fun run() {
            if (destroyed) return
            zoomCurrent += (zoomTarget - zoomCurrent) * 0.35f
            if (kotlin.math.abs(zoomTarget - zoomCurrent) < 0.003f) zoomCurrent = zoomTarget
            sightView?.zoom = zoomCurrent
            if (zoomCurrent != zoomTarget) main.postDelayed(this, 16)
        }
    }
    private var capturing = false
    private val captureTimeout = Runnable { finishCapture() }
    private var watcher: ForegroundWatcher? = null

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        density = resources.displayMetrics.density
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createChannel()
        enterForeground()

        if (!Settings.canDrawOverlays(this)) {
            toast("Allow \"Display over other apps\" for Scoped first.")
            stopSelf()
            return
        }

        model = OverlayModel(ConfigStore.load(this))
        model.hasUsageAccess = Perms.hasUsageAccess(this)
        owner.start()
        ownerStarted = true
        readScreen()
        try {
            buildWindows()
        } catch (e: Exception) {
            toast("Could not draw the overlay: ${e.message}")
            stopSelf()
            return
        }
        ready = true
        live = this
        OverlayStatus.running = true
        loadLibrary()
        scheduleWatcher()
        applyVisibility()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ready) return START_NOT_STICKY
        val command = intent ?: return START_NOT_STICKY
        when (command.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_SIGHT -> update { it.copy(sightVisible = !it.sightVisible) }
            ACTION_SHOW_TUNER -> expand()
            ACTION_RELOAD -> {
                model.config = ConfigStore.load(this)
                sightView?.alpha = model.config.opacity
                applySightGeometry()
                applyGameControls()
                loadLibrary()
                scheduleWatcher()
                applyVisibility()
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (ready) main.post { relayout() }
    }

    override fun onDestroy() {
        destroyed = true
        ready = false
        if (live === this) live = null
        ScreenReaderStatus.paused = false
        main.removeCallbacksAndMessages(null)
        animator?.cancel()
        removeWindow(sightView)
        removeWindow(panelHost)
        removeWindow(notchView)
        removeWindow(scopeControlView)
        removeWindow(zoneView)
        sightView = null
        panelHost = null
        notchView = null
        scopeControlView = null
        zoneView = null
        if (ownerStarted) owner.stop()
        io.shutdownNow()
        OverlayStatus.scopeControlActive = false
        OverlayStatus.running = false
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------------------------

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    private fun enterForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun action(code: Int, name: String) = PendingIntent.getService(
            this, code, Intent(this, OverlayService::class.java).setAction(name), flags
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reticle)
            .setContentTitle("Scoped sight overlay")
            .setContentText("Running. Tap to open Scoped.")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Sight on/off", action(1, ACTION_TOGGLE_SIGHT))
            .addAction(0, "Tuner", action(2, ACTION_SHOW_TUNER))
            .addAction(0, "Stop", action(3, ACTION_STOP))
            .build()
    }

    // ---------------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------------

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    @Suppress("DEPRECATION")
    private fun readScreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.currentWindowMetrics.bounds
            screenW = bounds.width()
            screenH = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(metrics)
            screenW = metrics.widthPixels
            screenH = metrics.heightPixels
        }
        panelW = dp(PanelSpec.WIDTH_DP)
        panelH = min(dp(PanelSpec.HEIGHT_DP), screenH - dp(16))
        notchW = dp(PanelSpec.NOTCH_W_DP)
        notchH = dp(PanelSpec.NOTCH_H_DP)
    }

    private fun sightSizePx(): Pair<Int, Int> {
        val height = (min(screenW / sightFrameAspectRatio, screenH.toFloat()) *
            model.config.size * zoomHeadroom()).roundToInt().coerceAtLeast(dp(24))
        val width = (height * sightFrameAspectRatio).roundToInt().coerceAtLeast(dp(24))
        return Pair(width, height)
    }

    private fun offscreenX(side: Int): Int =
        if (side == Dock.LEFT) -panelW - dp(2) else screenW + dp(2)

    private fun clampPanel() {
        val margin = dp(8).toFloat()
        panelXf = panelXf.coerceIn(margin, (screenW - panelW - margin).coerceAtLeast(margin))
        panelYf = panelYf.coerceIn(0f, (screenH - panelH).coerceAtLeast(0).toFloat())
    }

    private fun restorePanelPosition() {
        val c = model.config
        panelXf = if (c.panelXFrac >= 0f) c.panelXFrac * screenW
        else if (c.gameControlsEnabled) dp(12).toFloat()
        else (screenW - panelW - dp(12)).toFloat()
        panelYf = if (c.panelYFrac >= 0f) c.panelYFrac * screenH
        else ((screenH - panelH) / 2f)
        clampPanel()
        model.panelOnRight = panelXf + panelW / 2f > screenW / 2f
    }

    private fun placeNotch(side: Int) {
        val lp = notchLp ?: return
        val view = notchView ?: return
        view.side = side
        lp.x = if (side == Dock.LEFT) 0 else screenW - notchW
        lp.y = (panelYf + panelH / 2f - notchH / 2f).roundToInt()
            .coerceIn(0, (screenH - notchH).coerceAtLeast(0))
        safeUpdate(view, lp)
    }

    // ---------------------------------------------------------------------------------------
    // Windows
    // ---------------------------------------------------------------------------------------

    private fun overlayParams(
        width: Int,
        height: Int,
        flags: Int
    ): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    private fun buildWindows() {
        val c = model.config

        // 1. The sight: click-through. Android 12+ only lets touches pass through another app's
        //    overlay when its window opacity is at most 0.8, so the window is capped just below that.
        val sight = SightView(this)
        val sightSize = sightSizePx()
        val slp = overlayParams(
            sightSize.first, sightSize.second, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        )
        slp.gravity = Gravity.CENTER
        slp.x = c.offsetX
        slp.y = c.offsetY
        slp.title = "Scoped sight"
        if (Build.VERSION.SDK_INT >= 31) slp.alpha = 0.79f
        sight.alpha = c.opacity
        sight.visibility = View.INVISIBLE
        wm.addView(sight, slp)
        sightView = sight
        sightLp = slp

        // 2. The tuner panel.
        val host = PanelHost(
            this, dp(PanelSpec.HEADER_DP), dp(PanelSpec.BUTTONS_DP), hostListener
        )
        OverlayOwner.attach(host, owner)
        val compose = ComposeView(this)
        compose.setContent {
            ScopedTheme {
                TunerPanel(
                    model = model,
                    onChange = { block -> update(block) },
                    onHide = { hideToNearestEdge() },
                    onStop = { stopSelf() },
                    onEdit = { name -> openEditor(name) },
                    onUsageAccess = { openUsageSettings() },
                    onToggleControlsEdit = { editing ->
                        model.controlsEditing = editing
                        applyVisibility()
                    },
                    onToggleZoneEdit = { editing ->
                        model.zoneEditing = editing
                        applyVisibility()
                    },
                    onCaptureScopeSample = { target -> captureScopeSample(target) },
                    onResetCalibration = {
                        ScreenReaderService.resetCalibration(this)
                        toast("Screen reading calibration cleared.")
                        applyVisibility()
                    },
                    onFlipScope = { flipScope() },
                    onCaptureZoom = { top -> captureZoom(top) },
                    onResetZoom = {
                        ScreenReaderService.resetZoom(this)
                        toast("Zoom slider calibration cleared.")
                    },
                    onAlignPreview = { on ->
                        if (model.alignPreview != on) {
                            model.alignPreview = on
                            applyVisibility()
                        }
                    }
                )
            }
        }
        host.addView(
            compose,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val plp = overlayParams(
            panelW, panelH, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )
        plp.gravity = Gravity.TOP or Gravity.START
        plp.title = "Scoped tuner"

        // 3. The notch.
        val notch = NotchView(this, notchListener)
        val nlp = overlayParams(notchW, notchH, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        nlp.gravity = Gravity.TOP or Gravity.START
        nlp.title = "Scoped notch"

        restorePanelPosition()
        dock = c.dock
        plp.y = panelYf.roundToInt()
        plp.x = if (dock == Dock.EXPANDED) panelXf.roundToInt() else offscreenX(dock)
        host.visibility = View.INVISIBLE
        notch.visibility = View.INVISIBLE
        wm.addView(host, plp)
        wm.addView(notch, nlp)
        panelHost = host
        panelLp = plp
        notchView = notch
        notchLp = nlp
        applyGameControls()
        if (dock != Dock.EXPANDED) placeNotch(dock)
    }

    // ---------------------------------------------------------------------------------------
    // Scope button, scope state and Screen reading
    //
    // Two independent features feed one flag, `scoped`, which decides whether the sight shows:
    //  - Scope controls: a button over the game's scope button. In "forward" mode it swallows the
    //    touch and re-sends a tap to the game through the accessibility service, then flips
    //    `scoped`. In "direct touch" mode it never takes a touch at all.
    //  - Screen reading: tells us what the game looks like, and overrides `scoped` with it.
    // ---------------------------------------------------------------------------------------

    private fun controlWindowWanted(): Boolean {
        return model.config.gameControlsEnabled
    }

    /** Screen reading is running and calibrated for the button's current position. */
    private fun readerUsable(): Boolean {
        val c = model.config
        return c.screenReadingEnabled && ScreenReaderStatus.running &&
            ScreenReaderService.isCalibrated(this, c.zoneX, c.zoneY, c.zoneW, c.zoneH)
    }

    /** Direct touch only makes sense (and is only used) while Screen reading can supply the state. */
    private fun directTouch(): Boolean = model.config.directTouch && readerUsable()

    /** When false the sight is always shown; when true it follows [scoped]. */
    private fun scopeGateOn(): Boolean = model.config.gameControlsEnabled || readerUsable()

    private fun publishRegion() {
        val c = model.config
        ScreenReaderStatus.zoneX = c.zoneX
        ScreenReaderStatus.zoneY = c.zoneY
        ScreenReaderStatus.zoneW = c.zoneW
        ScreenReaderStatus.zoneH = c.zoneH
        ScreenReaderStatus.tolerance = c.readerTolerance
        ScreenReaderStatus.intervalMs = c.readerIntervalMs.toLong()
        ScreenReaderStatus.confirmFrames = c.readerConfirmFrames
        ScreenReaderStatus.diagnosticsEnabled = c.readerDiagnosticsEnabled
        if (c.readerDiagnosticsEnabled) {
            if (ScreenReaderStatus.timingDebug.isBlank()) {
                ScreenReaderStatus.timingDebug = "Waiting for screen-reader frames"
            }
        } else {
            ScreenReaderStatus.timingDebug = ""
            ScreenReaderStatus.overlayTimingDebug = ""
        }
        ScreenReaderStatus.zoomEnabled = c.zoomEnabled
    }

    @Suppress("DEPRECATION")
    private fun applyGameControls() {
        if (!::wm.isInitialized || destroyed) return
        publishRegion()
        if (!controlWindowWanted()) {
            model.controlsEditing = false
            removeWindow(scopeControlView)
            scopeControlView = null
            scopeControlLp = null
            applySightGeometry()
            applyVisibility()
            return
        }

        if (scopeControlView == null) {
            val buttonSize = dp(58)
            val button = ScopeControlButton(
                this,
                onTap = { onScopeButtonTap() },
                onLongPress = { flipScope() },
                onMove = { dx, dy -> moveGameControl(dx, dy) }
            )
            button.active = scoped
            // SPLIT_TOUCH lets a second finger reach this window while another finger is already
            // down on the game. The alpha cap matters on Android 12+: a window above another app
            // that is more than 80% opaque makes the system block touches (including our own
            // forwarded tap) from reaching the app underneath, even when it is not touchable.
            val lp = overlayParams(
                buttonSize,
                buttonSize,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
            )
            if (Build.VERSION.SDK_INT >= 31) lp.alpha = 0.79f
            lp.gravity = Gravity.TOP or Gravity.START
            lp.title = "Scoped game scope button"
            placeControl(lp, model.config.controlButtonX, model.config.controlButtonY)
            button.visibility = View.INVISIBLE
            wm.addView(button, lp)
            scopeControlView = button
            scopeControlLp = lp
        }

        applyVisibility()
    }

    private fun placeControl(lp: WindowManager.LayoutParams, x: Float, y: Float) {
        lp.x = (screenW * x).roundToInt() - lp.width / 2
        lp.y = (screenH * y).roundToInt() - lp.height / 2
    }

    private fun moveGameControl(dx: Float, dy: Float) {
        val view = scopeControlView
        val lp = scopeControlLp
        if (view == null || lp == null || screenW <= 0 || screenH <= 0) return
        lp.x = (lp.x + dx.roundToInt()).coerceIn(0, screenW - lp.width)
        lp.y = (lp.y + dy.roundToInt()).coerceIn(0, screenH - lp.height)
        safeUpdate(view, lp)
        val next = model.config.copy(
            controlButtonX = (lp.x + lp.width / 2f) / screenW,
            controlButtonY = (lp.y + lp.height / 2f) / screenH
        )
        model.config = next
        ConfigStore.save(this, next)
        publishRegion()
    }

    /**
     * Decides, in one place, whether the control window is on screen and whether it takes touches.
     * It takes touches only when it is a forwarding button (or being moved), and never while it is
     * in the middle of forwarding, so the forwarded tap lands on the game and not on this window.
     */
    private fun applyControlWindow() {
        val view = scopeControlView ?: return
        val lp = scopeControlLp ?: return
        val c = model.config
        val editing = model.controlsEditing
        val visible = gameForeground && !capturing &&
            (editing || (c.gameControlsEnabled && !directTouch()))
        val touchable = visible && (editing || !forwarding)
        val flags = if (touchable) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (flags != lp.flags) {
            lp.flags = flags
            safeUpdate(view, lp)
        }
        view.editMode = editing
        view.active = scoped
        val visibility = if (visible) View.VISIBLE else View.INVISIBLE
        if (view.visibility != visibility) view.visibility = visibility
    }

    private fun setScoped(value: Boolean) {
        if (scoped == value) return
        scoped = value
        OverlayStatus.scopeControlActive = value
        applyVisibility()
    }

    /** Manual resync, for when Scoped's idea of the state and the game's have drifted apart. */
    private fun flipScope() {
        settleUntil = SystemClock.uptimeMillis() + SETTLE_MS
        setScoped(!scoped)
        toast(if (scoped) "Sight state set to: scoped" else "Sight state set to: not scoped")
    }

    /** Debounced result from Screen reading (already on the main thread). */
    private fun onReading(reading: ScopeReading, decisionAtNanos: Long) {
        val reportTiming = ScreenReaderStatus.diagnosticsEnabled && decisionAtNanos > 0L
        if (!ready || destroyed) {
            if (reportTiming) reportReadingTiming(decisionAtNanos, "overlay unavailable")
            return
        }
        if (!readerUsable()) {
            if (reportTiming) reportReadingTiming(decisionAtNanos, "reader not usable")
            return
        }
        if (forwarding) {
            if (reportTiming) reportReadingTiming(decisionAtNanos, "waiting for forwarded tap")
            return
        }
        if (SystemClock.uptimeMillis() < settleUntil) {
            if (reportTiming) reportReadingTiming(decisionAtNanos, "manual settle window")
            return
        }
        // Anything that is not clearly "scoped" (including menus and loading screens) hides the sight.
        val wasScoped = scoped
        setScoped(reading == ScopeReading.SCOPED)
        if (reportTiming) {
            val reason = if (wasScoped == scoped) {
                "already in ${if (scoped) "scoped" else "unscoped"} state"
            } else {
                "sight visibility updated"
            }
            reportReadingTiming(decisionAtNanos, reason)
        }
    }

    private fun reportReadingTiming(decisionAtNanos: Long, reason: String) {
        val elapsedMs =
            ((SystemClock.elapsedRealtimeNanos() - decisionAtNanos) / 1_000_000L)
                .coerceAtLeast(0L)
        ScreenReaderStatus.overlayTimingDebug =
            "Decision to overlay: ${elapsedMs}ms · $reason"
    }

    // --- Forward mode ---

    private fun onScopeButtonTap() {
        val c = model.config
        if (forwarding || capturing || model.controlsEditing) return
        if (!c.gameControlsEnabled || directTouch()) return
        if (!GameInputAccessibilityService.connected()) {
            toast("Enable Scoped game controls in Android Accessibility settings.")
            try {
                startActivity(Perms.accessibilitySettings())
            } catch (ignored: Exception) {
            }
            return
        }
        val taps = if (scoped) c.unscopeTaps.coerceIn(1, 2) else 1
        forwarding = true
        // Let the window stop taking touches first, so the tap goes to the game beneath it.
        applyControlWindow()
        main.postDelayed({ sendForwardedTap(0, taps, 0) }, TAP_START_DELAY_MS)
    }

    private fun sendForwardedTap(index: Int, taps: Int, attempt: Int) {
        if (destroyed) return
        val lp = scopeControlLp
        if (lp == null) {
            finishForward(false)
            return
        }
        val x = lp.x + lp.width / 2f
        val y = lp.y + lp.height / 2f

        fun retryOrFail() {
            if (attempt + 1 < TAP_ATTEMPTS) {
                main.postDelayed({ sendForwardedTap(index, taps, attempt + 1) }, TAP_RETRY_MS)
            } else {
                finishForward(false)
            }
        }

        val queued = GameInputAccessibilityService.tap(x, y) { completed ->
            main.post {
                if (destroyed) return@post
                if (!completed) tapFailure = "cancelled by Android"
                when {
                    completed && index + 1 < taps ->
                        main.postDelayed({ sendForwardedTap(index + 1, taps, 0) }, 220)
                    completed -> finishForward(true)
                    else -> retryOrFail()
                }
            }
        }
        if (!queued) {
            tapFailure = "not accepted by Android"
            retryOrFail()
        }
    }

    private fun finishForward(success: Boolean) {
        forwarding = false
        if (success) {
            settleUntil = SystemClock.uptimeMillis() + SETTLE_MS
            setScoped(!scoped)
        } else {
            toast(
                "Tap failed ($tapFailure) at ${scopeControlLp?.let { it.x + it.width / 2 }}," +
                    "${scopeControlLp?.let { it.y + it.height / 2 }}."
            )
        }
        applyControlWindow()
        applyVisibility()
    }

    // --- Calibration ---

    private fun captureScopeSample(target: Boolean) {
        if (!model.config.screenReadingEnabled || !ScreenReaderStatus.running) {
            toast("Turn on Screen reading (Beta) in the Scoped app first.")
            return
        }
        if (model.controlsEditing || model.zoneEditing) {
            toast("Turn off the editing switches first.")
            return
        }
        if (capturing) return
        capturing = true
        // Hides the tuner and the ring so they are not in the frames being learned from.
        applyVisibility()
        toast(
            (if (target) "Capturing SCOPED" else "Capturing NOT scoped") +
                ". Keep the game in that state and look around for 2 seconds."
        )
        main.postDelayed(captureTimeout, 12000)
        main.postDelayed({
            if (capturing && !destroyed) ScreenReaderService.recordSample(this, target)
        }, 150)
    }

    // --- Dynamic zoom (Beta) ---

    private fun zoomHeadroom(): Float =
        if (model.config.zoomEnabled) model.config.zoomStrength.coerceAtLeast(1f) else 1f

    private fun onZoom(value: Float) {
        if (!ready || destroyed || !model.config.zoomEnabled) return
        zoomValue = value.coerceIn(0f, 1f)
        recomputeZoom()
    }

    /** Slider 50% = normal size; 100% = strength x bigger; 0% = strength x smaller. Exponential. */
    private fun recomputeZoom() {
        val c = model.config
        zoomTarget = if (c.zoomEnabled) {
            Math.pow(c.zoomStrength.coerceAtLeast(1f).toDouble(), ((zoomValue - 0.5f) * 2f).toDouble())
                .toFloat()
        } else {
            1f
        }
        main.removeCallbacks(zoomTick)
        main.post(zoomTick)
    }

    private fun captureZoom(top: Boolean) {
        if (!model.config.screenReadingEnabled || !ScreenReaderStatus.running) {
            toast("Turn on Screen reading (Beta) in the Scoped app first.")
            return
        }
        if (capturing) return
        capturing = true
        applyVisibility()
        toast("Capturing zoom slider (" + (if (top) "TOP" else "BOTTOM") + "). Keep the camera still.")
        main.postDelayed(captureTimeout, 12000)
        main.postDelayed({
            if (capturing && !destroyed) ScreenReaderService.recordZoom(this, top)
        }, 150)
    }

    private fun finishCapture() {
        main.removeCallbacks(captureTimeout)
        if (!capturing || destroyed) return
        capturing = false
        applyVisibility()
    }

    private fun panelCoversRegion(): Boolean {
        val lp = panelLp ?: return false
        if (dock != Dock.EXPANDED || panelHost?.visibility != View.VISIBLE) return false
        val c = model.config
        val left = screenW * (c.zoneX - c.zoneW / 2f)
        val right = screenW * (c.zoneX + c.zoneW / 2f)
        val top = screenH * (c.zoneY - c.zoneH / 2f)
        val bottom = screenH * (c.zoneY + c.zoneH / 2f)
        return right > lp.x && left < lp.x + panelW && bottom > lp.y && top < lp.y + panelH
    }

    // --- Reading zone box ---

    @Suppress("DEPRECATION")
    private fun applyZoneWindow() {
        if (!::wm.isInitialized || destroyed) return
        if (!model.config.screenReadingEnabled) model.zoneEditing = false
        val wanted = model.zoneEditing && gameForeground && !capturing
        if (!wanted) {
            if (zoneView != null) {
                removeWindow(zoneView)
                zoneView = null
                zoneLp = null
            }
            return
        }
        if (zoneView != null) return
        val view = ZoneView(
            this,
            onMove = { dx, dy -> moveZone(dx, dy) },
            onResize = { dx, dy -> resizeZone(dx, dy) }
        )
        val c = model.config
        val width = (screenW * c.zoneW).roundToInt().coerceAtLeast(dp(24))
        val height = (screenH * c.zoneH).roundToInt().coerceAtLeast(dp(24))
        val lp = overlayParams(
            width,
            height,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
        )
        if (Build.VERSION.SDK_INT >= 31) lp.alpha = 0.79f
        lp.gravity = Gravity.TOP or Gravity.START
        lp.title = "Scoped reading zone"
        lp.x = (screenW * c.zoneX - width / 2f).roundToInt().coerceIn(0, (screenW - width).coerceAtLeast(0))
        lp.y = (screenH * c.zoneY - height / 2f).roundToInt().coerceIn(0, (screenH - height).coerceAtLeast(0))
        wm.addView(view, lp)
        zoneView = view
        zoneLp = lp
    }

    private fun moveZone(dx: Float, dy: Float) {
        val view = zoneView ?: return
        val lp = zoneLp ?: return
        lp.x = (lp.x + dx.roundToInt()).coerceIn(0, (screenW - lp.width).coerceAtLeast(0))
        lp.y = (lp.y + dy.roundToInt()).coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        safeUpdate(view, lp)
        saveZone(lp)
    }

    private fun resizeZone(dx: Float, dy: Float) {
        val view = zoneView ?: return
        val lp = zoneLp ?: return
        lp.width = (lp.width + dx.roundToInt()).coerceIn(dp(24), (screenW - lp.x).coerceAtLeast(dp(24)))
        lp.height = (lp.height + dy.roundToInt()).coerceIn(dp(24), (screenH - lp.y).coerceAtLeast(dp(24)))
        safeUpdate(view, lp)
        saveZone(lp)
    }

    private fun saveZone(lp: WindowManager.LayoutParams) {
        if (screenW <= 0 || screenH <= 0) return
        val next = model.config.copy(
            zoneX = (lp.x + lp.width / 2f) / screenW,
            zoneY = (lp.y + lp.height / 2f) / screenH,
            zoneW = lp.width.toFloat() / screenW,
            zoneH = lp.height.toFloat() / screenH
        )
        model.config = next
        ConfigStore.save(this, next)
        publishRegion()
    }

    /** Screen reading holds still while its sampled area is being edited or is hidden behind the tuner. */
    private fun updateReaderPause() {
        ScreenReaderStatus.paused =
            model.controlsEditing || model.zoneEditing || panelCoversRegion()
    }

    private fun removeWindow(view: View?) {
        if (view == null) return
        try {
            wm.removeView(view)
        } catch (ignored: Exception) {
        }
    }

    private fun safeUpdate(view: View, lp: WindowManager.LayoutParams) {
        if (destroyed) return
        try {
            wm.updateViewLayout(view, lp)
        } catch (ignored: Exception) {
        }
    }

    private fun setWindowActive(view: View?, lp: WindowManager.LayoutParams?, on: Boolean) {
        if (view == null || lp == null) return
        val flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (flags != lp.flags) {
            lp.flags = flags
            safeUpdate(view, lp)
        }
        val visibility = if (on) View.VISIBLE else View.INVISIBLE
        if (view.visibility != visibility) view.visibility = visibility
    }

    /** One place decides what is on screen, from the dock state, scope state and game-in-front check. */
    private fun applyVisibility() {
        if (!ready || destroyed) return
        val show = gameForeground
        val c = model.config
        val previewing = model.alignPreview && dock == Dock.EXPANDED
        val scopeActive = previewing || !scopeGateOn() || scoped
        sightView?.visibility =
            if (show && c.sightVisible && hasSight && scopeActive) View.VISIBLE else View.INVISIBLE
        setWindowActive(panelHost, panelLp, show && !capturing && (dock == Dock.EXPANDED || animating))
        setWindowActive(
            notchView, notchLp, show && !capturing && dock != Dock.EXPANDED && !animating
        )
        applyControlWindow()
        applyZoneWindow()
        updateReaderPause()
    }

    private fun relayout() {
        if (!ready || destroyed) return
        readScreen()
        applySightGeometry()
        applyGameControls()
        restorePanelPosition()
        panelLp?.let { lp ->
            lp.width = panelW
            lp.height = panelH
            lp.y = panelYf.roundToInt()
            lp.x = if (dock == Dock.EXPANDED) panelXf.roundToInt() else offscreenX(dock)
            panelHost?.let { safeUpdate(it, lp) }
        }
        notchLp?.let { lp ->
            lp.width = notchW
            lp.height = notchH
        }
        if (dock != Dock.EXPANDED) placeNotch(dock)
        scopeControlLp?.let { lp ->
            placeControl(lp, model.config.controlButtonX, model.config.controlButtonY)
            scopeControlView?.let { safeUpdate(it, lp) }
        }
        applyVisibility()
    }

    // ---------------------------------------------------------------------------------------
    // Settings changes
    // ---------------------------------------------------------------------------------------

    private fun update(block: (OverlayConfig) -> OverlayConfig) {
        if (!ready) return
        val old = model.config
        val requested = block(old)
        val new = if (requested.activeSight != old.activeSight) {
            val aspectRatio = model.sights.firstOrNull { it.name == requested.activeSight }
                ?.frameAspectRatio ?: 1f
            requested.copy(size = if (aspectRatio > 1f) 1f else requested.size)
        } else {
            requested
        }
        if (new == old) return
        model.config = new
        ConfigStore.save(this, new)
        if (new.activeSight != old.activeSight) loadActiveSight()
        if (new.size != old.size || new.offsetX != old.offsetX || new.offsetY != old.offsetY ||
            new.zoomEnabled != old.zoomEnabled || new.zoomStrength != old.zoomStrength
        ) {
            applySightGeometry()
        }
        if (new.zoomEnabled != old.zoomEnabled || new.zoomStrength != old.zoomStrength) {
            recomputeZoom()
        }
        if (new.opacity != old.opacity) sightView?.alpha = new.opacity
        if (new.gameControlsEnabled != old.gameControlsEnabled ||
            new.screenReadingEnabled != old.screenReadingEnabled ||
            new.controlButtonX != old.controlButtonX ||
            new.controlButtonY != old.controlButtonY
        ) {
            applyGameControls()
        }
        if (new.zoomEnabled != old.zoomEnabled ||
            new.zoneX != old.zoneX || new.zoneY != old.zoneY ||
            new.zoneW != old.zoneW || new.zoneH != old.zoneH ||
            new.readerTolerance != old.readerTolerance ||
            new.readerIntervalMs != old.readerIntervalMs ||
            new.readerConfirmFrames != old.readerConfirmFrames ||
            new.readerDiagnosticsEnabled != old.readerDiagnosticsEnabled
        ) {
            publishRegion()
        }
        if (new.autoHide != old.autoHide || new.gamePackage != old.gamePackage) scheduleWatcher()
        applyVisibility()
    }

    private fun applySightGeometry() {
        val view = sightView ?: return
        val lp = sightLp ?: return
        val size = sightSizePx()
        view.headroom = zoomHeadroom()
        lp.width = size.first
        lp.height = size.second
        lp.x = model.config.offsetX
        lp.y = model.config.offsetY
        safeUpdate(view, lp)
    }

    private fun persistDock() {
        if (screenW <= 0 || screenH <= 0) return
        val c = model.config
        val next = c.copy(
            dock = dock,
            panelXFrac = panelXf / screenW,
            panelYFrac = panelYf / screenH
        )
        if (next != c) {
            model.config = next
            ConfigStore.save(this, next)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Sight and library loading
    // ---------------------------------------------------------------------------------------

    private fun runIo(task: () -> Unit) {
        try {
            io.execute(task)
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun loadActiveSight() {
        val name = model.config.activeSight
        runIo {
            val project = try {
                if (name.isBlank()) null
                else ProjectStore.load(ProjectStore.directory(filesDir), name)
            } catch (ignored: Exception) {
                null
            }
            main.post {
                if (!destroyed) {
                    hasSight = project != null
                    sightFrameAspectRatio = project?.frameAspectRatio ?: 1f
                    sightView?.setSight(
                        project?.image,
                        project?.marks ?: emptyList(),
                        sightFrameAspectRatio
                    )
                    applySightGeometry()
                    applyVisibility()
                }
            }
        }
    }

    private fun loadLibrary() {
        runIo {
            val projects = try {
                ProjectStore.loadAll(ProjectStore.directory(filesDir))
            } catch (ignored: Exception) {
                emptyList()
            }
            val entries = projects.map {
                SightEntry(
                    it.name,
                    renderSightBitmap(it.image, it.marks, 160, it.frameAspectRatio).asImageBitmap(),
                    it.frameAspectRatio
                )
            }
            main.post {
                if (!destroyed) {
                    model.sights = entries
                    val current = model.config.activeSight
                    if (entries.isNotEmpty() && entries.none { it.name == current }) {
                        update { it.copy(activeSight = entries.first().name) }
                    } else {
                        loadActiveSight()
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // "Only show in game"
    // ---------------------------------------------------------------------------------------

    private val poll = object : Runnable {
        override fun run() {
            evaluateForeground()
            main.postDelayed(this, 1500)
        }
    }

    private fun scheduleWatcher() {
        main.removeCallbacks(poll)
        model.hasUsageAccess = Perms.hasUsageAccess(this)
        if (model.config.autoHide) {
            main.post(poll)
        } else {
            gameForeground = true
            applyVisibility()
        }
    }

    private fun evaluateForeground() {
        val c = model.config
        if (!model.hasUsageAccess) model.hasUsageAccess = Perms.hasUsageAccess(this)
        var show = true
        if (c.gamePackage.isNotBlank() && model.hasUsageAccess) {
            if (watcher == null) watcher = ForegroundWatcher(this)
            val front = try {
                watcher?.current()
            } catch (ignored: Exception) {
                null
            }
            show = front == null || front == c.gamePackage || front == packageName
        }
        if (show != gameForeground) {
            gameForeground = show
            applyVisibility()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Docking: drag the panel to an edge and it tucks away, leaving a notch to recall it.
    // ---------------------------------------------------------------------------------------

    private fun animateX(from: Int, to: Int, onEnd: () -> Unit) {
        val host = panelHost ?: return
        val lp = panelLp ?: return
        animator?.cancel()
        animating = true
        val a = ValueAnimator.ofInt(from, to)
        a.duration = 200
        a.interpolator = DecelerateInterpolator(1.6f)
        a.addUpdateListener {
            lp.x = it.animatedValue as Int
            safeUpdate(host, lp)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (cancelled) return
                animating = false
                onEnd()
                applyVisibility()
            }
        })
        animator = a
        a.start()
    }

    private fun dockTo(side: Int) {
        val lp = panelLp ?: return
        dock = side
        persistDock()
        placeNotch(side)
        model.panelOnRight = side == Dock.RIGHT
        animateX(lp.x, offscreenX(side)) {
            notchView?.let {
                it.animate().cancel()
                it.alpha = 0f
                it.animate().alpha(0.55f).setStartDelay(0).setDuration(220).start()
            }
        }
        applyVisibility()
    }

    private fun expand() {
        val lp = panelLp ?: return
        if (dock == Dock.EXPANDED) {
            applyVisibility()
            return
        }
        val from = dock
        val noteY = notchLp?.y ?: lp.y
        panelYf = (noteY + notchH / 2f - panelH / 2f)
            .coerceIn(0f, (screenH - panelH).coerceAtLeast(0).toFloat())
        val margin = dp(10)
        panelXf = if (from == Dock.LEFT) margin.toFloat() else (screenW - panelW - margin).toFloat()
        lp.y = panelYf.roundToInt()
        lp.x = offscreenX(from)
        dock = Dock.EXPANDED
        model.panelOnRight = from == Dock.RIGHT
        persistDock()
        animateX(lp.x, panelXf.roundToInt()) {}
        applyVisibility()
    }

    private fun hideToNearestEdge() {
        val side = if (panelXf + panelW / 2f < screenW / 2f) Dock.LEFT else Dock.RIGHT
        dockTo(side)
    }

    private val hostListener = object : PanelHost.Listener {
        override fun onDrag(dx: Float, dy: Float) {
            val lp = panelLp ?: return
            val host = panelHost ?: return
            animator?.cancel()
            animating = false
            val slack = panelW * 0.5f
            panelXf = (panelXf + dx).coerceIn(-slack, screenW - panelW + slack)
            panelYf = (panelYf + dy).coerceIn(0f, (screenH - panelH).coerceAtLeast(0).toFloat())
            lp.x = panelXf.roundToInt()
            lp.y = panelYf.roundToInt()
            safeUpdate(host, lp)
            model.panelOnRight = panelXf + panelW / 2f > screenW / 2f
            updateReaderPause()
        }

        override fun onRelease(vx: Float, vy: Float) {
            val lp = panelLp ?: return
            val fling = dp(650).toFloat()
            val hangLeft = -panelXf
            val hangRight = panelXf + panelW - screenW
            val side = when {
                vx <= -fling -> Dock.LEFT
                vx >= fling -> Dock.RIGHT
                hangLeft > panelW * 0.2f -> Dock.LEFT
                hangRight > panelW * 0.2f -> Dock.RIGHT
                else -> Dock.EXPANDED
            }
            if (side == Dock.EXPANDED) {
                clampPanel()
                persistDock()
                animateX(lp.x, panelXf.roundToInt()) {}
            } else {
                dockTo(side)
            }
        }
    }

    private val notchListener = object : NotchView.Listener {
        override fun onTap() = expand()

        override fun onPull() = expand()

        override fun onDragY(dy: Float) {
            val lp = notchLp ?: return
            val view = notchView ?: return
            lp.y = (lp.y + dy).roundToInt().coerceIn(0, (screenH - notchH).coerceAtLeast(0))
            safeUpdate(view, lp)
            panelYf = (lp.y + notchH / 2f - panelH / 2f)
                .coerceIn(0f, (screenH - panelH).coerceAtLeast(0).toFloat())
            persistDock()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Misc
    // ---------------------------------------------------------------------------------------

    private fun openEditor(name: String) {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            .putExtra(MainActivity.EXTRA_EDIT_SIGHT, name)
        try {
            startActivity(intent)
        } catch (ignored: Exception) {
            toast("Open Scoped to edit this sight.")
        }
    }

    private fun openUsageSettings() {
        try {
            startActivity(Perms.usageAccessSettings())
        } catch (ignored: Exception) {
            toast("Open Settings > Apps > Special access > Usage access.")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }
}
