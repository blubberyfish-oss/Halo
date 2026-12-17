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
import com.yogeshpaliyal.halo.service.HaloAccessibilityService
import com.yogeshpaliyal.halo.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Date

class HaloService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var repo: AppRepository
    private val docks = mutableListOf<Dock>()
    private var menu: RadialMenuView? = null
    private var menuOwner: Dock? = null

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
            val defaultY = (screenSize().y * 0.4f).toInt()
            val homes = docks.map { dock ->
                dock.imeRestY = null
                dock.restY = null
                if (dock.second) Prefs.secondBubbleY(this, defaultY) else Prefs.bubbleY(this, defaultY)
            }
            removeMenu(animate = false)
            docks.zip(homes).forEach { (dock, y) -> dock.redock(y) }
            updateSecondBubble()
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        HaloAccessibilityService.onImeHeightChanged = null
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

    private var imeBottom = 0

    private fun addFullscreenDetector() {
        val view = View(this)
        val params = WindowManager.LayoutParams(
            1,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.setOnApplyWindowInsetsListener { _, insets ->
                onFullscreenChanged(!insets.isVisible(WindowInsets.Type.statusBars()))
                val newImeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (newImeBottom != imeBottom) {
                    imeBottom = newImeBottom
                    docks.forEach { it.adjustForIme(imeBottom) }
                }
                insets
            }
        } else {
            @Suppress("DEPRECATION")
            view.setOnSystemUiVisibilityChangeListener { visibility ->
                onFullscreenChanged(visibility and View.SYSTEM_UI_FLAG_FULLSCREEN != 0)
            }
        }
        runCatching { wm.addView(view, params) }.onSuccess { detector = view }
    }

    private fun onFullscreenChanged(isFullscreen: Boolean) {
        fullscreen = isFullscreen
        main.removeCallbacks(applyRunnable)
        if (isFullscreen) applyVisibility() else main.postDelayed(applyRunnable, 600)
    }

    private var foregroundPkg: String? = null
    private var lastEventCheck = 0L
    private val appWatch = object : Runnable {
        override fun run() {
            checkForegroundApp()
            main.postDelayed(this, APP_WATCH_MS)
        }
    }

    private fun updateAppWatch() {
        main.removeCallbacks(appWatch)
        val active = Prefs.hideInApps(this).isNotEmpty() && Permissions.hasUsageAccess(this)
        if (active) {
            lastEventCheck = System.currentTimeMillis() - 60_000
            main.post(appWatch)
        } else {
            foregroundPkg = null
        }
        applyVisibility()
    }

    private fun checkForegroundApp() {
        if (getSystemService(PowerManager::class.java)?.isInteractive == false) return
        val usm = getSystemService(UsageStatsManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(lastEventCheck, now) }.getOrNull() ?: return
        lastEventCheck = now
        val e = UsageEvents.Event()
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) latest = e.packageName
        }
        if (latest != null && latest != foregroundPkg) {
            foregroundPkg = latest
            applyVisibility()
        }
    }

    private val snoozeEnd = Runnable { applySnooze() }

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = applySnooze()
    }

    private fun snoozed(): Boolean = Prefs.snoozedUntil(this) > System.currentTimeMillis()

    private fun snooze(choice: SnoozeChoice) {
        if (choice == SnoozeChoice.OFF) {
            Toast.makeText(this, R.string.snooze_off_toast, Toast.LENGTH_LONG).show()
            stop(this)
            return
        }
        val until = System.currentTimeMillis() + choice.minutes * 60_000L
        Prefs.setSnoozedUntil(this, until)
        Toast.makeText(this, getString(R.string.snooze_toast, formatTime(until)), Toast.LENGTH_SHORT).show()
    }

    private fun applySnooze() {
        main.removeCallbacks(snoozeEnd)
        val until = Prefs.snoozedUntil(this)
        val left = until - System.currentTimeMillis()
        when {
            left > 0 -> main.postDelayed(snoozeEnd, left)
            until != 0L -> {
                Prefs.clearSnooze(this)
                return
            }
        }
        if (left > 0) removeWindows() else addWindows()
        applyVisibility()
        updateNotification()
    }

    private fun addWindows() {
        if (docks.isNotEmpty()) return
        hiddenNow = false
        imeBottom = 0
        bubbleWidth = widthPx()
        bubbleHeight = heightPx()
        docks += Dock(second = false).also { it.add() }
        updateSecondBubble()
        if (detector == null) addFullscreenDetector()
        HaloAccessibilityService.onImeHeightChanged = { heightPx ->
            main.post {
                if (heightPx != imeBottom) {
                    imeBottom = heightPx
                    docks.forEach { it.adjustForIme(imeBottom) }
                }
            }
        }
        updateBubbleBadge()
    }

    private fun removeWindows() {
        if (docks.isEmpty() && detector == null) return
        if (menu != null) removeMenu()
        main.removeCallbacks(applyRunnable)
        detector?.let { runCatching { wm.removeView(it) } }
        detector = null
        HaloAccessibilityService.onImeHeightChanged = null
        docks.forEach { it.remove() }
        docks.clear()
        fullscreen = false
        hiddenNow = false
        imeBottom = 0
    }

    private fun formatTime(millis: Long): String = DateFormat.getTimeFormat(this).format(Date(millis))

    private fun applyVisibility() {
        val inHiddenApp = foregroundPkg?.let { it in Prefs.hideInApps(this) } == true
        val hide = (fullscreen && Prefs.hideInFullscreen(this)) || inHiddenApp
        if (hide == hiddenNow) return
        hiddenNow = hide
        if (docks.isEmpty()) return
        if (hide) removeMenu()
        docks.forEach { it.setHidden(hide) }
    }

    private fun overlayParams(width: Int, height: Int, extraFlags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            extraFlags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun resizeBubble() {
        if (docks.isEmpty()) return
        removeMenu(animate = false)
        val oldHeight = bubbleHeight
        bubbleWidth = widthPx()
        bubbleHeight = heightPx()
        docks.forEach { it.resize(oldHeight) }
    }

    private fun wantSecondBubble(): Boolean =
        Prefs.dualBubble(this) &&
            (!Prefs.dualBubbleWideOnly(this) || resources.configuration.smallestScreenWidthDp >= WIDE_SCREEN_DP)

    private fun updateSecondBubble() {
        if (docks.isEmpty()) return
        val second = docks.getOrNull(1)
        val want = wantSecondBubble()
        if (want && second == null) {
            val dock = Dock(second = true)
            docks += dock
            dock.add()
            updateBubbleBadge()
        } else if (!want && second != null) {
            if (menuOwner === second) removeMenu(animate = false)
            second.remove()
            docks.remove(second)
        }
    }

    private fun showMenu(owner: Dock, tapMode: Boolean = false) {
        removeMenu(animate = false)
        val favorites = repo.favorites().filter { !it.isFolder || it.children.isNotEmpty() }
        val recents = if (Prefs.showRecents(this)) {
            repo.recents(Prefs.recentCount(this), excludeKeys = favorites.mapTo(HashSet()) { it.key }, forRing = true)
        } else {
            emptyList()
        }

        val showBrightness = Prefs.brightnessSlider(this)
        val showVolume = Prefs.volumeSlider(this)
        val fullHalf = RadialMenuView.halfExtentPx(
            this,
            favorites.isNotEmpty(),
            recents.isNotEmpty() || favorites.any { it.isFolder },
            hasSliders = showBrightness || showVolume,
        )
        val screen = screenSize()
        val screenH = screen.y
        val (top, bottom) = safeInsets()
        val fit = if (fullHalf > 0f) {
            minOf((screenH - top - bottom) / (2f * fullHalf), (screen.x - bubbleWidth / 2f) / fullHalf)
        } else {
            1f
        }
        val scale = minOf(Prefs.dialSize(this).scale, fit).coerceIn(MIN_DIAL_SCALE, 1f)
        val half = fullHalf * scale
        val params = owner.params
        val bubbleCenter = params.y + bubbleHeight / 2f
        val lo = top + half
        val hi = screenH - bottom - half
        val centerY = if (lo <= hi) bubbleCenter.coerceIn(lo, hi) else (top + screenH - bottom) / 2f
        if (kotlin.math.abs(centerY - bubbleCenter) > 1f) {
            owner.restY = params.y
        }
        if (kotlin.math.abs(centerY - bubbleCenter) > 1f || params.x != dockedX(owner.onRight)) {
            owner.moveBubble(dockedX(owner.onRight), (centerY - bubbleHeight / 2f).toInt(), animate = true)
        }

        val view = RadialMenuView(
            context = this,
            anchorScreenX = (dockedX(owner.onRight) + bubbleWidth / 2).toFloat(),
            anchorScreenY = centerY,
            onRightEdge = owner.onRight,
            favorites = favorites,
            recents = recents,
            badged = if (Prefs.notificationDots(this)) NotificationBadges.keys else emptySet(),
            showBrightness = showBrightness,
            showVolume = showVolume,
            volumeOnTop = Prefs.volumeOnTop(this),
            bottomInset = bottom,
            scale = scale,
        )
        val full = screenSize()
        val menuParams = overlayParams(
            full.x,
            full.y,
            if (tapMode) {
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            } else {
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            },
        )
        menuParams.x = 0
        menuParams.y = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            DialColors.of(Prefs.dialTheme(this), Prefs.bubblePalette(this)).blur &&
            wm.isCrossWindowBlurEnabled
        ) {
            menuParams.flags = menuParams.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            menuParams.blurBehindRadius = (24 * resources.displayMetrics.density).toInt()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            menuParams.setFitInsetsTypes(0)
            menuParams.setFitInsetsSides(0)
            menuParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        view.onBrightnessLocked = {
            removeMenu()
            runCatching { startActivity(SystemControls.writeSettingsIntent(this)) }
        }
        view.onVolumeBlocked = { index -> AudioAccessActivity.open(this, index) }
        if (tapMode) armTapMode(view)
        wm.addView(view, menuParams)
        menu = view
        menuOwner = owner
        view.show()
    }

    private val closingMenus = mutableSetOf<RadialMenuView>()

    private fun removeMenu(animate: Boolean = true) {
        val view = menu
        val owner = menuOwner
        menu = null
        menuOwner = null
        if (!animate) {
            closingMenus.forEach { runCatching { wm.removeView(it) } }
            closingMenus.clear()
        }
        if (view != null) {
            if (animate && view.isAttachedToWindow) {
                (view.layoutParams as? WindowManager.LayoutParams)?.let { lp ->
                    lp.flags = (lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
                        WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                    runCatching { wm.updateViewLayout(view, lp) }
                }
                closingMenus += view
                view.dismiss {
                    if (closingMenus.remove(view)) runCatching { wm.removeView(view) }
                }
            } else {
                runCatching { wm.removeView(view) }
            }
        }
        owner?.restY?.let { y ->
            owner.restY = null
            owner.moveBubble(owner.params.x, y, animate = true)
        }
        docks.forEach { it.scheduleTuck() }
    }

    private fun safeInsets(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            insets.top to insets.bottom
        } else {
            fun dimen(name: String): Int {
                val id = resources.getIdentifier(name, "dimen", "android")
                return if (id > 0) resources.getDimensionPixelSize(id) else 0
            }
            dimen("status_bar_height") to dimen("navigation_bar_height")
        }

    private fun dockedX(right: Boolean) = if (right) screenSize().x - bubbleWidth else 0

    private fun restX(right: Boolean): Int {
        if (!Prefs.tuckBubble(this) || isRectangleMode()) return dockedX(right)
        val hidden = (bubbleWidth * TUCK_FRACTION).toInt()
        return if (right) dockedX(right) + hidden else -hidden
    }

    private fun applySideSetting() {
        if (menu != null) return
        docks.forEach { it.applySide() }
    }

    private fun applyTuckSetting() {
        docks.forEach { it.applyTuck() }
    }

    private fun screenSize(): Point =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            @Suppress("DEPRECATION")
            Point().also { wm.defaultDisplay.getRealSize(it) }
        }

    private fun launch(app: AppEntry, kind: Stats.Kind) {
        if (repo.launch(app)) {
            Prefs.addSwitch(this)
            if (app.action == null && !app.isFolder) Stats.record(this, app.key, kind)
        }
    }

    private fun perform(owner: Dock, action: TapAction, kind: Stats.Kind, appKey: String?) {
        when (action) {
            TapAction.PREVIOUS_APP -> repo.recents(1).firstOrNull()?.let { launch(it, kind) }
            TapAction.SECOND_APP -> repo.recents(2).getOrNull(1)?.let { launch(it, kind) }
            TapAction.OPEN_MENU -> showMenu(owner, tapMode = true)
            TapAction.OPEN_APP -> appKey?.let(repo::entryFor)?.let { launch(it, kind) }
            TapAction.NOTHING -> Unit
        }
    }

    private fun keepOpenForTap(view: RadialMenuView) {
        armTapMode(view)
        (view.layoutParams as? WindowManager.LayoutParams)?.let { lp ->
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            runCatching { wm.updateViewLayout(view, lp) }
        }
    }

    private fun armTapMode(view: RadialMenuView) {
        view.onPick = { app ->
            removeMenu()
            app?.let { launch(it, Stats.Kind.DIAL) }
        }
        view.onSnoozePick = { choice ->
            removeMenu()
            snooze(choice)
        }
    }

    private inner class Dock(val second: Boolean) : BubbleView.Listener {
        private val ctx: Context get() = this@HaloService
        var view: BubbleView? = null
        lateinit var params: WindowManager.LayoutParams
        var onRight = true
        private var snapAnimator: ValueAnimator? = null
        var restY: Int? = null
        var imeRestY: Int? = null
        var touching = false
        private val tuckRunnable = Runnable { tuckNow() }

        private fun savedRight(): Boolean = Prefs.bubbleOnRight(ctx) != second

        fun add() {
            val screen = screenSize()
            onRight = savedRight()
            params = overlayParams(bubbleWidth, bubbleHeight, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
            setNoLimits(Prefs.tuckBubble(ctx) && !isRectangleMode())
            if (hiddenNow) params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            val defaultY = (screen.y * 0.4f).toInt()
            val y = if (second) Prefs.secondBubbleY(ctx, defaultY) else Prefs.bubbleY(ctx, defaultY)
            snapTo(onRight, y, animate = false)
            val v = BubbleView(ctx, this)
            view = v
            wm.addView(v, params)
            if (hiddenNow) v.setHidden(true)
        }

        fun remove() {
            snapAnimator?.cancel()
            main.removeCallbacks(tuckRunnable)
            restY = null
            imeRestY = null
            touching = false
            view?.let { runCatching { wm.removeView(it) } }
            view = null
        }

        fun adjustForIme(imeHeightPx: Int) {
            if (view == null || touching || menu != null) return
            val screenH = screenSize().y
            val (top, _) = safeInsets()
            val margin = (16 * resources.displayMetrics.density).toInt()
            if (imeHeightPx > 0) {
                val maxAllowedY = (screenH - imeHeightPx - bubbleHeight - margin).coerceAtLeast(top)
                val currentY = imeRestY ?: params.y
                if (currentY > maxAllowedY) {
                    if (imeRestY == null) imeRestY = params.y
                    moveBubble(params.x, maxAllowedY, animate = true)
                }
            } else {
                imeRestY?.let { savedY ->
                    imeRestY = null
                    moveBubble(params.x, savedY, animate = true)
                }
            }
        }

        fun resize(oldHeight: Int) {
            val v = view ?: return
            imeRestY = null
            val centerY = params.y + oldHeight / 2
            params.width = bubbleWidth
            params.height = bubbleHeight
            runCatching { wm.updateViewLayout(v, params) }
            snapTo(onRight, centerY - bubbleHeight / 2, animate = false)
        }

        fun setHidden(hide: Boolean) {
            val v = view ?: return
            params.flags = if (hide) {
                params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            }
            runCatching { wm.updateViewLayout(v, params) }
            v.setHidden(hide)
        }

        fun redock(homeY: Int) = snapTo(onRight, homeY, animate = false, persist = false)

        fun moveBubble(targetX: Int, targetY: Int, animate: Boolean) {
            snapAnimator?.cancel()
            if (!animate) {
                params.x = targetX
                params.y = targetY
                view?.let { runCatching { wm.updateViewLayout(it, params) } }
                return
            }
            val startX = params.x
            val startY = params.y
            snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 200
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    params.x = (startX + (targetX - startX) * f).toInt()
                    params.y = (startY + (targetY - startY) * f).toInt()
                    view?.let { b -> if (b.isAttachedToWindow) wm.updateViewLayout(b, params) }
                }
                start()
            }
        }

        fun snapTo(right: Boolean, y: Int, animate: Boolean, persist: Boolean = true) {
            val screen = screenSize()
            val (top, bottom) = safeInsets()
            onRight = right
            val maxY = (screen.y - bottom - bubbleHeight).coerceAtLeast(top)
            val targetY = y.coerceIn(top, maxY)
            if (persist) {
                if (second) Prefs.saveSecondBubbleY(ctx, targetY) else Prefs.saveBubble(ctx, right, targetY)
            }
            if (animate) {
                moveBubble(dockedX(right), targetY, animate = true)
                scheduleTuck()
            } else {
                main.removeCallbacks(tuckRunnable)
                moveBubble(restX(right), targetY, animate = false)
            }
        }

        private fun setNoLimits(on: Boolean) {
            val flag = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            params.flags = if (on) params.flags or flag else params.flags and flag.inv()
        }

        fun scheduleTuck() {
            main.removeCallbacks(tuckRunnable)
            if (Prefs.tuckBubble(ctx) && !isRectangleMode()) main.postDelayed(tuckRunnable, TUCK_DELAY_MS)
        }

        private fun tuckNow() {
            if (touching || menu != null || restY != null || view == null) return
            val target = restX(onRight)
            if (params.x != target) moveBubble(target, params.y, animate = true)
        }

        fun applySide() {
            if (view == null || touching) return
            val right = savedRight()
            if (right != onRight) snapTo(right, params.y, animate = true)
        }

        fun applyTuck() {
            val v = view ?: return
            val on = Prefs.tuckBubble(ctx) && !isRectangleMode()
            main.removeCallbacks(tuckRunnable)
            if (on) {
                setNoLimits(true)
                runCatching { wm.updateViewLayout(v, params) }
                scheduleTuck()
            } else if (menu == null && !touching) {
                moveBubble(dockedX(onRight), params.y, animate = false)
                setNoLimits(false)
                runCatching { wm.updateViewLayout(v, params) }
            } else {
                setNoLimits(false)
            }
        }

        override fun onTap() = perform(this, Prefs.tapAction(ctx), Stats.Kind.TAP, Prefs.tapApp(ctx))

        override fun onDoubleTap() =
            perform(this, Prefs.doubleTapAction(ctx), Stats.Kind.DOUBLE, Prefs.doubleTapApp(ctx))

        override fun onTouchStart() {
            touching = true
            main.removeCallbacks(tuckRunnable)
            val out = dockedX(onRight)
            if (Prefs.tuckBubble(ctx) && !isRectangleMode() && menu == null && params.x != out) {
                moveBubble(out, params.y, animate = true)
            }
        }

        override fun onTouchEnd() {
            touching = false
            scheduleTuck()
        }

        override fun onDragMove(rawX: Float, rawY: Float) {
            snapAnimator?.cancel()
            params.x = (rawX - bubbleWidth / 2f).toInt()
            params.y = (rawY - bubbleHeight / 2f).toInt()
            view?.let { wm.updateViewLayout(it, params) }
        }

        override fun onDragEnd(rawX: Float, rawY: Float) {
            imeRestY = null
            val right = rawX > screenSize().x / 2f
            snapTo(right = right, y = params.y, animate = true)
            if (second && Prefs.bubbleOnRight(ctx) == right) Prefs.setBubbleOnRight(ctx, !right)
        }

        override fun onMenuOpen(rawX: Float, rawY: Float) = showMenu(this)

        override fun onMenuMove(rawX: Float, rawY: Float) {
            if (menuOwner !== this) return
            if (menu?.updateFinger(rawX, rawY) == true) view?.tick()
        }

        override fun onMenuRelease(rawX: Float, rawY: Float) {
            if (menuOwner !== this) return
            val menuView = menu
            menuView?.updateFinger(rawX, rawY)
            menuView?.snoozeChoice?.let { choice ->
                removeMenu()
                snooze(choice)
                return
            }
            if (menuView != null && menuView.onSnoozeButton) {
                keepOpenForTap(menuView)
                return
            }
            if (menuView?.endSlider() == true) {
                removeMenu()
                return
            }
            val target = menuView?.selected
            if (menuView != null && target != null && target.isFolder) {
                menuView.openSelectedFolder()
                keepOpenForTap(menuView)
                return
            }
            removeMenu()
            target?.let { launch(it, Stats.Kind.DIAL) }
        }

        override fun onMenuCancel() {
            if (menuOwner === this) removeMenu()
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_MIN),
        )
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
    }

    private fun updateNotification() {
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val until = Prefs.snoozedUntil(this)
        val snoozed = until > System.currentTimeMillis()
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, HaloService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(
                if (snoozed) getString(R.string.notification_snoozed, formatTime(until))
                else getString(R.string.notification_text),
            )
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
        if (snoozed) {
            val wake = PendingIntent.getService(
                this, 2, Intent(this, HaloService::class.java).setAction(ACTION_WAKE), PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, getString(R.string.notification_wake), wake)
        }
        return builder.addAction(0, getString(R.string.notification_stop), stop).build()
    }

    companion object {
        const val KEY_TRIGGER_RECTANGLE = "trigger_rectangle"
        const val KEY_TRIGGER_WIDTH_DP = "trigger_width_dp"
        const val KEY_TRIGGER_HEIGHT_DP = "trigger_height_dp"
        const val KEY_TRIGGER_RADIUS_DP = "trigger_radius_dp"
        const val KEY_TRIGGER_OPACITY = "trigger_opacity"

        private const val CHANNEL_ID = "bubble"
        private const val APP_WATCH_MS = 1000L
        private const val TUCK_FRACTION = 0.5f
        private const val MIN_DIAL_SCALE = 0.5f
        private const val TUCK_DELAY_MS = 1500L
        private const val WIDE_SCREEN_DP = 600
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "com.yogeshpaliyal.halo.STOP"
        private const val ACTION_WAKE = "com.yogeshpaliyal.halo.WAKE"
        const val ACTION_AUDIO_ACCESS = "com.yogeshpaliyal.halo.AUDIO_ACCESS"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun start(context: Context, wake: Boolean = false) {
            if (wake) Prefs.clearSnooze(context)
            Prefs.setEnabled(context, true)
            ContextCompat.startForegroundService(context, Intent(context, HaloService::class.java))
        }

        fun stop(context: Context) {
            Prefs.setEnabled(context, false)
            Prefs.clearSnooze(context)
            context.stopService(Intent(context, HaloService::class.java))
        }
    }
}
