package com.ventura.launcher

import android.app.ActivityOptions
import android.app.role.RoleManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import rikka.shizuku.Shizuku
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stages 2–6: desktop shell, app search, best-effort freeform and launcher-owned overview. */
class LauncherActivity : ComponentActivity() {
    private lateinit var preferences: SharedPreferences
    private var launchableApps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var recentComponentIds by mutableStateOf<List<String>>(emptyList())
    private var windowCounter = 0
    private val homeRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    private var shizukuHintShown = false
    private var wallpaper by mutableStateOf<ImageBitmap?>(null)
    private lateinit var widgets: WidgetController
    private val wallpaperPicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) importWallpaper(uri)
        }
    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { ensureShizukuPermission() } }
    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { _, grant ->
            runOnUiThread {
                toast(if (grant == PackageManager.PERMISSION_GRANTED) "Shizuku: доступ надано, вікна увімкнено" else "Shizuku: доступ відхилено")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        preferences = getSharedPreferences("ventura_launcher", MODE_PRIVATE)
        launchableApps = loadLaunchableApps()
        recentComponentIds = readRecentComponents()
        widgets = WidgetController(this, preferences)
        wallpaper = loadSavedWallpaper()
        requestDefaultHomeIfNeeded()
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener)
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        }
        val initialTheme = DesktopTheme.fromId(preferences.getString(KEY_THEME, DesktopTheme.VENTURA.id))

        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF2E86DE))) {
                BackHandler(enabled = true) { }
                var selectedTheme by remember { mutableStateOf(initialTheme) }
                HomeScreen(
                    apps = launchableApps,
                    recentComponentIds = recentComponentIds,
                    theme = selectedTheme,
                    onThemeChange = { theme ->
                        selectedTheme = theme
                        preferences.edit().putString(KEY_THEME, theme.id).apply()
                    },
                    onLaunchApp = ::launchAppWithSuggestedBounds,
                    onLaunchFreeformApp = ::launchAppWithSuggestedBounds,
                    onClearRecentApps = ::clearRecentApps,
                    onOpenSettings = ::openAndroidSettings,
                    onPickHome = ::openHomeSettings,
                    onOpenFiles = ::openFiles,
                    onOpenWifiSettings = ::openWifiSettings,
                    onOpenBluetoothSettings = ::openBluetoothSettings,
                    onOpenDisplaySettings = ::openDisplaySettings,
                    onOpenSoundSettings = ::openSoundSettings,
                    wallpaper = wallpaper,
                    widgets = widgets,
                    onPickWallpaper = { wallpaperPicker.launch("image/*") },
                    onResetWallpaper = ::resetWallpaper,
                    onResizeLast = ::resizeLastWindow,
                    onDiagnose = ::runDiagnostics
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::preferences.isInitialized) {
            launchableApps = loadLaunchableApps()
            recentComponentIds = readRecentComponents()
            ensureShizukuPermission()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::widgets.isInitialized) widgets.start()
    }

    override fun onStop() {
        if (::widgets.isInitialized) widgets.stop()
        super.onStop()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (::widgets.isInitialized && widgets.onActivityResult(requestCode, resultCode)) return
        super.onActivityResult(requestCode, resultCode, data)
    }

    private val wallpaperFile get() = File(filesDir, "wallpaper.jpg")

    private fun loadSavedWallpaper(): ImageBitmap? = runCatching {
        if (wallpaperFile.exists()) BitmapFactory.decodeFile(wallpaperFile.path)?.asImageBitmap() else null
    }.getOrNull()

    private fun importWallpaper(uri: android.net.Uri) {
        Thread {
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 2400) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
            runOnUiThread {
                if (bitmap == null) {
                    toast("Не вдалося відкрити це зображення")
                } else {
                    runCatching {
                        wallpaperFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    }
                    wallpaper = bitmap.asImageBitmap()
                }
            }
        }.start()
    }

    private fun runDiagnostics(done: (String) -> Unit) {
        if (!ShizukuWindows.isReady()) {
            done("Shizuku не запущено або немає доступу.")
            return
        }
        Thread {
            val text = ShizukuWindows.diagnose()
            runOnUiThread { done(text) }
        }.start()
    }

    private fun resetWallpaper() {
        runCatching { wallpaperFile.delete() }
        wallpaper = null
    }

    /** Resizes the most recently launched window (needs Shizuku). fw/fh are fractions of the screen. */
    private fun resizeLastWindow(fw: Float, fh: Float) {
        val last = recentComponentIds.firstOrNull()
            ?.let { ComponentName.unflattenFromString(it)?.packageName }
        if (last == null) { toast("Спершу відкрийте якийсь додаток"); return }
        if (!ShizukuWindows.isReady()) { toast("Для зміни розміру потрібен Shizuku"); return }
        val m = resources.displayMetrics
        val top = (m.heightPixels * 0.06f).toInt()
        val width = (m.widthPixels * fw).toInt()
        val height = (m.heightPixels * fh).toInt().coerceAtMost(m.heightPixels - top)
        val left = (m.widthPixels - width) / 2
        val rect = Rect(left, top, left + width, top + height)
        Thread { ShizukuWindows.resize(last, rect) }.start()
    }

    override fun onDestroy() {
        runCatching {
            Shizuku.removeBinderReceivedListener(shizukuBinderListener)
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        }
        super.onDestroy()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun ensureShizukuPermission() {
        if (ShizukuWindows.isRunning() && !ShizukuWindows.hasPermission()) ShizukuWindows.requestPermission()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun loadLaunchableApps(): List<LauncherApp> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = mutableSetOf<String>()
        return packageManager.queryIntentActivities(query, 0)
            .mapNotNull { resolveInfo ->
                val activity = resolveInfo.activityInfo ?: return@mapNotNull null
                if (activity.packageName == packageName) return@mapNotNull null
                val component = ComponentName(activity.packageName, activity.name)
                val key = component.flattenToShortString()
                if (!seen.add(key)) return@mapNotNull null
                val label = resolveInfo.loadLabel(packageManager)?.toString()?.trim()
                    .takeUnless { it.isNullOrBlank() } ?: activity.packageName
                val bitmap = runCatching {
                    resolveInfo.loadIcon(packageManager)
                        .toBitmap(128, 128, Bitmap.Config.ARGB_8888)
                        .asImageBitmap()
                }.getOrNull() ?: return@mapNotNull null
                LauncherApp(
                    label = label,
                    packageName = activity.packageName,
                    activityName = activity.name,
                    bitmap = bitmap,
                    macIcon = resolveMacIcon(label, activity.packageName)
                )
            }
            .sortedWith(compareBy<LauncherApp>({ dockRank(it.label, it.packageName) }, { it.label.lowercase(Locale.ROOT) }))
    }

    /**
     * Opens every app in a freeform window: asks the system for freeform windowing mode
     * (hidden API via reflection, allowed at targetSdk 30) plus cascaded bounds.
     * Falls back to bounds only, then to a normal full-screen launch.
     */
    private fun launchAppWithSuggestedBounds(app: LauncherApp) {
        rememberRecentApp(app)
        if (ShizukuWindows.isReady()) {
            Thread {
                val result = ShizukuWindows.startFreeform(app.packageName, app.activityName, nextWindowBounds())
                if (!result.ok) runOnUiThread {
                    toast("Shizuku: " + result.message)
                    launchViaActivityOptions(app)
                }
            }.start()
            return
        }
        if (!shizukuHintShown) {
            shizukuHintShown = true
            toast(
                if (ShizukuWindows.isRunning()) "Shizuku запущено, але немає доступу — дозвольте його у вікні Shizuku"
                else "Для вікон запустіть Shizuku (бездротове налагодження) і дозвольте йому доступ"
            )
        }
        launchViaActivityOptions(app)
    }

    /** Compact window (~46% x 62% of the screen), cascaded so new windows don't fully overlap. */
    private fun nextWindowBounds(): Rect {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val step = (26 * metrics.density).toInt()
        val shift = (windowCounter++ % 8) * step
        val left = (w * 0.14f).toInt() + shift
        val top = (h * 0.14f).toInt() + shift
        return Rect(left, top, left + (w * 0.46f).toInt(), top + (h * 0.62f).toInt())
    }

    private fun launchViaActivityOptions(app: LauncherApp) {
        val bounds = nextWindowBounds()
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        val freeform = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        runCatching {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(freeform, WINDOWING_MODE_FREEFORM)
        }
        if (runCatching { startActivity(intent, freeform.toBundle()) }.isSuccess) return

        val boundsOnly = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        if (runCatching { startActivity(intent, boundsOnly.toBundle()) }.isSuccess) return

        runCatching { startActivity(intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun requestDefaultHomeIfNeeded() {
        val roles = getSystemService(RoleManager::class.java) ?: return
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            runCatching { homeRoleLauncher.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
        }
    }

    private fun readRecentComponents(): List<String> =
        preferences.getString(KEY_RECENT_APPS, null)
            ?.split('\n')
            ?.filter(String::isNotBlank)
            .orEmpty()
            .take(12)

    private fun rememberRecentApp(app: LauncherApp) {
        val componentId = ComponentName(app.packageName, app.activityName).flattenToShortString()
        val updated = (listOf(componentId) + recentComponentIds.filterNot { it == componentId }).take(12)
        recentComponentIds = updated
        preferences.edit().putString(KEY_RECENT_APPS, updated.joinToString("\n")).apply()
    }

    private fun clearRecentApps() {
        recentComponentIds = emptyList()
        preferences.edit().remove(KEY_RECENT_APPS).apply()
    }

    private fun openAndroidSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun openHomeSettings() {
        val roles = getSystemService(RoleManager::class.java)
        val asked = roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) &&
            runCatching { homeRoleLauncher.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }.isSuccess
        if (!asked) {
            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
                .onFailure { openAndroidSettings() }
        }
    }

    private fun openFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        runCatching { startActivity(intent) }
            .onFailure { openAndroidSettings() }
    }

    private fun openWifiSettings() {
        openSettingsAction(
            action = "android.settings.panel.action.INTERNET_CONNECTIVITY",
            fallback = Settings.ACTION_WIFI_SETTINGS
        )
    }

    private fun openBluetoothSettings() {
        openSettingsAction(
            action = Settings.ACTION_BLUETOOTH_SETTINGS,
            fallback = Settings.ACTION_SETTINGS
        )
    }

    private fun openDisplaySettings() {
        openSettingsAction(
            action = Settings.ACTION_DISPLAY_SETTINGS,
            fallback = Settings.ACTION_SETTINGS
        )
    }

    private fun openSoundSettings() {
        openSettingsAction(
            action = "android.settings.panel.action.VOLUME",
            fallback = Settings.ACTION_SOUND_SETTINGS
        )
    }

    private fun openSettingsAction(action: String, fallback: String) {
        runCatching { startActivity(Intent(action)) }
            .onFailure { runCatching { startActivity(Intent(fallback)) } }
    }

    companion object {
        private const val WINDOWING_MODE_FREEFORM = 5
        private const val KEY_THEME = "desktop_theme"
        private const val KEY_RECENT_APPS = "recent_launcher_apps"
    }
}

private data class LauncherApp(
    val label: String,
    val packageName: String,
    val activityName: String,
    val bitmap: ImageBitmap,
    val macIcon: Int?
)

private enum class DesktopTheme(val id: String, val label: String, val subtitle: String) {
    VENTURA("ventura", "Ventura", "Золотий та помаранчевий"),
    MIDNIGHT("midnight", "Midnight", "Темно-синій режим"),
    AQUA("aqua", "Aqua", "Холодний бірюзовий режим");

    companion object {
        fun fromId(id: String?): DesktopTheme = entries.firstOrNull { it.id == id } ?: VENTURA
    }
}

private enum class MenuAction {
    ABOUT, THEMES, SETTINGS, HOME, FILES, SPOTLIGHT, FREEFORM, WINDOW_LIMITS, MISSION_CONTROL,
    WALLPAPER, WALLPAPER_RESET, WIDGETS, WIN_SMALL, WIN_MEDIUM, WIN_LARGE, WIN_FULL, WIN_DIAG
}

private data class MenuEntry(val title: String, val action: MenuAction)

@Composable
private fun HomeScreen(
    apps: List<LauncherApp>,
    recentComponentIds: List<String>,
    theme: DesktopTheme,
    onThemeChange: (DesktopTheme) -> Unit,
    onLaunchApp: (LauncherApp) -> Unit,
    onLaunchFreeformApp: (LauncherApp) -> Unit,
    onClearRecentApps: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickHome: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenDisplaySettings: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    wallpaper: ImageBitmap?,
    widgets: WidgetController,
    onPickWallpaper: () -> Unit,
    onResetWallpaper: () -> Unit,
    onResizeLast: (Float, Float) -> Unit,
    onDiagnose: ((String) -> Unit) -> Unit
) {
    var diagnosticText by remember { mutableStateOf<String?>(null) }
    var widgetsDialogOpen by remember { mutableStateOf(false) }
    var openedMenu by remember { mutableStateOf<String?>(null) }
    var showThemes by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var launchpadOpen by remember { mutableStateOf(false) }
    var spotlightOpen by remember { mutableStateOf(false) }
    var controlCenterOpen by remember { mutableStateOf(false) }
    var freeformChooserOpen by remember { mutableStateOf(false) }
    var windowLimitsOpen by remember { mutableStateOf(false) }
    var missionControlOpen by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Date()) }
    val appsByComponent = remember(apps) {
        apps.associateBy { ComponentName(it.packageName, it.activityName).flattenToShortString() }
    }
    val recentApps = remember(appsByComponent, recentComponentIds) {
        recentComponentIds.mapNotNull(appsByComponent::get)
    }

    BackHandler(enabled = launchpadOpen || spotlightOpen || controlCenterOpen || missionControlOpen) {
        launchpadOpen = false
        spotlightOpen = false
        controlCenterOpen = false
        missionControlOpen = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = Date()
        }
    }

    val context = LocalContext.current

    fun handle(action: MenuAction) {
        when (action) {
            MenuAction.ABOUT -> showAbout = true
            MenuAction.THEMES -> showThemes = true
            MenuAction.SETTINGS -> onOpenSettings()
            MenuAction.HOME -> onPickHome()
            MenuAction.FILES -> onOpenFiles()
            MenuAction.SPOTLIGHT -> {
                openedMenu = null
                launchpadOpen = false
                controlCenterOpen = false
                spotlightOpen = true
            }
            MenuAction.FREEFORM -> {
                openedMenu = null
                freeformChooserOpen = true
            }
            MenuAction.WINDOW_LIMITS -> {
                openedMenu = null
                windowLimitsOpen = true
            }
            MenuAction.WALLPAPER -> { openedMenu = null; onPickWallpaper() }
            MenuAction.WALLPAPER_RESET -> { openedMenu = null; onResetWallpaper() }
            MenuAction.WIDGETS -> { openedMenu = null; widgetsDialogOpen = true }
            MenuAction.WIN_SMALL -> { openedMenu = null; onResizeLast(0.36f, 0.50f) }
            MenuAction.WIN_MEDIUM -> { openedMenu = null; onResizeLast(0.50f, 0.66f) }
            MenuAction.WIN_LARGE -> { openedMenu = null; onResizeLast(0.72f, 0.84f) }
            MenuAction.WIN_FULL -> { openedMenu = null; onResizeLast(1.0f, 0.94f) }
            MenuAction.WIN_DIAG -> { openedMenu = null; diagnosticText = "Збираю дані…"; onDiagnose { diagnosticText = it } }
            MenuAction.MISSION_CONTROL -> {
                openedMenu = null
                launchpadOpen = false
                spotlightOpen = false
                controlCenterOpen = false
                missionControlOpen = true
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        WallpaperImage(wallpaper, Modifier.fillMaxSize())
        when (theme) {
            DesktopTheme.VENTURA -> Unit
            DesktopTheme.MIDNIGHT -> Box(
                Modifier.fillMaxSize().background(Color(0xA7081636))
            )
            DesktopTheme.AQUA -> Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        listOf(Color(0x4635D5E8), Color(0x66278DBF), Color(0x3322F0DA))
                    )
                )
            )
        }

        Column(Modifier.fillMaxSize()) {
            MenuBar(
                currentTime = now,
                openedMenu = openedMenu,
                onMenuChange = { openedMenu = it },
                onAction = ::handle,
                onOpenSpotlight = {
                    openedMenu = null
                    launchpadOpen = false
                    controlCenterOpen = false
                    spotlightOpen = true
                },
                onToggleControlCenter = {
                    spotlightOpen = false
                    launchpadOpen = false
                    controlCenterOpen = !controlCenterOpen
                }
            )
            Spacer(Modifier.weight(1f))
            Dock(
                apps = apps,
                onLaunch = onLaunchApp,
                onOpenLaunchpad = { launchpadOpen = true },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(14.dp))
        }
        DesktopWidgets(
            widgets = widgets,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 42.dp, end = 14.dp, bottom = 110.dp)
        )
    }

    diagnosticText?.let { text ->
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = { diagnosticText = null },
            title = { Text("Діагностика вікон") },
            confirmButton = { TextButton(onClick = { diagnosticText = null }) { Text("Закрити") } },
            dismissButton = {
                TextButton(onClick = {
                    runCatching {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("diagnostics", text))
                    }
                }) { Text("Копіювати") }
            },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(text, fontSize = 10.sp, lineHeight = 13.sp)
                }
            }
        )
    }

    if (widgetsDialogOpen) {
        WidgetsDialog(widgets = widgets, onDismiss = { widgetsDialogOpen = false })
    }

    if (launchpadOpen) {
        LaunchpadOverlay(
            apps = apps,
            wallpaper = wallpaper,
            theme = theme,
            onLaunch = { app -> launchpadOpen = false; onLaunchApp(app) },
            onDismiss = { launchpadOpen = false }
        )
    }
    if (spotlightOpen) {
        SpotlightOverlay(
            apps = apps,
            theme = theme,
            onLaunch = { app -> spotlightOpen = false; onLaunchApp(app) },
            onDismiss = { spotlightOpen = false }
        )
    }
    if (controlCenterOpen) {
        ControlCenterPanel(
            onDismiss = { controlCenterOpen = false },
            onWifi = { controlCenterOpen = false; onOpenWifiSettings() },
            onBluetooth = { controlCenterOpen = false; onOpenBluetoothSettings() },
            onDisplay = { controlCenterOpen = false; onOpenDisplaySettings() },
            onSound = { controlCenterOpen = false; onOpenSoundSettings() }
        )
    }
    if (freeformChooserOpen) {
        FreeformAppChooser(
            apps = apps,
            onChoose = { app ->
                freeformChooserOpen = false
                onLaunchFreeformApp(app)
            },
            onDismiss = { freeformChooserOpen = false }
        )
    }
    if (windowLimitsOpen) {
        WindowLimitsDialog(onDismiss = { windowLimitsOpen = false })
    }
    if (missionControlOpen) {
        MissionControlOverlay(
            recentApps = recentApps,
            theme = theme,
            onLaunch = { app ->
                missionControlOpen = false
                onLaunchApp(app)
            },
            onClear = onClearRecentApps,
            onDismiss = { missionControlOpen = false }
        )
    }

    if (showThemes) {
        ThemePicker(
            selected = theme,
            onChoose = { onThemeChange(it); showThemes = false },
            onDismiss = { showThemes = false }
        )
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("Ventura Launcher · Етап 6") },
            text = {
                Text(
                    "Додано Mission Control-подібний огляд останніх програм цього лаунчера. " +
                        "Системний список відкритих завдань залишається під контролем Android."
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("Гаразд") }
            },
            properties = DialogProperties(usePlatformDefaultWidth = true)
        )
    }
}

