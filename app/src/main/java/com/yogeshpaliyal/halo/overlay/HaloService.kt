package com.yogeshpaliyal.halo.overlay

import android.animation.ValueAnimator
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
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.data.AppEntry
import com.yogeshpaliyal.halo.data.AppRepository
import com.yogeshpaliyal.halo.data.Folders
import com.yogeshpaliyal.halo.data.Permissions
import com.yogeshpaliyal.halo.data.Prefs
import com.yogeshpaliyal.halo.data.Stats
import com.yogeshpaliyal.halo.data.TapAction
import com.yogeshpaliyal.halo.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Date

/** Foreground service that owns the trigger window and, during a slide/tap, the menu window. */
class HaloService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var repo: AppRepository
    /** The triggers on screen: the first one, plus the optional second one on the other edge. */
    private val docks = mutableListOf<Dock>()
    private var menu: RadialMenuView? = null
    /** The trigger whose dial is open. */
    private var menuOwner: Dock? = null

    /** Trigger width and height in px. */
    private var bubbleWidth = 0
    private var bubbleHeight = 0

    private fun customPrefs() = getSharedPreferences(AppRepository.CUSTOM_PREFS, Context.MODE_PRIVATE)

    private fun isRectangleMode(): Boolean =
        customPrefs().getBoolean(KEY_TRIGGER_RECTANGLE, true)

    private fun widthPx(): Int {
        val density = resources.displayMetrics.density
        return if (isRectangleMode()) {
            (customPrefs().getFloat(KEY_TRIGGER_WIDTH_DP, 14f) * density).toInt().coerceAtLeast(8)
        } else {
            (Prefs.bubbleSize(this).dp / BubbleView.ART_SCALE * density).toInt()
        }
    }

    private fun heightPx(): Int {
        val density = resources.displayMetrics.density
        return if (isRectangleMode()) {
            (customPrefs().getFloat(KEY_TRIGGER_HEIGHT_DP, 84f) * density).toInt().coerceAtLeast(24)
        } else {
            (Prefs.bubbleSize(this).dp / BubbleView.ART_SCALE * density).toInt()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        if (!Permissions.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(WindowManager::class.java)
        repo = AppRepository(this)
        Prefs.registerListener(this, prefListener)
        customPrefs().registerOnSharedPreferenceChangeListener(customPrefListener)
        NotificationBadges.addListener(badgeListener)
        ContextCompat.registerReceiver(
            this,
            screenOnReceiver,
            IntentFilter(Intent.ACTION_SCREEN_ON),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        applySnooze()
        updateAppWatch()
        updateBubbleBadge()
        _running.value = true
        HaloTileService.requestUpdate(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_WAKE) Prefs.clearSnooze(this)
        if (intent?.action == ACTION_AUDIO_ACCESS) startAsForeground()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        docks.forEach { it.view?.refreshStyle() }
        if (docks.isNotEmpty()) {
            val homes = docks.map { dock -> (dock.restY ?: dock.params.y).also { dock.restY = null } }
            removeMenu(animate = false)
            docks.zip(homes).forEach { (dock, y) -> dock.redock(y) }
            updateSecondBubble()
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        Prefs.unregisterListener(this, prefListener)
        customPrefs().unregisterOnSharedPreferenceChangeListener(customPrefListener)
        NotificationBadges.removeListener(badgeListener)
        runCatching { unregisterReceiver(screenOnReceiver) }
        detector?.let { runCatching { wm.removeView(it) } }
        detector = null
        removeMenu(animate = false)
        docks.forEach { it.remove() }
        docks.clear()
        _running.value = false
        HaloTileService.requestUpdate(this)
        super.onDestroy()
    }

    // --- full screen ----------------------------------------------------------------------

    private val main = Handler(Looper.getMainLooper())
    private var detector: View? = null
    private var fullscreen = false
    private var hiddenNow = false
    private val applyRunnable = Runnable { applyVisibility() }

    private val customPrefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            KEY_TRIGGER_RECTANGLE, KEY_TRIGGER_WIDTH_DP, KEY_TRIGGER_HEIGHT_DP -> resizeBubble()
            KEY_TRIGGER_RADIUS_DP, KEY_TRIGGER_OPACITY -> {
                docks.forEach {
                    it.view?.refreshOpacity()
                    it.view?.refreshStyle()
                }
            }
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Prefs.KEY_HIDE_FULLSCREEN -> applyVisibility()
            Prefs.KEY_SNOOZED_UNTIL -> applySnooze()
            Prefs.KEY_BUBBLE_OPACITY -> docks.forEach { it.view?.refreshOpacity() }
            Prefs.KEY_BUBBLE_SIZE -> resizeBubble()
            Prefs.KEY_TUCK_BUBBLE -> applyTuckSetting()
            Prefs.KEY_BUBBLE_RIGHT -> applySideSetting()
            Prefs.KEY_BUBBLE_PALETTE, Prefs.KEY_BUBBLE_CHARACTER, Prefs.KEY_BUBBLE_ANIMATIONS,
            Prefs.KEY_BUBBLE_REACTIONS, Prefs.KEY_AVATAR_VERSION, Prefs.KEY_BUBBLE_ACCESSORY ->
                docks.forEach { it.view?.refreshStyle() }
            Prefs.KEY_DUAL_BUBBLE, Prefs.KEY_DUAL_BUBBLE_WIDE_ONLY -> updateSecondBubble()
            Prefs.KEY_HIDE_IN_APPS -> updateAppWatch()
            Prefs.KEY_NOTIFICATION_DOTS, Prefs.KEY_FAVORITES, Prefs.KEY_FOLDERS -> updateBubbleBadge()
        }
    }

    private val badgeListener: () -> Unit = { main.post { updateBubbleBadge() } }

    private fun updateBubbleBadge() {
        val on = Prefs.notificationDots(this) &&
            Folders.expand(this, Prefs.favorites(this)).any { it in NotificationBadges.keys }
        docks.forEach { it.view?.badge = on }
    }

    private fun addFullscreenDetector() {
        val view = View(this)
        val params = WindowManager.LayoutParams(
            1,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager
