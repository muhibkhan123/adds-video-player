package com.example.kioskadplayer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Persistent Native Settings Store (All 22 Pro Features)
 */
object KioskPrefs {
    private const val PREF_NAME = "kiosk_native_prefs"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveConfig(
        ctx: Context,
        intervalMs: Long,
        autoBoot: Boolean,
        activeHoursEnabled: Boolean,
        startH: Int,
        startM: Int,
        endH: Int,
        endM: Int,
        callProtection: Boolean
    ) {
        prefs(ctx).edit()
            .putLong("interval_ms", intervalMs)
            .putBoolean("auto_boot", autoBoot)
            .putBoolean("active_hours_enabled", activeHoursEnabled)
            .putInt("start_h", startH)
            .putInt("start_m", startM)
            .putInt("end_h", endH)
            .putInt("end_m", endM)
            .putBoolean("call_protection", callProtection)
            .apply()
    }

    fun saveConfigV2(
        ctx: Context,
        excludedAppsEnabled: Boolean,
        excludedPackagesCsv: String,
        lowBatteryEnabled: Boolean,
        lowBatteryThreshold: Int,
        hideFromRecents: Boolean,
        autoBrightnessEnabled: Boolean,
        adBrightnessLevel: Int,
        autoVolumeEnabled: Boolean,
        adVolumeLevel: Int
    ) {
        prefs(ctx).edit()
            .putBoolean("excluded_apps_enabled", excludedAppsEnabled)
            .putString("excluded_pkgs", excludedPackagesCsv)
            .putBoolean("low_battery_enabled", lowBatteryEnabled)
            .putInt("low_battery_threshold", lowBatteryThreshold)
            .putBoolean("hide_from_recents", hideFromRecents)
            .putBoolean("auto_brightness_enabled", autoBrightnessEnabled)
            .putInt("ad_brightness_level", adBrightnessLevel)
            .putBoolean("auto_volume_enabled", autoVolumeEnabled)
            .putInt("ad_volume_level", adVolumeLevel)
            .apply()
    }

    fun setServiceActive(ctx: Context, active: Boolean) {
        prefs(ctx).edit().putBoolean("service_active", active).apply()
    }

    fun isServiceActive(ctx: Context): Boolean = prefs(ctx).getBoolean("service_active", false)
    fun getIntervalMs(ctx: Context): Long = prefs(ctx).getLong("interval_ms", 4 * 60 * 1000L)
    fun isAutoBootEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_boot", true)
    fun isCallProtectionEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("call_protection", true)
    fun isActiveHoursEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("active_hours_enabled", false)
    fun getStartHour(ctx: Context): Int = prefs(ctx).getInt("start_h", 9)
    fun getStartMin(ctx: Context): Int = prefs(ctx).getInt("start_m", 0)
    fun getEndHour(ctx: Context): Int = prefs(ctx).getInt("end_h", 22)
    fun getEndMin(ctx: Context): Int = prefs(ctx).getInt("end_m", 0)

    // V2 getters
    fun isExcludedAppsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("excluded_apps_enabled", false)
    fun getExcludedPackages(ctx: Context): Set<String> {
        val raw = prefs(ctx).getString("excluded_pkgs", "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
    fun isLowBatteryEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("low_battery_enabled", true)
    fun getLowBatteryThreshold(ctx: Context): Int = prefs(ctx).getInt("low_battery_threshold", 20)
    fun isHideFromRecentsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("hide_from_recents", true)
    fun isAutoBrightnessEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_brightness_enabled", false)
    fun getAdBrightness(ctx: Context): Int = prefs(ctx).getInt("ad_brightness_level", 80)
    fun isAutoVolumeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_volume_enabled", false)
    fun getAdVolume(ctx: Context): Int = prefs(ctx).getInt("ad_volume_level", 65)

    fun isWithinActiveHours(ctx: Context): Boolean {
        if (!isActiveHoursEnabled(ctx)) return true
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val startTotal = getStartHour(ctx) * 60 + getStartMin(ctx)
        val endTotal = getEndHour(ctx) * 60 + getEndMin(ctx)
        return if (startTotal <= endTotal) {
            nowMin in startTotal until endTotal
        } else {
            nowMin >= startTotal || nowMin < endTotal
        }
    }

    fun millisUntilNextActiveStart(ctx: Context): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, getStartHour(ctx))
            set(Calendar.MINUTE, getStartMin(ctx))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        return (target.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)
    }
}