@Composable
private fun FreeformAppChooser(
    apps: List<LauncherApp>,
    onChoose: (LauncherApp) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Відкрити програму у вікні") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Це лише запит бажаного розміру. Якщо Android не підтримує freeform " +
                        "для цієї програми, вона відкриється звичайно."
                )
                Spacer(Modifier.height(10.dp))
                if (apps.isEmpty()) {
                    Text("Не знайдено програм для запуску.")
                } else {
                    apps.forEach { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onChoose(app) }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                bitmap = app.bitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                            )
                            Text(
                                app.label,
                                modifier = Modifier.weight(1f).padding(start = 10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("↗", color = Color(0xFF2878D0), fontSize = 18.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Скасувати") }
        },
        properties = DialogProperties(usePlatformDefaultWidth = true)
    )
}

@Composable
private fun WindowLimitsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Вікна та «світлофори»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    WindowControlDot(Color(0xFFFF5F57), "Закрити")
                    WindowControlDot(Color(0xFFFFBD2E), "Згорнути")
                    WindowControlDot(Color(0xFF28C840), "Розгорнути")
                }
                Text(
                    "Кольорові кнопки тут — лише приклад вигляду. Звичайний лаунчер не може " +
                        "намалювати їх поверх чужих програм або керувати їхніми вікнами."
                )
                Text(
                    "Для запуску використовується публічний Android API з рекомендованими " +
                        "межами. Android 11 та виробник пристрою вирішують, чи доступний " +
                        "режим freeform і чи підтримує його сама програма; система може " +
                        "проігнорувати межі та відкрити її на весь екран."
                )
                Text(
                    "Не вмикаємо приховані API, root-доступ чи системні overlay-дозволи. " +
                        "Справжні кнопки закриття/згортання/розгортання можливі лише у вікнах, " +
                        "якими володіє сам лаунчер, або коли їх надає Android."
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Зрозуміло") }
        },
        properties = DialogProperties(usePlatformDefaultWidth = true)
    )
}

