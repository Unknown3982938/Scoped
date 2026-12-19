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
import kotlin.math.pow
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
    private var zoomControlView: ScopeZoomControl? = null
    private var zoomControlLp: WindowManager.LayoutParams? = null

    /** Resting x/y of the expanded panel, in pixels. */
    private var panelXf = 0f
    private var panelYf = 0f
    private var dock = Dock.EXPANDED
    private var animating = false
    private var animator: ValueAnimator? = null

    private var hasSight = false
    private var sightFrameAspectRatio = 1f
    private var gameForeground = true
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
        OverlayStatus.running = true
        loadLibrary()
        scheduleWatcher()
        applyVisibility()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ready) return START_NOT_STICKY
        when (intent?.action) {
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
        main.removeCallbacksAndMessages(null)
        animator?.cancel()
        removeWindow(sightView)
        removeWindow(panelHost)
        removeWindow(notchView)
        removeWindow(scopeControlView)
        removeWindow(zoomControlView)
        sightView = null
        panelHost = null
        notchView = null
        scopeControlView = null
        zoomControlView = null
        if (ownerStarted) owner.stop()
        io.shutdownNow()
        OverlayStatus.scopeControlActive = false
        OverlayStatus.scopeZoomProgress = 0f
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
        val zoomFactor = if (model.config.gameControlsEnabled) {
            2f.pow(OverlayStatus.scopeZoomProgress)
        } else 1f
        val height = (min(screenW / sightFrameAspectRatio, screenH.toFloat()) *
            model.config.size * zoomFactor).roundToInt().coerceAtLeast(dp(24))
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
                        scopeControlView?.editMode = editing
                        zoomControlView?.editMode = editing
                        scopeControlView?.invalidate()
                        zoomControlView?.invalidate()
                        applyVisibility()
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

    private fun applyGameControls() {
        if (!::wm.isInitialized || destroyed) return
        if (!model.config.gameControlsEnabled) {
            model.controlsEditing = false
            removeWindow(scopeControlView)
            removeWindow(zoomControlView)
            scopeControlView = null
            scopeControlLp = null
            zoomControlView = null
            zoomControlLp = null
            OverlayStatus.scopeControlActive = false
            OverlayStatus.scopeZoomProgress = 0f
            applySightGeometry()
            return
        }

        if (scopeControlView == null) {
            val buttonSize = dp(58)
            val button = ScopeControlButton(
                this,
                onTap = { dispatchScopeButton() },
                onMove = { dx, dy -> moveGameControl(true, dx, dy) }
            )
            button.editMode = model.controlsEditing
            button.active = OverlayStatus.scopeControlActive
            val lp = overlayParams(
                buttonSize,
                buttonSize,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            )
            lp.gravity = Gravity.TOP or Gravity.START
            lp.title = "Scoped game scope button"
            placeControl(lp, model.config.controlButtonX, model.config.controlButtonY)
            wm.addView(button, lp)
            scopeControlView = button
            scopeControlLp = lp
        }

        if (zoomControlView == null) {
            val width = dp(44)
            val height = dp(120)
            val slider = ScopeZoomControl(
                this,
                onMove = { dx, dy -> moveGameControl(false, dx, dy) },
                onSet = { x1, y1, x2, y2, progress ->
                    OverlayStatus.scopeZoomProgress = progress
                    zoomControlView?.progress = progress
                    applySightGeometry()
                    dispatchGameDrag(x1, y1, x2, y2)
                }
            )
            slider.editMode = model.controlsEditing
            slider.progress = OverlayStatus.scopeZoomProgress
            val lp = overlayParams(
                width,
                height,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            )
            lp.gravity = Gravity.TOP or Gravity.START
            lp.title = "Scoped game zoom slider"
            placeControl(lp, model.config.controlSliderX, model.config.controlSliderY)
            wm.addView(slider, lp)
            zoomControlView = slider
            zoomControlLp = lp
        }
        applyVisibility()
    }

    private fun placeControl(lp: WindowManager.LayoutParams, x: Float, y: Float) {
        lp.x = (screenW * x).roundToInt() - lp.width / 2
        lp.y = (screenH * y).roundToInt() - lp.height / 2
    }

    private fun moveGameControl(button: Boolean, dx: Float, dy: Float) {
        val view = if (button) scopeControlView else zoomControlView
        val lp = if (button) scopeControlLp else zoomControlLp
        if (view == null || lp == null || screenW <= 0 || screenH <= 0) return
        lp.x = (lp.x + dx.roundToInt()).coerceIn(0, screenW - lp.width)
        lp.y = (lp.y + dy.roundToInt()).coerceIn(0, screenH - lp.height)
        safeUpdate(view, lp)
        val config = model.config
        val next = if (button) {
            config.copy(
                controlButtonX = (lp.x + lp.width / 2f) / screenW,
                controlButtonY = (lp.y + lp.height / 2f) / screenH
            )
        } else {
            config.copy(
                controlSliderX = (lp.x + lp.width / 2f) / screenW,
                controlSliderY = (lp.y + lp.height / 2f) / screenH
            )
        }
        model.config = next
        ConfigStore.save(this, next)
    }

    private fun setGameControlsTouchable(touchable: Boolean) {
        listOf(
            scopeControlView to scopeControlLp,
            zoomControlView to zoomControlLp
        ).forEach { (view, lp) ->
            if (view == null || lp == null) return@forEach
            val flags = if (touchable) {
                lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            } else {
                lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            if (flags != lp.flags) {
                lp.flags = flags
                safeUpdate(view, lp)
            }
        }
    }

    private fun dispatchScopeButton() {
        if (!GameInputAccessibilityService.connected()) {
            toast("Enable Scoped game controls in Android Accessibility settings.")
            startActivity(Perms.accessibilitySettings())
            return
        }
        val lp = scopeControlLp ?: return
        val x = lp.x + lp.width / 2f
        val y = lp.y + lp.height / 2f
        setGameControlsTouchable(false)
        main.postDelayed({
            val accepted = GameInputAccessibilityService.tap(x, y) { completed ->
                main.post {
                    if (destroyed) return@post
                    if (completed) {
                        OverlayStatus.scopeControlActive = !OverlayStatus.scopeControlActive
                        scopeControlView?.active = OverlayStatus.scopeControlActive
                        applyVisibility()
                    } else {
                        toast("Android cancelled the scope-button gesture.")
                    }
                    setGameControlsTouchable(true)
                }
            }
            if (!accepted) {
                toast("Android did not accept the scope-button gesture.")
                setGameControlsTouchable(true)
            }
        }, 40)
    }

    private fun dispatchGameDrag(x1: Float, y1: Float, x2: Float, y2: Float) {
        if (!GameInputAccessibilityService.connected()) {
            toast("Enable Scoped game controls in Android Accessibility settings.")
            startActivity(Perms.accessibilitySettings())
            return
        }
        setGameControlsTouchable(false)
        main.postDelayed({
            val accepted = GameInputAccessibilityService.drag(x1, y1, x2, y2, 220) { completed ->
                main.post {
                    if (destroyed) return@post
                    if (!completed) toast("Android cancelled the zoom-slider gesture.")
                    setGameControlsTouchable(true)
                }
            }
            if (!accepted) {
                toast("Android did not accept the zoom-slider gesture.")
                setGameControlsTouchable(true)
            }
        }, 40)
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

    /** One place decides what is on screen, from the dock state and the game-in-front check. */
    private fun applyVisibility() {
        if (!ready || destroyed) return
        val show = gameForeground
        val c = model.config
        val scopeActive = !c.gameControlsEnabled || OverlayStatus.scopeControlActive
        sightView?.visibility =
            if (show && c.sightVisible && hasSight && scopeActive) View.VISIBLE else View.INVISIBLE
        setWindowActive(panelHost, panelLp, show && (dock == Dock.EXPANDED || animating))
        setWindowActive(notchView, notchLp, show && dock != Dock.EXPANDED && !animating)
        val controlsVisible = show && c.gameControlsEnabled
        setWindowActive(scopeControlView, scopeControlLp, controlsVisible)
        setWindowActive(zoomControlView, zoomControlLp, controlsVisible)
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
        zoomControlLp?.let { lp ->
            placeControl(lp, model.config.controlSliderX, model.config.controlSliderY)
            zoomControlView?.let { safeUpdate(it, lp) }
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
        if (new.size != old.size || new.offsetX != old.offsetX || new.offsetY != old.offsetY) {
            applySightGeometry()
        }
        if (new.opacity != old.opacity) sightView?.alpha = new.opacity
        if (new.gameControlsEnabled != old.gameControlsEnabled ||
            new.controlButtonX != old.controlButtonX ||
            new.controlButtonY != old.controlButtonY ||
            new.controlSliderX != old.controlSliderX ||
            new.controlSliderY != old.controlSliderY
        ) {
            applyGameControls()
        }
        if (new.autoHide != old.autoHide || new.gamePackage != old.gamePackage) scheduleWatcher()
        applyVisibility()
    }

    private fun applySightGeometry() {
        val view = sightView ?: return
        val lp = sightLp ?: return
        val size = sightSizePx()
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
