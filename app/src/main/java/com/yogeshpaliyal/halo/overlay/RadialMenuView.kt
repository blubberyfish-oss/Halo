package com.yogeshpaliyal.halo.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.BatteryManager
import android.text.TextUtils
import android.text.TextPaint
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.data.AppEntry
import com.yogeshpaliyal.halo.data.AppRepository
import com.yogeshpaliyal.halo.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

@SuppressLint("ViewConstructor")
class RadialMenuView(
    context: Context,
    private val anchorScreenX: Float,
    private val anchorScreenY: Float,
    private val onRightEdge: Boolean,
    favorites: List<AppEntry>,
    recents: List<AppEntry>,
    private val badged: Set<String> = emptySet(),
    private val showBrightness: Boolean = true,
    private val showVolume: Boolean = true,
    private val volumeOnTop: Boolean = false,
    private val bottomInset: Int = 0,
    private val scale: Float = 1f,
) : View(context) {

    private class Ring(val items: List<AppEntry>, val radius: Float, val angles: FloatArray? = null)

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density * scale
    private fun px(v: Float) = v * density

    private val customPrefs = context.getSharedPreferences(AppRepository.CUSTOM_PREFS, Context.MODE_PRIVATE)
    private val showHubTime = customPrefs.getBoolean(KEY_HUB_SHOW_TIME, true)
    private val showHubDate = customPrefs.getBoolean(KEY_HUB_SHOW_DATE, true)
    private val showHubBattery = customPrefs.getBoolean(KEY_HUB_SHOW_BATTERY, true)

    private val iconSize = dp(ICON_DP)
    private val deadZone = px(52f)
    private val span = SPAN_DEG
    private val facing = if (onRightEdge) 180f else 0f
    private val dir = if (onRightEdge) -1f else 1f

    init {
        (favorites + recents).forEach { app -> app.icon; app.children.forEach { it.icon } }
    }

    private val favRing = favorites.takeIf { it.isNotEmpty() }?.let { Ring(it, dp(INNER_DP)) }
    private val recentRing = recents.takeIf { it.isNotEmpty() }
        ?.let { Ring(it, if (favRing == null) dp(soloRingDp(it.size)) else dp(OUTER_DP)) }
    private var rings: List<Ring> = listOfNotNull(favRing, recentRing)

    private val extent = when {
        favRing != null && (recentRing != null || favorites.any { it.isFolder }) -> dp(OUTER_DP)
        favRing != null -> dp(INNER_DP)
        recentRing != null -> recentRing.radius
        else -> 0f
    }

    // --- brightness and volume sliders ---------------------------------------------------

    private enum class Slider { BRIGHTNESS, VOLUME }

    private val topSlider = if (volumeOnTop) Slider.VOLUME else Slider.BRIGHTNESS
    private val bottomSlider = if (volumeOnTop) Slider.BRIGHTNESS else Slider.VOLUME

    private val sliders = buildList {
        if (showBrightness) add(Slider.BRIGHTNESS)
        if (showVolume) add(Slider.VOLUME)
    }

    private val sliderTrack = dp(SLIDER_TRACK_DP)
    private val sliderRadiusMax = (if (extent > 0f) extent else dp(INNER_DP)) + dp(SLIDER_GAP_DP)
    private val sliderRadiusRest = when {
        recentRing != null -> sliderRadiusMax
        favRing != null -> favRing.radius + dp(SLIDER_GAP_DP)
        else -> sliderRadiusMax
    }
    private val sliderRadius: Float
        get() = if (openFolder == null) sliderRadiusRest
        else sliderRadiusRest + (sliderRadiusMax - sliderRadiusRest) * folderProgress.coerceIn(0f, 1f)
    private val sliderZone: Float
        get() = sliderRadius - sliderTrack / 2f - dp(12f)
    private val brightnessAllowed = SystemControls.canWriteBrightness(context)
    private var brightness = if (brightnessAllowed) SystemControls.brightness(context) else 0f
    private var volume = SystemControls.volume(context)
    private var brightnessLevel = -1
    private var volumeIndex = -1
    private var activeSlider: Slider? = null
    private var sliderStep = -1
    private var sliderBefore = 0f

    var onBrightnessLocked: (() -> Unit)? = null
    var onVolumeBlocked: ((Int) -> Unit)? = null
    private var volumeBlockedReported = false

    private fun applyVolume(index: Int) {
        if (SystemControls.setVolumeIndex(context, index)) return
        if (volumeBlockedReported) return
        volumeBlockedReported = true
        onVolumeBlocked?.invoke(index)
    }

    private var openFolder: AppEntry? = null
    private var folderSlot = -1
    private var folderProgress = 1f
    private var folderAnim: ValueAnimator? = null
    private val openFolderLater = Runnable { if (selRing == 0 && selSlot >= 0) openFolderAt(selSlot) }

    var selected: AppEntry? = null
        private set
    private var selRing = -1
    private var selSlot = -1

    var onPick: ((AppEntry?) -> Unit)? = null
    private var touchOutside = false

    private var progress = 0f
    private val screenLoc = IntArray(2)
    private var fingerX = anchorScreenX
    private var fingerY = anchorScreenY

    private val theme = run {
        BubblePalette.refresh(context)
        DialColors.of(Prefs.dialTheme(context), Prefs.bubblePalette(context))
    }
    private val bandAlpha = Color.alpha(theme.band)
    private val scrim = Paint().apply { color = theme.scrim }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = iconSize + dp(18f)
        color = theme.band
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(if (theme.edgeGlow) 2f else 1.5f)
    }
    private val hubFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = theme.band
    }
    private val hubPrimaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.hintText
        textSize = dp(16f)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val hubSecondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.hintText
        textSize = dp(10.5f)
        textAlign = Paint.Align.CENTER
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFF5A5F") }
    private val badgeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.glow }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.pill }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.pillText
        textSize = px(14f)
        isFakeBoldText = true
    }
    private val hint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.hintText
        textSize = px(15f)
        textAlign = Paint.Align.CENTER
    }
    private val sliderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val brightnessIcon = context.getDrawable(R.drawable.ic_slider_brightness)!!.mutate()
    private val volumeIcon = context.getDrawable(R.drawable.ic_slider_volume)!!.mutate()
    private val mutedIcon = context.getDrawable(R.drawable.ic_slider_volume_off)!!.mutate()
    private var muteHover = false
    private val sliderIconSize = dp(18f)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.pill }
    private val thumbRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.band }
    private val thumbText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.pillText
        textSize = dp(10f)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val offLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2f)
    }
    private val snoozeText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = px(13f)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val arcRect = RectF()
    private val pillRect = RectF()

    private var anim: ValueAnimator? = null

    fun show() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun dismiss(onEnd: () -> Unit) {
        onPick = null
        onSnoozePick = null
        anim?.cancel()
        var done = false
        val finish = { if (!done) { done = true; onEnd() } }
        anim = ValueAnimator.ofFloat(progress.coerceIn(0f, 1f), 0f).apply {
            duration = 160
            interpolator = AccelerateInterpolator(1.4f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finish()
                override fun onAnimationCancel(animation: Animator) = finish()
            })
            start()
        }
    }

    fun updateFinger(rawX: Float, rawY: Float): Boolean {
        fingerX = rawX
        fingerY = rawY
        trackSnooze(rawX, rawY)?.let { return it }
        val onMute = showVolume && laidOut && activeSlider == null && onMuteButton(rawX, rawY)
        if (onMute != muteHover) {
            muteHover = onMute
            invalidate()
            if (onMute) {
                removeCallbacks(openFolderLater)
                selRing = -1
                selSlot = -1
                selected = null
                return true
            }
        }
        if (onMute) return false
        trackSlider(rawX, rawY)?.let { tick ->
            removeCallbacks(openFolderLater)
            selRing = -1
            selSlot = -1
            selected = null
            invalidate()
            return tick
        }
        var (ring, slot) = hitTest(rawX, rawY)
        if (openFolder != null && ring == 0 && slot != folderSlot) {
            closeFolder()
            val again = hitTest(rawX, rawY)
            ring = again.first
            slot = again.second
        }
        val changed = ring != selRing || slot != selSlot
        selRing = ring
        selSlot = slot
        selected = if (ring >= 0) rings[ring].items[slot] else null
        if (changed) {
            removeCallbacks(openFolderLater)
            val sel = selected
            if (ring == 0 && sel != null && sel.isFolder && openFolder?.key != sel.key) {
                postDelayed(openFolderLater, FOLDER_DWELL_MS)
            }
            invalidate()
        }
        return changed && selected != null
    }

    private fun trackSlider(rawX: Float, rawY: Float): Boolean? {
        if (!laidOut) return null
        getLocationOnScreen(screenLoc)
        val dx = rawX - screenLoc[0] - centerX()
        val dy = rawY - screenLoc[1] - centerY()
        val dist = hypot(dx, dy)
        val u = spanPos(dx, dy)
        var s = activeSlider
        if (s != null && dist < sliderZone - dp(SLIDER_RELEASE_DP)) s = null
        if (s == null) {
            if (dist < sliderZone || u < -SLIDER_SLACK || u > 1f + SLIDER_SLACK) {
                activeSlider = null
                return null
            }
            s = (if (u < 0.5f) topSlider else bottomSlider).takeIf { it in sliders }
            if (s == null) {
                activeSlider = null
                return null
            }
        }
        val grabbed = s != activeSlider
        if (grabbed) sliderBefore = if (s == Slider.BRIGHTNESS) brightness else volume
        activeSlider = s
        val (lo, hi) = sliderRange(s)
        val value = ((hi - u.coerceIn(lo, hi)) / (hi - lo)).coerceIn(0f, 1f)
        val step: Int
        when (s) {
            Slider.BRIGHTNESS -> {
                if (!brightnessAllowed) return grabbed
                brightness = value
                val level = SystemControls.brightnessLevel(value)
                if (level != brightnessLevel) {
                    brightnessLevel = level
                    SystemControls.setBrightnessLevel(context, level)
                }
                step = (value * 20f).toInt()
            }
            Slider.VOLUME -> {
                volume = value
                val index = SystemControls.volumeIndex(context, value)
                if (index != volumeIndex) {
                    volumeIndex = index
                    applyVolume(index)
                }
                step = index
            }
        }
        val ticked = grabbed || step != sliderStep
        sliderStep = step
        return ticked
    }

    fun endSlider(): Boolean {
        if (muteHover) {
            muteHover = false
            toggleMute()
            invalidate()
            return true
        }
        val s = activeSlider ?: return false
        activeSlider = null
        sliderStep = -1
        invalidate()
        if (s == Slider.BRIGHTNESS && !brightnessAllowed) onBrightnessLocked?.invoke()
        return true
    }

    private val laidOut: Boolean get() = width > 0 && height > 0

    private fun toggleMute() {
        val target = if (volume > 0f) {
            SystemControls.volumeBeforeMute = volume
            0f
        } else {
            SystemControls.volumeBeforeMute.takeIf { it > 0f } ?: 0.5f
        }
        volume = target
        volumeIndex = SystemControls.volumeIndex(context, target)
        applyVolume(volumeIndex)
        if (Prefs.haptics(context)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun tipIconSpan(r: Float): Float =
        Math.toDegrees(((sliderTrack + dp(3f)) / r).toDouble()).toFloat() / span

    private fun mutePoint(r: Float, cx: Float, cy: Float): Pair<Float, Float> {
        val (lo, hi) = sliderRange(Slider.VOLUME)
        val tip = if (volumeOnTop) lo + capSpan(r) - tipIconSpan(r) else hi - capSpan(r) + tipIconSpan(r)
        val ang = Math.toRadians(spanAngle(tip).toDouble())
        return (cx + r * cos(ang).toFloat()) to (cy + r * sin(ang).toFloat())
    }

    private fun onMuteButton(rawX: Float, rawY: Float): Boolean {
        getLocationOnScreen(screenLoc)
        val (mx, my) = mutePoint(sliderRadius, centerX(), centerY())
        return hypot(rawX - screenLoc[0] - mx, rawY - screenLoc[1] - my) < sliderTrack * 0.9f
    }

    // --- snooze -----------------------------------------------------------------------------

    private val snoozeChoices = SnoozeChoice.entries
    private val snoozeButtonR = px(SNOOZE_BUTTON_DP)
    private val snoozeFanR = px(SNOOZE_FAN_DP)
    private val snoozeOptionR = px(SNOOZE_OPTION_DP)
    private val snoozeIcon = context.getDrawable(R.drawable.ic_snooze)!!.mutate()
    private var snoozeOpen = false
    private var snoozeProgress = 0f
    private var snoozeAnim: ValueAnimator? = null
    private var snoozeSel = -1

    var onSnoozeButton = false
        private set

    val snoozeChoice: SnoozeChoice?
        get() = snoozeChoices.getOrNull(snoozeSel)

    var onSnoozePick: ((SnoozeChoice) -> Unit)? = null

    private fun snoozeX(): Float = width / 2f
    private fun snoozeY(): Float = height - bottomInset - px(SNOOZE_BOTTOM_DP)

    private fun snoozeAngle(i: Int): Float {
        val n = snoozeChoices.size
        return 270f - SNOOZE_ARC_DEG / 2f + i * SNOOZE_ARC_DEG / (n - 1)
    }

    private fun trackSnooze(rawX: Float, rawY: Float): Boolean? {
        if (!laidOut) return null
        getLocationOnScreen(screenLoc)
        val dx = rawX - screenLoc[0] - snoozeX()
        val dy = rawY - screenLoc[1] - snoozeY()
        val d = hypot(dx, dy)
        val onButton = d < snoozeButtonR + px(10f)
        if (!snoozeOpen) {
            if (!onButton) return null
            openSnooze()
            onSnoozeButton = true
            return true
        }
        if (d > snoozeFanR + snoozeOptionR + px(SNOOZE_LEAVE_DP)) {
            closeSnooze()
            return null
        }
        onSnoozeButton = onButton
        var best = -1
        var bestDist = Float.MAX_VALUE
        if (!onButton) {
            snoozeChoices.indices.forEach { i ->
                val a = Math.toRadians(snoozeAngle(i).toDouble())
                val od = hypot(dx - snoozeFanR * cos(a).toFloat(), dy - snoozeFanR * sin(a).toFloat())
                if (od < bestDist) {
                    bestDist = od
                    best = i
                }
            }
            val reach = snoozeOptionR + if (onPick != null) px(6f) else px(18f)
            if (bestDist > reach) best = -1
        }
        val changed = best != snoozeSel
        snoozeSel = best
        if (changed) invalidate()
        return changed && best >= 0
    }

    private fun openSnooze() {
        activeSlider?.let { s ->
            when (s) {
                Slider.BRIGHTNESS -> if (brightnessAllowed) {
                    brightness = sliderBefore
                    brightnessLevel = SystemControls.brightnessLevel(sliderBefore)
                    SystemControls.setBrightnessLevel(context, brightnessLevel)
                }
                Slider.VOLUME -> {
                    volume = sliderBefore
                    volumeIndex = SystemControls.volumeIndex(context, sliderBefore)
                    SystemControls.setVolumeIndex(context, volumeIndex)
                }
            }
        }
        activeSlider = null
        sliderStep = -1
        muteHover = false
        removeCallbacks(openFolderLater)
        selRing = -1
        selSlot = -1
        selected = null
        snoozeOpen = true
        snoozeSel = -1
        animateSnooze(1f)
    }

    private fun closeSnooze() {
        snoozeOpen = false
        snoozeSel = -1
        onSnoozeButton = false
        animateSnooze(0f)
    }

    private fun animateSnooze(to: Float) {
        snoozeAnim?.cancel()
        snoozeAnim = ValueAnimator.ofFloat(snoozeProgress, to).apply {
            duration = if (to > 0f) 200 else 140
            interpolator = if (to > 0f) OvershootInterpolator(1.3f) else AccelerateInterpolator()
            addUpdateListener {
                snoozeProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    fun openSelectedFolder() {
        if (selRing == 0 && selSlot >= 0) openFolderAt(selSlot)
    }

    fun openFolderAt(slot: Int) {
        val inner = favRing ?: return
        val folder = inner.items.getOrNull(slot)?.takeIf { it.isFolder && it.children.isNotEmpty() } ?: return
        removeCallbacks(openFolderLater)
        if (openFolder?.key == folder.key) return
        val outerR = dp(OUTER_DP)
        val n = folder.children.size
        val step = Math.toDegrees(((iconSize + dp(16f)) / outerR).toDouble()).toFloat()
        val total = (n - 1) * step
        val base = slotAngle(slot, inner.items.size)
        val lo = facing - span / 2f + total / 2f
        val hi = facing + span / 2f - total / 2f
        val c = if (lo <= hi) base.coerceIn(lo, hi) else facing
        val angles = FloatArray(n) { i -> c + dir * (-total / 2f + i * step) }
        openFolder = folder
        folderSlot = slot
        rings = listOf(inner, Ring(folder.children, outerR, angles))
        if (Prefs.haptics(context)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        folderAnim?.cancel()
        folderAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                folderProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    private fun closeFolder() {
        removeCallbacks(openFolderLater)
        folderAnim?.cancel()
        openFolder = null
        folderSlot = -1
        folderProgress = 1f
        rings = listOfNotNull(favRing, recentRing)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(openFolderLater)
        folderAnim?.cancel()
        snoozeAnim?.cancel()
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pick = onPick ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchOutside = isOutsideDial(event.rawX, event.rawY)
        }
        if (touchOutside) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                touchOutside = false
                onPick = null
                pick(null)
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                if (updateFinger(event.rawX, event.rawY) && Prefs.haptics(context)) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            MotionEvent.ACTION_UP -> {
                updateFinger(event.rawX, event.rawY)
                if (snoozeOpen) {
                    val choice = snoozeChoice
                    if (choice != null) {
                        val cb = onSnoozePick
                        onPick = null
                        onSnoozePick = null
                        cb?.invoke(choice) ?: pick(null)
                        return true
                    }
                    if (onSnoozeButton) return true
                }
                if (endSlider()) return true
                val sel = selected
                if (sel != null && sel.isFolder) {
                    openFolderAt(selSlot)
                    return true
                }
                onPick = null
                pick(sel)
            }
            MotionEvent.ACTION_CANCEL -> {
                activeSlider = null
                muteHover = false
                onSnoozePick = null
                onPick = null
                pick(null)
            }
        }
        return true
    }

    private fun isOutsideDial(rawX: Float, rawY: Float): Boolean {
        if (!laidOut || snoozeOpen) return false
        getLocationOnScreen(screenLoc)
        val lx = rawX - screenLoc[0]
        val ly = rawY - screenLoc[1]
        if (hypot(lx - snoozeX(), ly - snoozeY()) < snoozeButtonR + px(10f)) return false
        val rings = extent + iconSize
        val outer = if (sliders.isEmpty()) rings else maxOf(rings, sliderRadius + sliderTrack)
        return hypot(lx - centerX(), ly - centerY()) > outer + dp(OUTSIDE_SLACK_DP)
    }

    // --- geometry -------------------------------------------------------------------------

    private fun centerX(): Float = anchorScreenX - screenLoc[0]

    private fun centerY(): Float {
        val outer = if (sliders.isEmpty()) extent + iconSize else maxOf(extent + iconSize, sliderRadiusMax + sliderTrack)
        val y = anchorScreenY - screenLoc[1]
        return if (height <= 2 * outer) height / 2f else y.coerceIn(outer, height - outer)
    }

    private fun angleOf(ring: Ring, slot: Int): Float =
        ring.angles?.get(slot) ?: slotAngle(slot, ring.items.size)

    private fun slotAngle(slot: Int, count: Int): Float {
        val step = span / count
        return facing + dir * (-span / 2f + (slot + 0.5f) * step)
    }

    private fun spanAngle(u: Float): Float = facing + dir * (-span / 2f + u * span)

    private fun spanPos(dx: Float, dy: Float): Float {
        var rel = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() - facing
        while (rel < -180f) rel += 360f
        while (rel >= 180f) rel -= 360f
        return (dir * rel + span / 2f) / span
    }

    private fun sliderRange(s: Slider): Pair<Float, Float> = when (s) {
        topSlider -> 0f to 0.5f - SLIDER_SPLIT
        else -> 0.5f + SLIDER_SPLIT to 1f
    }

    private fun hitTest(rawX: Float, rawY: Float): Pair<Int, Int> {
        if (rings.isEmpty()) return -1 to -1
        getLocationOnScreen(screenLoc)
        val dx = rawX - screenLoc[0] - centerX()
        val dy = rawY - screenLoc[1] - centerY()
        val dist = hypot(dx, dy)
        if (dist < deadZone) return -1 to -1

        val ringIndex = if (rings.size == 1) 0 else {
            val boundary = (rings[0].radius + rings[1].radius) / 2f
            if (dist < boundary) 0 else 1
        }
        val ring = rings[ringIndex]

        var rel = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() - facing
        while (rel < -180f) rel += 360f
        while (rel >= 180f) rel -= 360f
        if (kotlin.math.abs(rel) > span / 2f + 20f) return -1 to -1

        val slot = ring.angles?.let { angles ->
            val a = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            var best = -1
            var bestDiff = Float.MAX_VALUE
            angles.forEachIndexed { i, ang ->
                var d = a - ang
                while (d < -180f) d += 360f
                while (d >= 180f) d -= 360f
                if (kotlin.math.abs(d) < bestDiff) {
                    bestDiff = kotlin.math.abs(d)
                    best = i
                }
            }
            val half = Math.toDegrees(((iconSize + dp(16f)) / ring.radius).toDouble()).toFloat() / 2f
            if (bestDiff > half + 6f) return -1 to -1
            best
        } ?: run {
            val step = span / ring.items.size
            floor((dir * rel + span / 2f) / step).toInt().coerceIn(0, ring.items.lastIndex)
        }

        if (onPick != null) {
            val a = Math.toRadians(angleOf(ring, slot).toDouble())
            val ix = ring.radius * kotlin.math.cos(a).toFloat()
            val iy = ring.radius * kotlin.math.sin(a).toFloat()
            if (hypot(dx - ix, dy - iy) > iconSize * 0.9f) return -1 to -1
        }
        return ringIndex to slot
    }

    // --- drawing --------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(screenLoc)
        val p = progress.coerceIn(0f, 1.2f)
        val fade = progress.coerceIn(0f, 1f)
        scrim.alpha = (fade * theme.scrimAlpha).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)
        drawDial(canvas, p, fade)
        drawSnooze(canvas, p, fade)
    }

    private fun drawDial(canvas: Canvas, p: Float, fade: Float) {
        val cx = centerX()
        val cy = centerY()

        drawSliders(canvas, cx, cy, p, fade)
        drawCenterHub(canvas, cx, cy, p, fade)

        if (rings.isEmpty()) {
            hint.alpha = (fade * 255).toInt()
            canvas.drawText(context.getString(R.string.menu_empty_hint), width / 2f, cy, hint)
            drawSliderLabel(canvas, cx, cy, p)
            return
        }

        rings.forEach { ring ->
            val angles = ring.angles
            if (angles == null) {
                val r = ring.radius * (0.55f + 0.45f * p)
                arcRect.set(cx - r, cy - r, cx + r, cy + r)
                band.alpha = (fade * bandAlpha).toInt()
                canvas.drawArc(arcRect, facing - span / 2f - 4f, span + 8f, false, band)
                drawEdges(canvas, cx, cy, r, facing - span / 2f - 4f, span + 8f, fade)
            } else {
                val r = folderRadius(ring) * (0.55f + 0.45f * p)
                val half = Math.toDegrees(((iconSize + dp(16f)) / ring.radius).toDouble()).toFloat() / 2f
                val start = angles.min() - half + 4f
                arcRect.set(cx - r, cy - r, cx + r, cy + r)
                val folderFade = fade * folderProgress.coerceIn(0f, 1f)
                band.alpha = (folderFade * bandAlpha).toInt()
                canvas.drawArc(arcRect, start, angles.max() - angles.min() + 2 * half - 8f, false, band)
                drawEdges(canvas, cx, cy, r, start, angles.max() - angles.min() + 2 * half - 8f, folderFade)
            }
        }

        var selCenterX = 0f
        var selCenterY = 0f
        rings.forEachIndexed { ri, ring ->
            val folderRing = ring.angles != null
            val r = (if (folderRing) folderRadius(ring) else ring.radius) * (0.55f + 0.45f * p)
            val ringFade = if (folderRing) fade * folderProgress.coerceIn(0f, 1f) else fade
            ring.items.forEachIndexed { si, app ->
                val a = Math.toRadians(angleOf(ring, si).toDouble())
                val x = cx + r * cos(a).toFloat()
                val y = cy + r * sin(a).toFloat()
                val isSelected = ri == selRing && si == selSlot
                val size = iconSize * (if (isSelected) 1.3f else 1f) * ringFade
                if (ri == 0 && si == folderSlot && !isSelected) {
                    canvas.drawCircle(x, y, size * 0.66f, glow)
                }
                if (isSelected) {
                    canvas.drawCircle(x, y, size * 0.72f, glow)
                    selCenterX = x
                    selCenterY = y
                }
                val half = (size / 2f).toInt()
                app.icon.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
                app.icon.alpha = (ringFade * if (app.available) 255 else 100).toInt()
                app.icon.draw(canvas)
                val dot = app.key in badged || app.children.any { it.key in badged }
                if (dot && ringFade > 0.5f) {
                    val bx = x + size * 0.36f
                    val by = y - size * 0.36f
                    canvas.drawCircle(bx, by, size * 0.15f, badgeRim)
                    canvas.drawCircle(bx, by, size * 0.11f, badgePaint)
                }
            }
        }

        selected?.let { drawLabel(canvas, it.label, selCenterX, selCenterY) }
        drawSliderLabel(canvas, cx, cy, p)
    }

    /** Concentric partial-circle hub at (cx, cy) displaying toggled time/date/battery info. */
    private fun drawCenterHub(canvas: Canvas, cx: Float, cy: Float, p: Float, fade: Float) {
        if (!showHubTime && !showHubDate && !showHubBattery) return
        val r = dp(HUB_RADIUS_DP) * (0.55f + 0.45f * p)
        if (r <= 0f) return

        hubFill.alpha = (fade * maxOf(bandAlpha, 210)).toInt()
        canvas.drawCircle(cx, cy, r, hubFill)
        drawRing(canvas, cx, cy, r, fade)

        val now = Date()
        val lines = mutableListOf<Pair<String, Boolean>>()
        if (showHubTime) {
            lines += DateFormat.getTimeFormat(context).format(now) to true
        }
        if (showHubDate) {
            lines += SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now) to false
        }
        if (showHubBattery) {
            val bm = context.getSystemService(BatteryManager::class.java)
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            if (pct != null) {
                lines += "$pct%" to (!showHubTime && !showHubDate)
            }
        }
        if (lines.isEmpty()) return

        // Shift text center slightly toward the open side so nothing clips at the screen edge.
        val textCenterX = if (onRightEdge) cx - r * 0.44f else cx + r * 0.44f
        val maxTextWidth = r * 0.92f
        val lineGap = dp(15f)
        val totalHeight = (lines.size - 1) * lineGap
        var y = cy - totalHeight / 2f

        for ((text, isPrimary) in lines) {
            val paint = if (isPrimary) hubPrimaryPaint else hubSecondaryPaint
            val baseSize = if (isPrimary) dp(15f) else dp(10.5f)
            paint.textSize = baseSize
            val w = paint.measureText(text)
            if (w > maxTextWidth) paint.textSize = baseSize * maxTextWidth / w
            paint.alpha = (fade * if (isPrimary) 255 else 215).toInt()
            val baseline = y - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(text, textCenterX, baseline, paint)
            y += lineGap
        }
    }

    private fun sliderDrawRadius(p: Float) = sliderRadius * (0.55f + 0.45f * p)

    private fun capSpan(r: Float) = Math.toDegrees((sliderTrack / 2f / r).toDouble()).toFloat() / span

    private fun sliderPoint(s: Slider, r: Float, cx: Float, cy: Float): Pair<Float, Float> {
        val (lo, hi) = sliderRange(s)
        val cap = capSpan(r)
        val a = lo + cap
        val b = hi - cap
        val value = if (s == Slider.BRIGHTNESS) brightness else volume
        val ang = Math.toRadians(spanAngle(b - (b - a) * value).toDouble())
        return (cx + r * cos(ang).toFloat()) to (cy + r * sin(ang).toFloat())
    }

    private fun drawSpanArc(canvas: Canvas, cx: Float, cy: Float, r: Float, from: Float, to: Float, paint: Paint) {
        val x = spanAngle(from)
        val y = spanAngle(to)
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arcRect, minOf(x, y), kotlin.math.abs(x - y).coerceAtLeast(0.1f), false, paint)
    }

    private fun drawSliders(canvas: Canvas, cx: Float, cy: Float, p: Float, fade: Float) {
        val r = sliderDrawRadius(p)
        val cap = capSpan(r)
        for (s in sliders) {
            val (lo, hi) = sliderRange(s)
            val a = lo + cap
            val b = hi - cap
            val locked = s == Slider.BRIGHTNESS && !brightnessAllowed
            val value = if (s == Slider.BRIGHTNESS) brightness else volume

            sliderPaint.strokeWidth = sliderTrack
            sliderPaint.color = theme.band
            sliderPaint.alpha = (fade * bandAlpha * if (locked) 0.35f else 1f).toInt()
            drawSpanArc(canvas, cx, cy, r, a, b, sliderPaint)
            if (!locked) {
                val sa = spanAngle(a)
                val sb = spanAngle(b)
                drawEdges(canvas, cx, cy, r, minOf(sa, sb), kotlin.math.abs(sa - sb), fade, sliderTrack / 2f)

                val fillEnd = b - (b - a) * value
                sliderPaint.strokeWidth = sliderTrack - dp(8f)
                sliderPaint.color = theme.pill
                sliderPaint.alpha = (fade * if (s == activeSlider) 255 else 220).toInt()
                drawSpanArc(canvas, cx, cy, r, b, fillEnd, sliderPaint)

                val (tx, ty) = sliderPoint(s, r, cx, cy)
                if (s == activeSlider) canvas.drawCircle(tx, ty, sliderTrack * 0.8f, glow)
                thumbPaint.alpha = (fade * 255).toInt()
                canvas.drawCircle(tx, ty, sliderTrack / 2f + dp(2f), thumbRim)
                canvas.drawCircle(tx, ty, sliderTrack / 2f, thumbPaint)
                thumbText.alpha = (fade * 255).toInt()
                canvas.drawText(
                    (value * 100).roundToInt().toString(),
                    tx,
                    ty - (thumbText.descent() + thumbText.ascent()) / 2f,
                    thumbText,
                )
            }

            val tip = if (s == topSlider) a - tipIconSpan(r) else b + tipIconSpan(r)
            val ang = Math.toRadians(spanAngle(tip).toDouble())
            val ix = cx + r * cos(ang).toFloat()
            val iy = cy + r * sin(ang).toFloat()
            if (s == Slider.VOLUME) {
                if (muteHover) canvas.drawCircle(ix, iy, sliderTrack * 0.8f, glow)
                sliderPaint.style = Paint.Style.FILL
                sliderPaint.color = theme.band
                sliderPaint.alpha = (fade * bandAlpha).toInt()
                canvas.drawCircle(ix, iy, sliderTrack / 2f, sliderPaint)
                sliderPaint.style = Paint.Style.STROKE
            }
            val icon = when {
                s == Slider.BRIGHTNESS -> brightnessIcon
                volume <= 0f -> mutedIcon
                else -> volumeIcon
            }
            val half = (sliderIconSize / 2f).toInt()
            icon.setBounds(ix.toInt() - half, iy.toInt() - half, ix.toInt() + half, iy.toInt() + half)
            icon.setTint(theme.hintText)
            icon.alpha = (fade * if (locked) 100 else 255).toInt()
            icon.draw(canvas)
            if (locked) {
                offLine.color = theme.hintText
                offLine.alpha = (fade * 160).toInt()
                canvas.drawLine(ix - half, iy + half, ix + half, iy - half, offLine)
            }
        }
    }

    private fun drawSliderLabel(canvas: Canvas, cx: Float, cy: Float, p: Float) {
        if (muteHover) {
            val (mx, my) = mutePoint(sliderDrawRadius(p), cx, cy)
            drawLabel(canvas, context.getString(if (volume > 0f) R.string.slider_mute else R.string.slider_unmute), mx, my)
            return
        }
        val s = activeSlider ?: return
        val (x, y) = sliderPoint(s, sliderDrawRadius(p), cx, cy)
        val text = when {
            s == Slider.BRIGHTNESS && !brightnessAllowed -> context.getString(
                if (onPick != null) R.string.slider_brightness_locked_tap else R.string.slider_brightness_locked,
            )
            s == Slider.BRIGHTNESS -> context.getString(R.string.slider_brightness, (brightness * 100).toInt())
            else -> context.getString(R.string.slider_volume, (volume * 100).toInt())
        }
        drawLabel(canvas, text, x, y)
    }

    private fun drawSnooze(canvas: Canvas, p: Float, fade: Float) {
        val sx = snoozeX()
        val sy = snoozeY()
        val open = snoozeProgress.coerceIn(0f, 1f)
        if (open > 0f) {
            scrim.alpha = (fade * open * theme.scrimAlpha * 0.8f).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)
        }

        val br = snoozeButtonR * (0.55f + 0.45f * p)
        if (onSnoozeButton || (snoozeOpen && snoozeSel < 0)) canvas.drawCircle(sx, sy, br * 1.3f, glow)
        sliderPaint.style = Paint.Style.FILL
        sliderPaint.color = theme.band
        sliderPaint.alpha = (fade * maxOf(bandAlpha, 200)).toInt()
        canvas.drawCircle(sx, sy, br, sliderPaint)
        sliderPaint.style = Paint.Style.STROKE
        drawRing(canvas, sx, sy, br, fade)
        val half = (px(18f) * 0.65f).toInt()
        snoozeIcon.setBounds(sx.toInt() - half, sy.toInt() - half, sx.toInt() + half, sy.toInt() + half)
        snoozeIcon.setTint(theme.hintText)
        snoozeIcon.alpha = (fade * 255).toInt()
        snoozeIcon.draw(canvas)

        if (snoozeProgress <= 0f) return
        val r = snoozeFanR * snoozeProgress
        snoozeChoices.forEachIndexed { i, choice ->
            val a = Math.toRadians(snoozeAngle(i).toDouble())
            val x = sx + r * cos(a).toFloat()
            val y = sy + r * sin(a).toFloat()
            val selectedHere = i == snoozeSel
            val optR = snoozeOptionR * (if (selectedHere) 1.2f else 1f) * open
            if (selectedHere) canvas.drawCircle(x, y, optR * 1.3f, glow)
            sliderPaint.style = Paint.Style.FILL
            sliderPaint.color = if (selectedHere) theme.pill else theme.band
            sliderPaint.alpha = (fade * open * if (selectedHere) 255 else maxOf(bandAlpha, 220)).toInt()
            canvas.drawCircle(x, y, optR, sliderPaint)
            sliderPaint.style = Paint.Style.STROKE
            if (!selectedHere) drawRing(canvas, x, y, optR, fade * open)
            snoozeText.color = if (selectedHere) theme.pillText else theme.hintText
            snoozeText.alpha = (fade * open * 255).toInt()
            val word = context.getString(choice.short)
            snoozeText.textSize = px(13f)
            val fit = optR * 1.6f
            val w = snoozeText.measureText(word)
            if (w > fit) snoozeText.textSize = px(13f) * fit / w
            canvas.drawText(
                word,
                x,
                y - (snoozeText.descent() + snoozeText.ascent()) / 2f,
                snoozeText,
            )
        }
        val text = context.getString(snoozeChoice?.long ?: R.string.snooze_title)
        drawCenteredLabel(canvas, text, sx, sy - r - snoozeOptionR * 1.2f - px(28f), open)
    }

    private fun drawRing(canvas: Canvas, x: Float, y: Float, r: Float, fade: Float) {
        val color = theme.edgeOuter.takeIf { it != 0 } ?: return
        edge.color = color
        edge.alpha = (fade * Color.alpha(color)).toInt()
        edge.clearShadowLayer()
        canvas.drawCircle(x, y, r, edge)
    }

    private fun drawCenteredLabel(canvas: Canvas, text: String, cx: Float, cy: Float, fade: Float) {
        val pad = px(10f)
        val name = TextUtils.ellipsize(text, label, width * 0.8f, TextUtils.TruncateAt.END).toString()
        val w = label.measureText(name) + pad * 2
        val h = label.textSize + pad * 1.4f
        val x = (cx - w / 2f).coerceIn(px(8f), width - w - px(8f))
        val y = cy - h / 2f
        pillRect.set(x, y, x + w, y + h)
        pill.alpha = (fade * Color.alpha(theme.pill)).toInt()
        canvas.drawRoundRect(pillRect, h / 2f, h / 2f, pill)
        pill.alpha = Color.alpha(theme.pill)
        label.alpha = (fade * 255).toInt()
        canvas.drawText(name, x + pad, y + h / 2f - (label.descent() + label.ascent()) / 2f, label)
        label.alpha = 255
    }

    private fun drawEdges(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        start: Float,
        sweep: Float,
        fade: Float,
        half: Float = band.strokeWidth / 2f,
    ) {
        for ((color, rr) in listOf(theme.edgeOuter to r + half, theme.edgeInner to r - half)) {
            if (color == 0 || rr <= 0f) continue
            edge.color = color
            edge.alpha = (fade * Color.alpha(color)).toInt()
            if (theme.edgeGlow) edge.setShadowLayer(dp(7f), 0f, 0f, color) else edge.clearShadowLayer()
            arcRect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            canvas.drawArc(arcRect, start, sweep, false, edge)
        }
    }

    private fun folderRadius(ring: Ring): Float {
        val inner = favRing?.radius ?: ring.radius
        return inner + (ring.radius - inner) * folderProgress
    }

    private fun drawLabel(canvas: Canvas, text: String, iconX: Float, iconY: Float) {
        val pad = px(10f)
        val name = TextUtils.ellipsize(text, label, width * 0.5f, TextUtils.TruncateAt.END).toString()
        val w = label.measureText(name) + pad * 2
        val h = label.textSize + pad * 1.4f
        val gap = iconSize * 0.75f + px(8f)
        val left = if (onRightEdge) iconX - gap - w else iconX + gap
        val x = left.coerceIn(px(8f), width - w - px(8f))
        val y = iconY - h / 2f
        pillRect.set(x, y, x + w, y + h)
        canvas.drawRoundRect(pillRect, h / 2f, h / 2f, pill)
        canvas.drawText(name, x + pad, y + h / 2f - (label.descent() + label.ascent()) / 2f, label)
    }

    companion object {
        const val KEY_HUB_SHOW_TIME = "hub_show_time"
        const val KEY_HUB_SHOW_DATE = "hub_show_date"
        const val KEY_HUB_SHOW_BATTERY = "hub_show_battery"

        private const val HUB_RADIUS_DP = 56f
        private const val INNER_DP = 122f
        private const val OUTER_DP = 208f
        private const val ICON_DP = 46f
        private const val SPAN_DEG = 160f
        private const val ICON_GAP_DP = 12f
        private const val FOLDER_DWELL_MS = 280L
        private const val SLIDER_TRACK_DP = 30f
        private const val SLIDER_GAP_DP = 58f
        private const val SLIDER_SPLIT = 0.02f
        private const val SLIDER_SLACK = 0.08f
        private const val SLIDER_RELEASE_DP = 28f
        private const val OUTSIDE_SLACK_DP = 16f
        private const val SNOOZE_BUTTON_DP = 26f
        private const val SNOOZE_BOTTOM_DP = 64f
        private const val SNOOZE_FAN_DP = 92f
        private const val SNOOZE_OPTION_DP = 24f
        private const val SNOOZE_ARC_DEG = 150f
        private const val SNOOZE_LEAVE_DP = 36f

        private fun soloRingDp(count: Int): Float =
            maxOf(INNER_DP, count * (ICON_DP + ICON_GAP_DP) / Math.toRadians(SPAN_DEG.toDouble()).toFloat())

        fun halfExtentPx(
            context: Context,
            hasFavorites: Boolean,
            hasRecents: Boolean,
            hasSliders: Boolean = true,
            scale: Float = 1f,
        ): Float {
            val outer = when {
                hasFavorites && hasRecents -> OUTER_DP
                hasFavorites -> INNER_DP
                hasRecents -> soloRingDp(Prefs.MAX_RECENTS)
                else -> 0f
            }
            val slider = (if (outer > 0f) outer else INNER_DP) + SLIDER_GAP_DP + SLIDER_TRACK_DP
            return maxOf(outer + ICON_DP, if (hasSliders) slider else 0f) * scale * context.resources.displayMetrics.density
        }
    }
}