@Composable
private fun WindowControlDot(color: Color, label: String) {
    Box(
        Modifier
            .size(13.dp)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = label }
    )
}

@Composable
private fun MissionControlOverlay(
    recentApps: List<LauncherApp>,
    theme: DesktopTheme,
    onLaunch: (LauncherApp) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val scrim = when (theme) {
        DesktopTheme.VENTURA -> Color(0xB31B2230)
        DesktopTheme.MIDNIGHT -> Color(0xC1081530)
        DesktopTheme.AQUA -> Color(0xB31A3D4A)
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(scrim)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 26.dp, vertical = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Mission Control",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Нещодавно запущені з Ventura Launcher",
                        color = Color.White.copy(alpha = .78f),
                        fontSize = 13.sp
                    )
                }
                if (recentApps.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        Text("Очистити історію", color = Color.White)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Готово", color = Color.White, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            if (recentApps.isEmpty()) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.White.copy(alpha = .92f)
                    ) {
                        Column(
                            Modifier.padding(horizontal = 30.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                "Поки що порожньо",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF20222A)
                            )
                            Text(
                                "Запущені з цього лаунчера програми з’являться тут.",
                                color = Color(0xFF565B66),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 205.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(recentApps, key = { "${it.packageName}/${it.activityName}" }) { app ->
                        MissionControlCard(app = app, onClick = { onLaunch(app) })
                    }
                }
                Text(
                    "Це локальна історія запусків лаунчера, а не системний список усіх відкритих вікон.",
                    color = Color.White.copy(alpha = .78f),
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun MissionControlCard(app: LauncherApp, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(148.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFFF5F6F8),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .8f)),
        shadowElevation = 11.dp
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    bitmap = app.bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.label,
                        color = Color(0xFF1F2229),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Android app",
                        color = Color(0xFF737985),
                        fontSize = 11.sp
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Відкрити знову", color = Color(0xFF2878D0), fontSize = 12.sp)
                Text("↗", color = Color(0xFF2878D0), fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun MenuBar(
    currentTime: Date,
    openedMenu: String?,
    onMenuChange: (String?) -> Unit,
    onAction: (MenuAction) -> Unit,
    onOpenSpotlight: () -> Unit,
    onToggleControlCenter: () -> Unit
) {
    val menus = listOf("Finder", "File", "Edit", "View", "Go", "Window", "Help")
    val fmt = remember { SimpleDateFormat("EEE d MMM · HH:mm", Locale("uk")) }
    val context = LocalContext.current
    var batteryLevel by remember { mutableStateOf(readBatteryLevel(context)) }
    var wifiEnabled by remember { mutableStateOf(readWifiEnabled(context)) }
    var bluetoothEnabled by remember { mutableStateOf(readBluetoothEnabled()) }
    LaunchedEffect(Unit) {
        while (true) {
            batteryLevel = readBatteryLevel(context)
            wifiEnabled = readWifiEnabled(context)
            bluetoothEnabled = readBluetoothEnabled()
            delay(30_000)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(31.dp)
            .background(Color(0xD906080D))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MenuButton(
            label = "Apple",
            expanded = openedMenu == "Apple",
            entries = listOf(
                MenuEntry("Про Ventura Launcher", MenuAction.ABOUT),
                MenuEntry("Spotlight Search…", MenuAction.SPOTLIGHT),
                MenuEntry("Обрати тему…", MenuAction.THEMES),
                MenuEntry("Змінити шпалери…", MenuAction.WALLPAPER),
                MenuEntry("Скинути шпалери", MenuAction.WALLPAPER_RESET),
                MenuEntry("Віджети…", MenuAction.WIDGETS),
                MenuEntry("Налаштування Android", MenuAction.SETTINGS),
                MenuEntry("Вибрати домашній екран", MenuAction.HOME)
            ),
            onOpen = { onMenuChange("Apple") }, onDismiss = { onMenuChange(null) }, onAction = onAction,
            bold = true,
            logo = true
        )
        menus.forEach { menu ->
            val entries = when (menu) {
                "Finder" -> listOf(
                    MenuEntry("Відкрити Файли…", MenuAction.FILES),
                    MenuEntry("Налаштування Android", MenuAction.SETTINGS),
                    MenuEntry("Про лаунчер", MenuAction.ABOUT)
                )
                "File", "Go" -> listOf(MenuEntry("Відкрити Файли…", MenuAction.FILES))
                "View" -> listOf(MenuEntry("Змінити тему…", MenuAction.THEMES))
                "Window" -> listOf(
                    MenuEntry("Mission Control", MenuAction.MISSION_CONTROL),
                    MenuEntry("Відкрити у вільному вікні…", MenuAction.FREEFORM),
                    MenuEntry("Світлофори й обмеження…", MenuAction.WINDOW_LIMITS),
                    MenuEntry("Розмір вікна: малий", MenuAction.WIN_SMALL),
                    MenuEntry("Розмір вікна: середній", MenuAction.WIN_MEDIUM),
                    MenuEntry("Розмір вікна: великий", MenuAction.WIN_LARGE),
                    MenuEntry("Розмір вікна: на весь екран", MenuAction.WIN_FULL),
                    MenuEntry("Діагностика вікон…", MenuAction.WIN_DIAG)
                )
                "Edit" -> listOf(
                    MenuEntry("Віджети…", MenuAction.WIDGETS),
                    MenuEntry("Змінити шпалери…", MenuAction.WALLPAPER)
                )
                "Help" -> listOf(MenuEntry("Про лаунчер", MenuAction.ABOUT))
                else -> emptyList()
            }
            MenuButton(
                label = menu,
                expanded = openedMenu == menu,
                entries = entries,
                onOpen = { onMenuChange(menu) }, onDismiss = { onMenuChange(null) }, onAction = onAction
            )
        }
        SpotlightGlyph(onClick = onOpenSpotlight)
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .clickable(onClick = onToggleControlCenter)
                .semantics { contentDescription = "Відкрити Control Center" }
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignalGlyph()
            Spacer(Modifier.width(7.dp))
            WifiGlyph(enabled = wifiEnabled)
            Spacer(Modifier.width(7.dp))
            Text("ᛒ", color = Color.White.copy(alpha = if (bluetoothEnabled) 1f else .35f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(7.dp))
            BatteryGlyph(level = batteryLevel)
            batteryLevel?.let { Text("$it%", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium) }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = fmt.format(currentTime),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MenuButton(
    label: String,
    expanded: Boolean,
    entries: List<MenuEntry>,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onAction: (MenuAction) -> Unit,
    bold: Boolean = false,
    logo: Boolean = false
) {
    Box {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .clickable(onClick = onOpen)
                .semantics { contentDescription = if (logo) "Apple menu" else label }
                .padding(horizontal = if (bold) 7.dp else 5.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            if (logo) {
                Image(
                    painter = painterResource(R.drawable.menu_apple),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(14.dp)
                )
            } else {
                Text(
                    text = label,
                    color = Color.White,
                    fontSize = if (bold) 13.sp else 10.sp,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.background(Color(0xFFF5F5F7))
        ) {
            entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.title, color = Color(0xFF202126), fontSize = 13.sp) },
                    onClick = { onDismiss(); onAction(entry.action) },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun SpotlightGlyph(onClick: () -> Unit) {
    Canvas(
        modifier = Modifier
            .size(17.dp)
            .clip(RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Відкрити Spotlight Search" }
            .padding(2.dp)
    ) {
        val stroke = size.minDimension * .12f
        drawCircle(
            color = Color.White,
            radius = size.minDimension * .29f,
            center = androidx.compose.ui.geometry.Offset(size.width * .42f, size.height * .42f),
            style = Stroke(stroke)
        )
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(size.width * .63f, size.height * .63f),
            end = androidx.compose.ui.geometry.Offset(size.width * .94f, size.height * .94f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}

@Composable
private fun SignalGlyph() {
    Canvas(Modifier.size(width = 14.dp, height = 14.dp).semantics { contentDescription = "Сигнал мережі" }) {
        val gap = size.width * 0.09f
        val barWidth = (size.width - gap * 3) / 4
        for (index in 0..3) {
            val height = size.height * (0.35f + 0.19f * index)
            drawRoundRect(
                color = Color.White,
                topLeft = androidx.compose.ui.geometry.Offset(index * (barWidth + gap), size.height - height),
                size = androidx.compose.ui.geometry.Size(barWidth, height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2)
            )
        }
    }
}

@Composable
private fun WifiGlyph(enabled: Boolean) {
    val tint = Color.White.copy(alpha = if (enabled) 1f else .35f)
    Canvas(Modifier.size(width = 17.dp, height = 14.dp).semantics { contentDescription = "Wi-Fi" }) {
        val stroke = size.minDimension * 0.12f
        drawArc(
            color = tint, startAngle = 225f, sweepAngle = 90f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(size.width * .08f, size.height * .02f),
            size = androidx.compose.ui.geometry.Size(size.width * .84f, size.height * .9f),
            style = Stroke(stroke)
        )
        drawArc(
            color = tint, startAngle = 225f, sweepAngle = 90f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(size.width * .28f, size.height * .28f),
            size = androidx.compose.ui.geometry.Size(size.width * .44f, size.height * .57f),
            style = Stroke(stroke)
        )
        drawCircle(tint, radius = stroke * 1.15f, center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height * .87f))
    }
}

@Composable
private fun BatteryGlyph(level: Int?) {
    Canvas(Modifier.size(width = 21.dp, height = 13.dp).semantics { contentDescription = "Батарея" }) {
        val stroke = size.height * .12f
        val fillFraction = (level ?: 60).coerceIn(0, 100) / 100f
        drawRoundRect(
            color = Color.White, topLeft = androidx.compose.ui.geometry.Offset(0f, stroke),
            size = androidx.compose.ui.geometry.Size(size.width * .84f, size.height - stroke * 2),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke * 1.5f), style = Stroke(stroke)
        )
        drawRoundRect(
            color = Color.White, topLeft = androidx.compose.ui.geometry.Offset(stroke * 1.8f, stroke * 2.5f),
            size = androidx.compose.ui.geometry.Size(size.width * .72f * fillFraction, size.height - stroke * 5),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke)
        )
        drawRoundRect(
            color = Color.White, topLeft = androidx.compose.ui.geometry.Offset(size.width * .87f, size.height * .32f),
            size = androidx.compose.ui.geometry.Size(size.width * .12f, size.height * .36f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke)
        )
    }
}

@Composable
private fun Dock(
    apps: List<LauncherApp>,
    onLaunch: (LauncherApp) -> Unit,
    onOpenLaunchpad: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth(.96f)
            .height(73.dp)
            .shadow(16.dp, shape, clip = false),
        shape = shape,
        color = Color(0xC62A2B31),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .29f))
    ) {
        if (apps.isEmpty()) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LaunchpadDockIcon(onClick = onOpenLaunchpad)
                Box(Modifier.width(1.dp).height(35.dp).background(Color.White.copy(alpha = .45f)))
                Text("Немає доступних програм", color = Color.White, fontSize = 13.sp)
            }
        } else {
            val scroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(scroll)
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                val finderApp = apps.firstOrNull { it.macIcon == R.drawable.mac_finder }
                if (finderApp != null) DockIcon(app = finderApp, onClick = { onLaunch(finderApp) })
                LaunchpadDockIcon(onClick = onOpenLaunchpad)
                Box(Modifier.width(1.dp).height(35.dp).background(Color.White.copy(alpha = .45f)))
                val dockApps = apps.filter { it !== finderApp }
                val favorites = dockApps.takeWhile { dockRank(it.label, it.packageName) < 90 }.size
                dockApps.forEachIndexed { index, app ->
                    if (favorites > 0 && index == favorites) {
                        Box(Modifier.width(1.dp).height(35.dp).background(Color.White.copy(alpha = .45f)))
                    }
                    DockIcon(app = app, onClick = { onLaunch(app) })
                }
            }
        }
    }
}

@Composable
private fun LaunchpadDockIcon(onClick: () -> Unit) {
    Image(
        painter = painterResource(R.drawable.mac_apps),
        contentDescription = "Launchpad",
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .size(46.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Відкрити Launchpad" }
    )
}

@Composable
private fun DockIcon(app: LauncherApp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val modifier = Modifier
        .size(46.dp)
        .clip(shape)
        .border(0.6.dp, Color.White.copy(alpha = .23f), shape)
        .clickable(onClick = onClick)
        .semantics { contentDescription = app.label }
    if (app.macIcon != null) {
        Image(
            painter = painterResource(app.macIcon),
            contentDescription = app.label,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(46.dp)
                .clickable(onClick = onClick)
                .semantics { contentDescription = app.label }
        )
    } else {
        Image(
            bitmap = app.bitmap,
            contentDescription = app.label,
            contentScale = ContentScale.Fit,
            modifier = modifier.background(Color.White.copy(alpha = .06f))
        )
    }
}

@Composable
private fun ThemePicker(selected: DesktopTheme, onChoose: (DesktopTheme) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Теми оформлення") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DesktopTheme.entries.forEach { item ->
                    val active = item == selected
                    val swatches = when (item) {
                        DesktopTheme.VENTURA -> listOf(Color(0xFFFFC34C), Color(0xFFED4C17), Color(0xFF398BCD))
                        DesktopTheme.MIDNIGHT -> listOf(Color(0xFF10172F), Color(0xFF425D9C), Color(0xFF091020))
                        DesktopTheme.AQUA -> listOf(Color(0xFF38D2D8), Color(0xFF2A9BD3), Color(0xFFB5F3E4))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (active) Color(0xFFEAF3FC) else Color(0xFFF4F4F5))
                            .border(if (active) 1.dp else 0.dp, if (active) Color(0xFF5B9DE4) else Color.Transparent, RoundedCornerShape(13.dp))
                            .clickable { onChoose(item) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            swatches.forEach { color ->
                                Box(Modifier.size(18.dp).clip(RoundedCornerShape(6.dp)).background(color))
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(item.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(item.subtitle, color = Color(0xFF696B72), fontSize = 11.sp)
                        }
                        if (active) Text("✓", color = Color(0xFF2878CF), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
private fun WallpaperImage(wallpaper: ImageBitmap?, modifier: Modifier) {
    if (wallpaper != null) {
        Image(bitmap = wallpaper, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Image(
            painter = painterResource(R.drawable.wallpaper_ventura),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

@Composable
private fun DesktopWidgets(widgets: WidgetController, modifier: Modifier) {
    val ids = widgets.ids
    if (ids.isEmpty()) return
    Column(
        modifier = modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ids.forEach { id ->
            val info = widgets.info(id) ?: return@forEach
            val density = LocalContext.current.resources.displayMetrics.density
            val heightDp = (info.minHeight / density).coerceIn(110f, 320f)
            AndroidView(
                factory = { ctx ->
                    val view = widgets.createView(ctx, id)
                        ?: android.view.View(ctx)
                    (view as? android.appwidget.AppWidgetHostView)
                        ?.updateAppWidgetSize(null, 300, heightDp.toInt(), 300, heightDp.toInt())
                    view
                },
                modifier = Modifier.fillMaxWidth().height(heightDp.dp).clip(RoundedCornerShape(22.dp))
            )
        }
    }
}

@Composable
private fun WidgetsDialog(widgets: WidgetController, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val providers = remember { widgets.installed() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Віджети") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                if (widgets.ids.isNotEmpty()) {
                    Text("На робочому столі", fontWeight = FontWeight.Bold)
                    widgets.ids.forEach { id ->
                        val label = widgets.info(id)?.loadLabel(pm) ?: "Віджет"
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, modifier = Modifier.weight(1f))
                            TextButton(onClick = { widgets.remove(id) }) { Text("Видалити") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text("Додати віджет", fontWeight = FontWeight.Bold)
                if (providers.isEmpty()) Text("Віджетів не знайдено")
                providers.forEach { provider ->
                    val appName = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(provider.provider.packageName, 0)).toString()
                    }.getOrDefault("")
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable { widgets.add(provider); onDismiss() }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(provider.loadLabel(pm))
                        if (appName.isNotEmpty()) Text(appName, fontSize = 12.sp, color = Color.Gray)
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LaunchpadOverlay(
    apps: List<LauncherApp>,
    wallpaper: ImageBitmap?,
    theme: DesktopTheme,
    onLaunch: (LauncherApp) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filteredApps = remember(apps, query) {
        apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }
    val overlayColor = when (theme) {
        DesktopTheme.VENTURA -> Color(0xB9181A24)
        DesktopTheme.MIDNIGHT -> Color(0xD7081020)
        DesktopTheme.AQUA -> Color(0xB5123441)
    }

    Box(Modifier.fillMaxSize()) {
        WallpaperImage(wallpaper, Modifier.fillMaxSize().blur(28.dp))
        Box(Modifier.fillMaxSize().background(overlayColor.copy(alpha = .22f)))
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 18.dp)
        ) {
            val columns = if (maxWidth >= 640.dp) 6 else (maxWidth / 112.dp).toInt().coerceIn(4, 8)
            val rows = ((maxHeight - 104.dp) / 103.dp).toInt().coerceIn(2, 4)
            val pageCapacity = columns * rows
            val pages = filteredApps.chunked(pageCapacity).ifEmpty { listOf(emptyList()) }
            val pagerState = rememberPagerState(pageCount = { pages.size })
            val searchWidth = when {
                maxWidth > 900.dp -> 420.dp
                maxWidth > 640.dp -> 350.dp
                else -> maxWidth - 62.dp
            }

            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(48.dp)) {
                    Row(
                        modifier = Modifier
                            .width(searchWidth)
                            .height(44.dp)
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = .17f))
                            .border(1.dp, Color.White.copy(alpha = .26f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⌕", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Light)
                        Spacer(Modifier.width(9.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("Пошук програм", color = Color.White.copy(alpha = .75f), fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Пошук програм" }
                            )
                        }
                        if (query.isNotEmpty()) {
                            Text(
                                text = "×",
                                color = Color.White.copy(alpha = .9f),
                                fontSize = 21.sp,
                                modifier = Modifier
                                    .clickable { query = "" }
                                    .semantics { contentDescription = "Очистити пошук" }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .align(Alignment.CenterEnd)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = .13f))
                            .clickable(onClick = onDismiss)
                            .semantics { contentDescription = "Закрити Launchpad" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("×", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Light)
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    pageSpacing = 8.dp
                ) { pageIndex ->
                    val pageApps = pages.getOrElse(pageIndex) { emptyList() }
                    if (pageApps.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Нічого не знайдено", color = Color.White.copy(alpha = .85f), fontSize = 15.sp)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(pageApps, key = { "${it.packageName}/${it.activityName}" }) { app ->
                                LaunchpadAppTile(app = app, onClick = { onLaunch(app) })
                            }
                        }
                    }
                }
                if (pages.size > 1) {
                    Row(
                        modifier = Modifier.height(26.dp).padding(top = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(pages.size) { index ->
                            val selected = index == pagerState.currentPage
                            Box(
                                Modifier
                                    .size(width = if (selected) 18.dp else 6.dp, height = 6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) Color.White else Color.White.copy(alpha = .45f))
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun LaunchpadAppTile(app: LauncherApp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        val iconModifier = Modifier
            .size(64.dp)
            .clip(shape)
            .border(.6.dp, Color.White.copy(alpha = .22f), shape)
        if (app.macIcon != null) {
            Image(
                painter = painterResource(app.macIcon),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(64.dp)
            )
        } else {
            Image(
                bitmap = app.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = iconModifier.background(Color.White.copy(alpha = .08f))
            )
        }
        Text(
            text = app.label,
            color = Color.White,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun SpotlightOverlay(
    apps: List<LauncherApp>,
    theme: DesktopTheme,
    onLaunch: (LauncherApp) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val results = remember(apps, query) {
        if (query.isBlank()) emptyList()
        else apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
            .take(8)
    }
    val shade = when (theme) {
        DesktopTheme.VENTURA -> Color(0x59080A12)
        DesktopTheme.MIDNIGHT -> Color(0x8A050A14)
        DesktopTheme.AQUA -> Color(0x59061D27)
    }

    Box(Modifier.fillMaxSize().background(shade).clickable(onClick = onDismiss)) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 62.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(.82f)
                .clickable(onClick = {}),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xF2262932),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .24f))
        ) {
            Column(Modifier.padding(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpotlightGlyph(onClick = {})
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("Spotlight Search", color = Color.White.copy(alpha = .75f), fontSize = 16.sp)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = "Шукати програми на пристрої"
                            }
                        )
                    }
                    Text(
                        text = "×",
                        color = Color.White.copy(alpha = .85f),
                        fontSize = 23.sp,
                        modifier = Modifier
                            .clickable(onClick = onDismiss)
                            .semantics { contentDescription = "Закрити Spotlight" }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .18f)))
                when {
                    query.isBlank() -> Text(
                        "Пошук обмежений назвами встановлених програм.",
                        color = Color.White.copy(alpha = .65f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 12.dp)
                    )
                    results.isEmpty() -> Text(
                        "Нічого не знайдено",
                        color = Color.White.copy(alpha = .8f),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 14.dp)
                    )
                    else -> Column(Modifier.padding(top = 5.dp)) {
                        results.forEach { app ->
                            SpotlightResult(app = app, onClick = { onLaunch(app) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightResult(app: LauncherApp, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val shape = RoundedCornerShape(10.dp)
        val iconModifier = Modifier.size(36.dp).clip(shape)
        if (app.macIcon != null) {
            Image(
                painter = painterResource(app.macIcon),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = iconModifier
            )
        } else {
            Image(
                bitmap = app.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = iconModifier.background(Color.White.copy(alpha = .08f))
            )
        }
        Text(
            text = app.label,
            color = Color.White,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text("Програма", color = Color.White.copy(alpha = .55f), fontSize = 11.sp)
    }
}

@Composable
private fun ControlCenterPanel(
    onDismiss: () -> Unit,
    onWifi: () -> Unit,
    onBluetooth: () -> Unit,
    onDisplay: () -> Unit,
    onSound: () -> Unit
) {
    val context = LocalContext.current
    var wifiEnabled by remember { mutableStateOf(readWifiEnabled(context)) }
    var bluetoothEnabled by remember { mutableStateOf(readBluetoothEnabled()) }
    var batteryLevel by remember { mutableStateOf(readBatteryLevel(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            wifiEnabled = readWifiEnabled(context)
            bluetoothEnabled = readBluetoothEnabled()
            batteryLevel = readBatteryLevel(context)
            delay(10_000)
        }
    }

    Box(Modifier.fillMaxSize().clickable(onClick = onDismiss)) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 40.dp, end = 12.dp)
                .width(340.dp)
                .clickable(onClick = {}),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xF0272A33),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .23f))
        ) {
            Column(
                Modifier.padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Control Center", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            batteryLevel?.let { "Батарея · $it%" } ?: "Системні параметри",
                            color = Color.White.copy(alpha = .68f),
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        text = "×",
                        color = Color.White.copy(alpha = .85f),
                        fontSize = 23.sp,
                        modifier = Modifier
                            .clickable(onClick = onDismiss)
                            .semantics { contentDescription = "Закрити Control Center" }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ControlTile(
                        title = "Wi-Fi",
                        subtitle = if (wifiEnabled) "Увімкнено" else "Вимкнено",
                        symbol = "⌁",
                        active = wifiEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = onWifi
                    )
                    ControlTile(
                        title = "Bluetooth",
                        subtitle = if (bluetoothEnabled) "Увімкнено" else "Вимкнено",
                        symbol = "ᛒ",
                        active = bluetoothEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = onBluetooth
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ControlTile(
                        title = "Дисплей",
                        subtitle = "Налаштування Android",
                        symbol = "◐",
                        active = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDisplay
                    )
                    ControlTile(
                        title = "Звук",
                        subtitle = "Налаштування Android",
                        symbol = "◖",
                        active = false,
                        modifier = Modifier.weight(1f),
                        onClick = onSound
                    )
                }
                Text(
                    "Системними перемикачами керує Android. Плитки відкривають його панелі налаштувань.",
                    color = Color.White.copy(alpha = .62f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
            }
        }
    }
}

@Composable
private fun ControlTile(
    title: String,
    subtitle: String,
    symbol: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(15.dp)
    Column(
        modifier = modifier
            .height(78.dp)
            .clip(shape)
            .background(if (active) Color(0xFF397DD0) else Color.White.copy(alpha = .10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(symbol, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(7.dp))
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            subtitle,
            color = Color.White.copy(alpha = .72f),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun readBatteryLevel(context: Context): Int? = runCatching {
    val manager = context.getSystemService(BatteryManager::class.java)
    manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
}.getOrNull()

private fun readWifiEnabled(context: Context): Boolean = runCatching {
    context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
}.getOrDefault(false)

private fun readBluetoothEnabled(): Boolean = runCatching {
    BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
}.getOrDefault(false)

private fun hasWord(text: String, word: String): Boolean =
    Regex("(^|[^a-z0-9])" + Regex.escape(word)).containsMatchIn(text)

private fun resolveMacIcon(label: String, packageName: String): Int? {
    val name = label.lowercase(Locale.ROOT)
    val pkg = packageName.lowercase(Locale.ROOT)
    return when {
        hasWord(name, "finder") || hasWord(name, "file") -> R.drawable.mac_finder
        hasWord(name, "camera") || hasWord(name, "photo booth") -> R.drawable.mac_photo_booth
        hasWord(name, "safari") || hasWord(name, "chrome") || hasWord(name, "browser") || pkg.contains("browser") -> R.drawable.mac_safari
        hasWord(name, "message") || hasWord(name, "sms") -> R.drawable.mac_messages
        hasWord(name, "photos") || hasWord(name, "gallery") -> R.drawable.mac_photos
        hasWord(name, "facetime") || hasWord(name, "video call") -> R.drawable.mac_facetime
        hasWord(name, "mail") || hasWord(name, "gmail") || hasWord(name, "email") -> R.drawable.mac_mail
        hasWord(name, "music") || hasWord(name, "audio player") -> R.drawable.mac_music
        hasWord(name, "calendar") -> R.drawable.mac_calendar
        hasWord(name, "clock") || hasWord(name, "alarm") -> R.drawable.mac_clock
        hasWord(name, "calculator") -> R.drawable.mac_calculator
        hasWord(name, "phone") || hasWord(name, "dialer") -> R.drawable.mac_phone
        hasWord(name, "maps") || name == "map" -> R.drawable.mac_maps
        hasWord(name, "contacts") || hasWord(name, "address book") -> R.drawable.mac_contacts
        hasWord(name, "notes") || hasWord(name, "notepad") -> R.drawable.mac_notes
        hasWord(name, "reminder") || hasWord(name, "to do") -> R.drawable.mac_reminders
        hasWord(name, "settings") -> R.drawable.mac_system_settings
        hasWord(name, "play store") || hasWord(name, "app store") || hasWord(name, "market") -> R.drawable.mac_app_store
        hasWord(name, "weather") -> R.drawable.mac_weather
        name == "book" || hasWord(name, "books") || hasWord(name, "book reader") -> R.drawable.mac_books
        hasWord(name, "podcast") -> R.drawable.mac_podcasts
        hasWord(name, "stock") || hasWord(name, "finance") -> R.drawable.mac_stocks
        hasWord(name, "tv") || hasWord(name, "video player") -> R.drawable.mac_tv
        hasWord(name, "textedit") || hasWord(name, "text editor") -> R.drawable.mac_textedit
        hasWord(name, "quicktime") -> R.drawable.mac_quicktime_player
        hasWord(name, "preview") -> R.drawable.mac_preview
        hasWord(name, "shortcuts") -> R.drawable.mac_shortcuts
        hasWord(name, "find my") || hasWord(name, "device finder") -> R.drawable.mac_find_my
        hasWord(name, "password") -> R.drawable.mac_passwords
        hasWord(name, "game") -> R.drawable.mac_games
        hasWord(name, "dictionary") -> R.drawable.mac_dictionary
        hasWord(name, "font book") || hasWord(name, "fonts") -> R.drawable.mac_font_book
        hasWord(name, "time machine") || hasWord(name, "backup") -> R.drawable.mac_time_machine
        hasWord(name, "news") -> R.drawable.mac_news
        hasWord(name, "freeform") || hasWord(name, "whiteboard") -> R.drawable.mac_freeform
        hasWord(name, "siri") || hasWord(name, "assistant") -> R.drawable.mac_siri
        else -> null
    }
}

private fun dockRank(label: String, packageName: String): Int {
    val value = (label + " " + packageName).lowercase(Locale.ROOT)
    val groups = listOf(
        listOf("finder", "file manager", "my files", "files"),
        listOf("safari", "chrome", "browser", "firefox", "edge"),
        listOf("message", "sms"),
        listOf("mail", "gmail", "email"),
        listOf("photos", "gallery"),
        listOf("music", "audio"),
        listOf("maps", "map"),
        listOf("settings"),
        listOf("phone", "dialer"),
        listOf("camera"),
        listOf("play store", "app store", "market")
    )
    val rank = groups.indexOfFirst { group -> group.any(value::contains) }
    return if (rank < 0) 100 else rank
}