/**
 * MainActivity:
 * - Full immersive video & poster ad player WebView
 * - Hide from Recent Apps (#15), Brightness & Volume Control (#16)
 * - Usage Access & Installed Apps Picker (#13), WhatsApp/CSV Share (#20, #21)
 */
class MainActivity : AppCompatActivity() {

    companion object {
        @Volatile
        var pendingAdLaunchGlobal: Boolean = false
    }

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var savedMusicVolume: Int = -1

    @Volatile
    private var isAdPlaying: Boolean = false

    @Volatile
    private var isPageLoaded: Boolean = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        var results: Array<Uri>? = null

        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val data = result.data!!
            val clipData = data.clipData
            if (clipData != null) {
                results = Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
            } else if (data.data != null) {
                results = arrayOf(data.data!!)
            }
        }
        callback.onReceiveValue(results)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        requestRequiredPermissions()
        setupWebView()
        setupBackButtonBlocker()

        webView.loadUrl("file:///android_asset/play.html")
        handleAdLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
        if (pendingAdLaunchGlobal && isPageLoaded) {
            fireAdInWebView()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAdLaunchIntent(intent)
    }

    private fun handleAdLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AdSchedulerService.EXTRA_TRIGGER_AD, false) == true) {
            intent.removeExtra(AdSchedulerService.EXTRA_TRIGGER_AD)
            pendingAdLaunchGlobal = true
            enableImmersiveMode()
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            webView.onResume()
            webView.resumeTimers()

            if (isPageLoaded) {
                fireAdInWebView()
            }
        }
    }

    private fun fireAdInWebView() {
        pendingAdLaunchGlobal = false
        enableImmersiveMode()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        webView.postDelayed({
            webView.evaluateJavascript(
                "if (typeof window.triggerAdFromNative === 'function') { window.triggerAdFromNative(); }",
                null
            )
        }, 250)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isPageLoaded = true
                if (pendingAdLaunchGlobal) {
                    fireAdInWebView()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                val acceptTypes = fileChooserParams?.acceptTypes ?: emptyArray()
                val isJsonBackup = acceptTypes.any { it.contains("json", ignoreCase = true) }

                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (isJsonBackup) {
                        type = "*/*"
                    } else {
                        type = "*/*"
                        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*"))
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        webView.addJavascriptInterface(WebAppInterface(), "Android")
    }

    private fun setupBackButtonBlocker() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isAdPlaying) return
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    applyExcludeFromRecents(KioskPrefs.isHideFromRecentsEnabled(this@MainActivity))
                    moveTaskToBack(true)
                }
            }
        })
    }

    @SuppressLint("BatteryLife")
    private fun requestRequiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val batteryIntent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(batteryIntent)
                } catch (_: Exception) {}
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }
    }

    // Feature #15: Hide from Recent Apps
    private fun applyExcludeFromRecents(exclude: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.appTasks.firstOrNull()?.setExcludeFromRecents(exclude)
            } catch (_: Exception) {}
        }
    }

    // Feature #16: Auto Brightness & Volume Control
    private fun applyAdBrightnessAndVolume() {
        if (KioskPrefs.isAutoBrightnessEnabled(this)) {
            val level = KioskPrefs.getAdBrightness(this).coerceIn(5, 100)
            val lp = window.attributes
            lp.screenBrightness = level / 100f
            window.attributes = lp
        }
        if (KioskPrefs.isAutoVolumeEnabled(this)) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                if (savedMusicVolume == -1) {
                    savedMusicVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = ((KioskPrefs.getAdVolume(this).coerceIn(0, 100) / 100.0) * maxVol).toInt()
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            } catch (_: Exception) {}
        }
    }

    private fun restoreBrightnessAndVolume() {
        val lp = window.attributes
        if (lp.screenBrightness >= 0f) {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }
        if (savedMusicVolume != -1) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusicVolume, 0)
            } catch (_: Exception) {}
            savedMusicVolume = -1
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun disableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    inner class WebAppInterface {

        @JavascriptInterface
        fun syncNativeConfig(
            intervalMs: Long,
            autoBoot: Boolean,
            activeHoursEnabled: Boolean,
            startH: Int,
            startM: Int,
            endH: Int,
            endM: Int,
            callProtection: Boolean
        ) {
            KioskPrefs.saveConfig(
                this@MainActivity, intervalMs, autoBoot,
                activeHoursEnabled, startH, startM, endH, endM, callProtection
            )
        }

        @JavascriptInterface
        fun syncNativeConfigV2(
            excludedAppsEnabled: Boolean,
            excludedPackagesCsv: String,
            lowBatteryEnabled: Boolean,
            lowBatteryThreshold: Int,
            hideFromRecents: Boolean,
            autoBrightnessEnabled: Boolean,
            adBrightnessLevel: Int,
            autoVolumeEnabled: Boolean,
            adVolumeLevel: Int
        ) {
            KioskPrefs.saveConfigV2(
                this@MainActivity,
                excludedAppsEnabled,
                excludedPackagesCsv,
                lowBatteryEnabled,
                lowBatteryThreshold,
                hideFromRecents,
                autoBrightnessEnabled,
                adBrightnessLevel,
                autoVolumeEnabled,
                adVolumeLevel
            )
            runOnUiThread {
                applyExcludeFromRecents(hideFromRecents)
            }
        }

        @JavascriptInterface
        fun hasUsageAccessPermission(): Boolean {
            return AdSchedulerService.hasUsageStatsPermission(this@MainActivity)
        }

        @JavascriptInterface
        fun openUsageAccessSettings() {
            runOnUiThread {
                try {
                    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun getInstalledAppsJson(): String {
            return try {
                val pm = packageManager
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolved = pm.queryIntentActivities(mainIntent, 0)
                val arr = JSONArray()
                val seen = HashSet<String>()
                for (ri in resolved) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg == packageName || seen.contains(pkg)) continue
                    seen.add(pkg)
                    val label = ri.loadLabel(pm)?.toString() ?: pkg
                    val obj = JSONObject().apply {
                        put("pkg", pkg)
                        put("name", label)
                    }
                    arr.put(obj)
                }
                arr.toString()
            } catch (_: Exception) {
                "[]"
            }
        }

        @JavascriptInterface
        fun shareTextReport(subject: String, text: String) {
            runOnUiThread {
                try {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, subject)
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    startActivity(Intent.createChooser(sendIntent, subject))
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun setScreenOrientation(mode: String) {
            runOnUiThread {
                requestedOrientation = when (mode) {
                    "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    "auto" -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }

        @JavascriptInterface
        fun openExternalUrl(url: String) {
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun startBackgroundService() {
            runOnUiThread {
                KioskPrefs.setServiceActive(this@MainActivity, true)
                val serviceIntent = Intent(this@MainActivity, AdSchedulerService::class.java).apply {
                    action = AdSchedulerService.ACTION_START_ONLY
                }
                ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
            }
        }

        @JavascriptInterface
        fun scheduleNextAdAndMinimize(delayMs: Long) {
            runOnUiThread {
                isAdPlaying = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                restoreBrightnessAndVolume()
                disableImmersiveMode()
                applyExcludeFromRecents(KioskPrefs.isHideFromRecentsEnabled(this@MainActivity))

                KioskPrefs.setServiceActive(this@MainActivity, true)
                val safeDelay = if (delayMs < 5000L) 60_000L else delayMs
                val serviceIntent = Intent(this@MainActivity, AdSchedulerService::class.java).apply {
                    action = AdSchedulerService.ACTION_SCHEDULE
                    putExtra(AdSchedulerService.EXTRA_DELAY_MS, safeDelay)
                }
                ContextCompat.startForegroundService(this@MainActivity, serviceIntent)

                Handler(Looper.getMainLooper()).postDelayed({
                    moveTaskToBack(true)
                }, 220L)
            }
        }

        @JavascriptInterface
        fun minimizeApp() {
            runOnUiThread {
                isAdPlaying = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                restoreBrightnessAndVolume()
                disableImmersiveMode()
                applyExcludeFromRecents(KioskPrefs.isHideFromRecentsEnabled(this@MainActivity))
                moveTaskToBack(true)
            }
        }

        @JavascriptInterface
        fun setAdPlayingState(playing: Boolean) {
            runOnUiThread {
                isAdPlaying = playing
                if (playing) {
                    enableImmersiveMode()
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    applyAdBrightnessAndVolume()
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    restoreBrightnessAndVolume()
                    disableImmersiveMode()
                }
            }
        }

        @JavascriptInterface
        fun scheduleNextAd(delayMs: Long) {
            runOnUiThread {
                KioskPrefs.setServiceActive(this@MainActivity, true)
                val serviceIntent = Intent(this@MainActivity, AdSchedulerService::class.java).apply {
                    action = AdSchedulerService.ACTION_SCHEDULE
                    putExtra(AdSchedulerService.EXTRA_DELAY_MS, delayMs)
                }
                ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
            }
        }

        @JavascriptInterface
        fun stopNativeService() {
            runOnUiThread {
                KioskPrefs.setServiceActive(this@MainActivity, false)
                restoreBrightnessAndVolume()
                applyExcludeFromRecents(false)
                AdSchedulerService.cancelAlarmStatic(this@MainActivity)
                val serviceIntent = Intent(this@MainActivity, AdSchedulerService::class.java)
                stopService(serviceIntent)
            }
        }
    }
}

/**
 * Feature #1: Auto-Start on Phone Restart
 */
class AdBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            if (KioskPrefs.isAutoBootEnabled(context) && KioskPrefs.isServiceActive(context)) {
                val svcIntent = Intent(context, AdSchedulerService::class.java).apply {
                    this.action = AdSchedulerService.ACTION_SCHEDULE
                    putExtra(AdSchedulerService.EXTRA_DELAY_MS, KioskPrefs.getIntervalMs(context))
                }
                try { ContextCompat.startForegroundService(context, svcIntent) } catch (_: Exception) {}
            }
        }
    }
}

/**
 * AdAlarmReceiver:
 * - Respects Active Hours (#2), Smart Call Protection (#3),
 *   Low Battery Auto-Pause (#14), Smart Excluded Apps (#13), and Lock Screen.
 */
class AdAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KioskAdPlayer:AlarmWake")
        wakeLock.acquire(5000L)

        try {
            if (!KioskPrefs.isServiceActive(context)) return

            if (!KioskPrefs.isWithinActiveHours(context)) {
                scheduleRetry(context, KioskPrefs.millisUntilNextActiveStart(context))
                return
            }

            if (AdSchedulerService.isLowBatteryPaused(context)) {
                scheduleRetry(context, 3 * 60_000L)
                return
            }

            if (AdSchedulerService.isCallActive(context) || AdSchedulerService.isExcludedAppInForeground(context)) {
                scheduleRetry(context, 60_000L)
                return
            }

            if (AdSchedulerService.isScreenOnAndUnlocked(context)) {
                AdSchedulerService.launchAdActivityNow(context)
            } else {
                AdSchedulerService.pendingLaunchOnUnlock = true
                val svcIntent = Intent(context, AdSchedulerService::class.java).apply {
                    action = AdSchedulerService.ACTION_MARK_PENDING_UNLOCK
                }
                try { ContextCompat.startForegroundService(context, svcIntent) } catch (_: Exception) {}
            }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun scheduleRetry(context: Context, delayMs: Long) {
        val retryIntent = Intent(context, AdSchedulerService::class.java).apply {
            action = AdSchedulerService.ACTION_SCHEDULE
            putExtra(AdSchedulerService.EXTRA_DELAY_MS, delayMs)
        }
        try { ContextCompat.startForegroundService(context, retryIntent) } catch (_: Exception) {}
    }
}

/**
 * AdSchedulerService:
 * - Foreground Service + AlarmManager.setAlarmClock
 * - Checks Excluded Apps (#13), Low Battery (#14), Call (#3), Active Hours (#2), and Unlock
 */
class AdSchedulerService : Service() {

    companion object {
        const val CHANNEL_ID = "kiosk_ad_bg_channel"
        const val NOTIFICATION_ID = 707
        const val ALARM_REQ_CODE = 808
        const val LAUNCH_REQ_CODE = 909
        const val ACTION_START_ONLY = "ACTION_START_ONLY"
        const val ACTION_SCHEDULE = "ACTION_SCHEDULE_AD"
        const val ACTION_MARK_PENDING_UNLOCK = "ACTION_MARK_PENDING_UNLOCK"
        const val EXTRA_DELAY_MS = "EXTRA_DELAY_MS"
        const val EXTRA_TRIGGER_AD = "EXTRA_TRIGGER_AD"

        @Volatile
        var pendingLaunchOnUnlock: Boolean = false

        @Volatile
        var isWaitingForAlarm: Boolean = false

        fun isScreenOnAndUnlocked(context: Context): Boolean {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            return powerManager.isInteractive && !keyguardManager.isKeyguardLocked
        }

        fun isCallActive(context: Context): Boolean {
            if (!KioskPrefs.isCallProtectionEnabled(context)) return false
            return try {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.mode == AudioManager.MODE_IN_CALL ||
                    am.mode == AudioManager.MODE_IN_COMMUNICATION ||
                    am.mode == AudioManager.MODE_RINGTONE
            } catch (_: Exception) {
                false
            }
        }

        // Feature #14: Low Battery Auto-Pause (unless charging)
        fun isLowBatteryPaused(context: Context): Boolean {
            if (!KioskPrefs.isLowBatteryEnabled(context)) return false
            val threshold = KioskPrefs.getLowBatteryThreshold(context)
            return try {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                if (isCharging || level < 0 || scale <= 0) return false
                val pct = (level * 100) / scale
                pct <= threshold
            } catch (_: Exception) {
                false
            }
        }

        // Feature #13: Usage Access Permission Check
        fun hasUsageStatsPermission(context: Context): Boolean {
            return try {
                val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    appOps.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.packageName
                    )
                } else {
                    @Suppress("DEPRECATION")
                    appOps.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.packageName
                    )
                }
                mode == AppOpsManager.MODE_ALLOWED
            } catch (_: Exception) {
                false
            }
        }

        // Feature #13: Detect if an excluded app is currently in foreground
        fun isExcludedAppInForeground(context: Context): Boolean {
            if (!KioskPrefs.isExcludedAppsEnabled(context)) return false
            val excluded = KioskPrefs.getExcludedPackages(context)
            if (excluded.isEmpty() || !hasUsageStatsPermission(context)) return false

            return try {
                val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                val endTime = System.currentTimeMillis()
                val beginTime = endTime - 120_000L
                val events = usm.queryEvents(beginTime, endTime)
                val event = UsageEvents.Event()
                var lastPkg: String? = null

                while (events.hasNextEvent()) {
                    events.getNextEvent(event)
                    val isFg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                    } else {
                        @Suppress("DEPRECATION")
                        event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                    }
                    if (isFg) {
                        lastPkg = event.packageName
                    }
                }
                lastPkg != null && excluded.contains(lastPkg)
            } catch (_: Exception) {
                false
            }
        }

        fun launchAdActivityNow(context: Context) {
            isWaitingForAlarm = false
            pendingLaunchOnUnlock = false
            MainActivity.pendingAdLaunchGlobal = true

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT
                )
                putExtra(EXTRA_TRIGGER_AD, true)
            }

            try {
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pi = PendingIntent.getActivity(context, LAUNCH_REQ_CODE, launchIntent, flags)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                    pi.send(context, 0, null, null, null, null, options.toBundle())
                } else {
                    pi.send()
                }
            } catch (_: Exception) {
                try { context.startActivity(launchIntent) } catch (_: Exception) {}
            }
        }

        fun buildAlarmPendingIntent(context: Context): PendingIntent {
            val alarmIntent = Intent(context, AdAlarmReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, ALARM_REQ_CODE, alarmIntent, flags)
        }

        fun cancelAlarmStatic(context: Context) {
            isWaitingForAlarm = false
            pendingLaunchOnUnlock = false
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.cancel(buildAlarmPendingIntent(context))
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    private val backupRunnable = Runnable {
        if (isWaitingForAlarm) {
            isWaitingForAlarm = false
            if (!KioskPrefs.isWithinActiveHours(this)) {
                scheduleAlarmClock(KioskPrefs.millisUntilNextActiveStart(this))
            } else if (isLowBatteryPaused(this)) {
                scheduleAlarmClock(3 * 60_000L)
            } else if (isCallActive(this) || isExcludedAppInForeground(this)) {
                scheduleAlarmClock(60_000L)
            } else if (isScreenOnAndUnlocked(this)) {
                launchAdActivityNow(this)
            } else {
                pendingLaunchOnUnlock = true
            }
        }
    }

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT && pendingLaunchOnUnlock) {
                pendingLaunchOnUnlock = false
                if (!KioskPrefs.isWithinActiveHours(this@AdSchedulerService)) {
                    scheduleAlarmClock(KioskPrefs.millisUntilNextActiveStart(this@AdSchedulerService))
                    return
                }
                if (isLowBatteryPaused(this@AdSchedulerService)) {
                    scheduleAlarmClock(3 * 60_000L)
                    return
                }
                if (isCallActive(this@AdSchedulerService) || isExcludedAppInForeground(this@AdSchedulerService)) {
                    scheduleAlarmClock(60_000L)
                    return
                }
                launchAdActivityNow(this@AdSchedulerService)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildSilentNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(
            this,
            unlockReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SCHEDULE -> {
                val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, KioskPrefs.getIntervalMs(this))
                scheduleAlarmClock(delayMs)
            }
            ACTION_MARK_PENDING_UNLOCK -> {
                pendingLaunchOnUnlock = true
                if (isScreenOnAndUnlocked(this) &&
                    KioskPrefs.isWithinActiveHours(this) &&
                    !isLowBatteryPaused(this) &&
                    !isCallActive(this) &&
                    !isExcludedAppInForeground(this)
                ) {
                    launchAdActivityNow(this)
                }
            }
        }
        return START_STICKY
    }

    private fun scheduleAlarmClock(delayMs: Long) {
        handler.removeCallbacks(backupRunnable)
        cancelAlarmStatic(this)
        isWaitingForAlarm = true
        pendingLaunchOnUnlock = false

        val triggerAtWallTime = System.currentTimeMillis() + delayMs
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val operation = buildAlarmPendingIntent(this)

        val showIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            val info = AlarmManager.AlarmClockInfo(triggerAtWallTime, showIntent)
            alarmManager.setAlarmClock(info, operation)
        } catch (_: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallTime, operation)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtWallTime, operation)
            }
        }

        handler.postDelayed(backupRunnable, delayMs + 2000L)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "System Sync",
                NotificationManager.IMPORTANCE_MIN
            ).apply { setShowBadge(false) }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildSilentNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Active")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(backupRunnable)
        cancelAlarmStatic(this)
        try { unregisterReceiver(unlockReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}