package com.scoped.app

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.scoped.app.overlay.CalibrationBackup
import com.scoped.app.overlay.ConfigStore
import com.scoped.app.overlay.GameFinder
import com.scoped.app.overlay.OverlayConfig
import com.scoped.app.overlay.OverlayService
import com.scoped.app.overlay.OverlayStatus
import com.scoped.app.overlay.Perms
import com.scoped.app.overlay.ScreenReaderService
import com.scoped.app.overlay.ScreenReaderStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    companion object {
        /** Intent extra: open the editor for the sight with this name. */
        const val EXTRA_EDIT_SIGHT = "com.scoped.app.EDIT_SIGHT"
    }

    private val resumeTick = mutableIntStateOf(0)
    private val pendingEdit = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        pendingEdit.value = intent?.getStringExtra(EXTRA_EDIT_SIGHT)
        setContent {
            ScopedTheme {
                ScopedApp(resumeTick.intValue, pendingEdit)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingEdit.value = intent.getStringExtra(EXTRA_EDIT_SIGHT)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue = resumeTick.intValue + 1
    }
}

@Composable
internal fun ScopedApp(resumeTick: Int, pendingEdit: MutableState<String?>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val directory = remember { ProjectStore.directory(context.filesDir) }

    var library by remember { mutableStateOf(emptyList<LibraryItem>()) }
    var config by remember { mutableStateOf(ConfigStore.load(context)) }
    var editing by remember { mutableStateOf<SightProject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var permissionTick by remember { mutableIntStateOf(0) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    /** Reads the saved config fresh, applies [block], saves, and tells a running overlay. */
    fun edit(block: (OverlayConfig) -> OverlayConfig) {
        val next = block(ConfigStore.load(context))
        ConfigStore.save(context, next)
        config = next
        OverlayService.reload(context)
    }

    suspend fun reloadLibrary() {
        library = withContext(Dispatchers.IO) {
            ProjectStore.loadAll(directory).map {
                LibraryItem(
                    it,
                    renderSightBitmap(it.image, it.marks, 320, it.frameAspectRatio).asImageBitmap()
                )
            }
        }
        loaded = true
    }

    // First run: add the example sights and pick the game if it is installed.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            if (!ConfigStore.isSeeded(context)) {
                Samples.all().reversed().forEach {
                    ProjectStore.save(directory, it)
                    Thread.sleep(20)
                }
                ConfigStore.markSeeded(context)
            }
        }
        reloadLibrary()
        val current = ConfigStore.load(context)
        if (current.gamePackage.isBlank()) {
            val detected = withContext(Dispatchers.IO) { GameFinder.detectWarThunder(context) }
            if (detected != null) edit { it.copy(gamePackage = detected.packageName) }
        }
        val first = library.firstOrNull()
        if (first != null && library.none { it.project.name == ConfigStore.load(context).activeSight }) {
            edit { it.copy(activeSight = first.project.name) }
        }
    }

    // Coming back from a settings screen (or the game): refresh permissions and settings.
    LaunchedEffect(resumeTick) {
        config = ConfigStore.load(context)
        if (loaded) reloadLibrary()
        OverlayService.reload(context)
    }

    // The tuner's "Edit in Scoped" button.
    val pending = pendingEdit.value
    LaunchedEffect(pending, loaded) {
        if (pending != null && loaded) {
            library.firstOrNull { it.project.name == pending }?.let { editing = it.project }
            pendingEdit.value = null
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionTick++ }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            try {
                ScreenReaderService.start(context, result.resultCode, data)
                edit { it.copy(screenReadingEnabled = true) }
            } catch (e: SecurityException) {
                toast("Screen-reading permission was rejected: ${e.message}")
            } catch (e: IllegalStateException) {
                toast("Could not start screen reading: ${e.message}")
            }
        } else {
            edit { it.copy(screenReadingEnabled = false) }
        }
        permissionTick++
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(CalibrationBackup.export(context).toByteArray(Charsets.UTF_8))
                }
                toast("Calibration saved.")
            } catch (e: Exception) {
                toast("Could not save: ${e.message}")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: ""
                toast(CalibrationBackup.import(context, text))
                config = ConfigStore.load(context)
                OverlayService.reload(context)
                permissionTick++
            } catch (e: Exception) {
                toast("Could not load: ${e.message}")
            }
        }
    }

    val perms = remember(resumeTick, permissionTick, ScreenReaderStatus.running) {
        PermState(
            overlay = Perms.canOverlay(context),
            notifications = Perms.notificationsGranted(context),
            usage = Perms.hasUsageAccess(context),
            gameInput = Perms.gameInputEnabled(context),
            scopeReaderCalibrated = ScreenReaderService.isCalibrated(context),
            screenReaderRunning = ScreenReaderStatus.running
        )
    }
    val gameLabel = remember(config.gamePackage, resumeTick) {
        GameFinder.labelFor(context, config.gamePackage)
    }

    fun startOverlay(): Boolean {
        if (!Perms.canOverlay(context)) {
            toast("Allow display over other apps first.")
            return false
        }
        return try {
            OverlayService.start(context)
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Could not start the overlay: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    val editingProject = editing
    if (editingProject != null) {
        EditorScreen(
            project = editingProject,
            onSave = { project ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { ProjectStore.save(directory, project) }
                        reloadLibrary()
                        val current = ConfigStore.load(context)
                        if (current.activeSight == project.name && project.frameAspectRatio > 1f) {
                            edit { it.copy(size = 1f) }
                        } else {
                            OverlayService.reload(context)
                        }
                    } catch (e: Exception) {
                        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onUse = { project ->
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { ProjectStore.save(directory, project) }
                        reloadLibrary()
                        edit {
                            it.copy(
                                activeSight = project.name,
                                size = if (project.frameAspectRatio > 1f) 1f else it.size
                            )
                        }
                        toast("\u201C${project.name}\u201D is now your active sight")
                    } catch (e: Exception) {
                        Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onExit = { editing = null }
        )
    } else {
        HomeScreen(
            library = library,
            config = config,
            perms = perms,
            gameLabel = gameLabel,
            callbacks = HomeCallbacks(
                onCreate = { name -> editing = SightProject(name) },
                onEdit = { editing = it },
                onDelete = { name ->
                    scope.launch {
                        withContext(Dispatchers.IO) { ProjectStore.delete(directory, name) }
                        reloadLibrary()
                        if (ConfigStore.load(context).activeSight == name) {
                            val next = library.firstOrNull()?.project?.name ?: ""
                            edit { it.copy(activeSight = next) }
                        } else {
                            OverlayService.reload(context)
                        }
                    }
                },
                onUse = { name ->
                    val aspectRatio = library.firstOrNull { it.project.name == name }
                        ?.project?.frameAspectRatio ?: 1f
                    edit {
                        it.copy(
                            activeSight = name,
                            size = if (aspectRatio > 1f) 1f else it.size
                        )
                    }
                },
                onStartStop = {
                    if (OverlayStatus.running) OverlayService.stop(context) else startOverlay()
                },
                onLaunchGame = {
                    if (!OverlayStatus.running) startOverlay()
                    if (!GameFinder.launch(context, config.gamePackage)) {
                        toast("Could not open the game. Choose it again in Settings.")
                    }
                },
                onGrantOverlay = { context.startActivity(Perms.overlaySettings(context)) },
                onGrantNotifications = {
                    if (Build.VERSION.SDK_INT >= 33) {
                        notificationLauncher.launch("android.permission.POST_NOTIFICATIONS")
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                },
                onGrantUsage = { context.startActivity(Perms.usageAccessSettings()) },
                onPickGame = { packageName -> edit { it.copy(gamePackage = packageName) } },
                onAutoHide = { value ->
                    edit { it.copy(autoHide = value) }
                    if (value && !perms.usage) toast("Allow Usage access in Setup so Scoped can tell when the game is open.")
                },
                onGameControls = { value ->
                    if (!value) {
                        edit { it.copy(gameControlsEnabled = false) }
                    } else if (perms.gameInput) {
                        edit { it.copy(gameControlsEnabled = true) }
                    } else {
                        toast("Enable Scoped game controls in Android Accessibility settings first.")
                        context.startActivity(Perms.accessibilitySettings())
                    }
                },
                onEnableGameInput = {
                    context.startActivity(Perms.accessibilitySettings())
                },
                onCaptureMethod = { viaAccessibility ->
                    if (config.captureViaAccessibility != viaAccessibility) {
                        ScreenReaderService.stop(context)
                        edit { it.copy(captureViaAccessibility = viaAccessibility, screenReadingEnabled = false) }
                        toast("Switched. Turn Screen reading on again.")
                    }
                },
                onExportCalibration = { exportLauncher.launch("scoped-calibration.json") },
                onImportCalibration = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                onScreenReading = { enabled ->
                    if (enabled && config.captureViaAccessibility) {
                        if (Build.VERSION.SDK_INT < 30) {
                            toast("This needs Android 11 or newer. Use Fast capture instead.")
                        } else if (!perms.gameInput) {
                            toast("Turn on the Scoped accessibility service first.")
                            context.startActivity(Perms.accessibilitySettings())
                        } else {
                            ScreenReaderService.startAccessibility(context)
                            edit { it.copy(screenReadingEnabled = true) }
                            permissionTick++
                        }
                    } else if (enabled) {
                        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                            as MediaProjectionManager
                        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
                    } else {
                        ScreenReaderService.stop(context)
                        edit { it.copy(screenReadingEnabled = false) }
                    }
                }
            )
        )
    }
}
