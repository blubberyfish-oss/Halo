package com.yogeshpaliyal.halo.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.PowerManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.yogeshpaliyal.halo.data.AppRepository
import com.yogeshpaliyal.halo.data.CustomAvatar
import com.yogeshpaliyal.halo.data.Prefs
import com.yogeshpaliyal.halo.data.TapAction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Floating trigger view supporting both a customizable edge rectangle handle and Halo's
 * classic character circle.
 *
 * Option A Gesture Split:
 * - Touch + slide (> touchSlop): immediately opens the radial menu.
 * - Touch + hold stationary: unlocks drag/reposition mode with haptic feedback.
 * - Quick tap / double tap: runs the configured tap actions.
 */
@SuppressLint("ViewConstructor")
class BubbleView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onTap()
        fun onDoubleTap()
        fun onDragMove(rawX: Float, rawY: Float)
        fun onDragEnd(rawX: Float, rawY: Float)
        fun onMenuOpen(rawX: Float, rawY: Float)
        fun onMenuMove(rawX: Float, rawY: Float)
        fun onMenuRelease(rawX: Float, rawY: Float)
        fun onMenuCancel()
        fun onTouchStart() {}
        fun onTouchEnd() {}
    }

    private enum class State { IDLE, PRESSED, DRAGGING, MENU }

    private var state = State.IDLE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var prevX = 0f
    private var prevY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var holdX = 0f
    private var holdY = 0f
    private var holdDelay = 420L
    private val stillRadius = touchSlop * STILL_FRACTION

    private fun customPrefs() = context.getSharedPreferences(AppRepository.CUSTOM_PREFS, Context.MODE_PRIVATE)
    private fun isRectangleMode(): Boolean = customPrefs().getBoolean(HaloService.KEY_TRIGGER_RECTANGLE, true)
    private fun restingOpacity(): Float =
        if (isRectangleMode()) customPrefs().getFloat(HaloService.KEY_TRIGGER_OPACITY, 0.55f)
        else Prefs.bubbleOpacity(context)

    private val renderer = BubbleRenderer().apply {
        BubblePalette.refresh(context)
        palette = Prefs.bubblePalette(context)
        character = Prefs.bubbleCharacter(context)
        customImage = CustomAvatar.load(context)
        accessory = Prefs.bubbleAccessory(context)
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFF5A5F") }
    private val badgeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF14121F") }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arc = android.graphics.RectF()

    var badge = false
        set(value) {
            if (field != value) {
                val arrived = value && !field
                field = value
                invalidate()
                if (arrived && reactionsOn() && state == State.IDLE && !hidden) celebrate()
            }
        }

    // --- Motion state -----------------------------------------------------------------------

    private var scaleXf = 1f
    private var scaleYf = 1f
    private var tilt = 0f
    private var spin = 0f
    private var offX = 0f
    private var offY = 0f
    private var ring = 0f
    private var ringBurst = -1f

    private var motion: ValueAnimator? = null
    private var holdAnim: ValueAnimator? = null

    /** Stationary long-press unlocks Drag mode instead of opening the menu. */
    private val longPressDrag = Runnable {
        if (state == State.PRESSED) {
            state = State.DRAGGING
            stopHoldRing()
            setMood(BubbleRenderer.Mood.NORMAL)
            haptic(HapticFeedbackConstants.LONG_PRESS)
            scaleXf = 1.06f
            scaleYf = 1.02f
            invalidate()
        }
    }

    init {
        alpha = restingOpacity()
    }

    override fun onDraw(canvas: Canvas) {
        if (isRectangleMode()) {
            val prefs = customPrefs()
            val config = TriggerAppearanceConfig(
                isRectangle = true,
                widthDp = prefs.getFloat(HaloService.KEY_TRIGGER_WIDTH_DP, 14f),
                heightDp = prefs.getFloat(HaloService.KEY_TRIGGER_HEIGHT_DP, 84f),
                cornerRadiusDp = prefs.getFloat(HaloService.KEY_TRIGGER_RADIUS_DP, 7f),
                opacity = if (state != State.IDLE) 1f else prefs.getFloat(HaloService.KEY_TRIGGER_OPACITY, 0.55f),
                accentColor = ringColor(),
                isDragHighlighted = (state == State.DRAGGING),
            )
            RectangleTriggerRenderer.drawTrigger(
                canvas = canvas,
                widthPx = width.toFloat(),
                heightPx = height.toFloat(),
                density = resources.displayMetrics.density,
                config = config,
            )
            if (badge) {
                val r = (3.5f * resources.displayMetrics.density).coerceAtMost(width / 3f)
                val bx = width / 2f
                val by = r + 3f * resources.displayMetrics.density
                canvas.drawCircle(bx, by, r * 1.3f, badgeRim)
                canvas.drawCircle(bx, by, r, badgePaint)
            }
            return
        }

        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        val art = r * ART_SCALE

        if (ring > 0f || ringBurst >= 0f) {
            ringPaint.color = ringColor()
            ringPaint.strokeWidth = r * 0.07f
            if (ringBurst >= 0f) {
                val rr = r * 0.9f * (1f + 0.1f * ringBurst)
                ringPaint.alpha = ((1f - ringBurst) * 255).toInt()
                canvas.drawCircle(cx, cy, rr, ringPaint)
            } else {
                val rr = r * 0.9f
                arc.set(cx - rr, cy - rr, cx + rr, cy + rr)
                ringPaint.alpha = 255
                canvas.drawArc(arc, -90f, 360f * ring, false, ringPaint)
            }
        }

        canvas.save()
        canvas.translate(offX * r, offY * r)
        canvas.rotate(tilt + spin, cx, cy)
        canvas.scale(scaleXf, scaleYf, cx, cy)
        renderer.draw(canvas, cx, cy, art)
        if (badge) {
            val bx = cx + art * 0.62f
            val by = cy - art * 0.62f
            canvas.drawCircle(bx, by, art * 0.26f, badgeRim)
            canvas.drawCircle(bx, by, art * 0.19f, badgePaint)
        }
        canvas.restore()
    }

    private fun ringColor(): Int = when (renderer.palette) {
        BubblePalette.MIDNIGHT -> renderer.palette.accent
        BubblePalette.MONO -> 0xFF8A8A8A.toInt()
        else -> renderer.palette.bottom
    }

    private val singleTap = Runnable {
        tapPending = false
        haptic(HapticFeedbackConstants.VIRTUAL_KEY)
        if (!isRectangleMode()) hop()
        listener.onTap()
    }
    private var tapPending = false
    private var secondTap = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        prevX = lastX
        prevY = lastY
        lastX = event.rawX
        lastY = event.rawY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                listener.onTouchStart()
                setMood(BubbleRenderer.Mood.PRESSED)
                secondTap = tapPending
                if (tapPending) {
                    removeCallbacks(singleTap)
                    tapPending = false
                }
                state = State.PRESSED
                downX = event.rawX
                downY = event.rawY
                alpha = 1f
                invalidate()
                if (!isRectangleMode()) squish()
                holdDelay = Prefs.holdDelay(context).millis.coerceAtLeast(350L)
                restartHold(event.rawX, event.rawY)
            }

            MotionEvent.ACTION_MOVE -> when (state) {
                State.PRESSED -> {
                    val dist = hypot(event.rawX - downX, event.rawY - downY)
                    if (dist > touchSlop) {
                        // Option A: Touch + slide immediately opens the radial menu
                        removeCallbacks(longPressDrag)
                        stopHoldRing()
                        state = State.MENU
                        setMood(BubbleRenderer.Mood.HAPPY)
                        haptic(HapticFeedbackConstants.LONG_PRESS)
                        if (!isRectangleMode()) popOpen()
                        listener.onMenuOpen(downX, downY)
                        listener.onMenuMove(event.rawX, event.rawY)
                    } else if (hypot(event.rawX - holdX, event.rawY - holdY) > stillRadius) {
                        restartHold(event.rawX, event.rawY)
                    }
                }
                State.DRAGGING -> {
                    if (!isRectangleMode()) {
                        val dx = event.rawX - prevX
                        lookAt(dx, event.rawY - prevY)
                        tilt = tilt * 0.7f + (dx * 0.9f).coerceIn(-16f, 16f) * 0.3f
                        scaleXf = 1.04f
                        scaleYf = 0.97f
                        invalidate()
                    }
                    listener.onDragMove(event.rawX, event.rawY)
                }
                State.MENU -> listener.onMenuMove(event.rawX, event.rawY)
                State.IDLE -> Unit
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressDrag)
                stopHoldRing()
                when (state) {
                    State
