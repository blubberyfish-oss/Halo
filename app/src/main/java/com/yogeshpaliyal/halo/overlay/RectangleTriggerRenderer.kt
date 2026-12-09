package com.yogeshpaliyal.halo.overlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

data class TriggerAppearanceConfig(
    val isRectangle: Boolean = true,
    val widthDp: Float = 14f,
    val heightDp: Float = 84f,
    val cornerRadiusDp: Float = 7f,
    val opacity: Float = 0.55f,
    val accentColor: Int = Color.parseColor("#38BDF8"),
    val isDragHighlighted: Boolean = false
)

object RectangleTriggerRenderer {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    fun drawTrigger(
        canvas: Canvas,
        widthPx: Float,
        heightPx: Float,
        density: Float,
        config: TriggerAppearanceConfig
    ) {
        val effectiveAlpha = if (config.isDragHighlighted) {
            255
        } else {
            (config.opacity.coerceIn(0.05f, 1.0f) * 255).toInt()
        }

        fillPaint.color = config.accentColor
        fillPaint.alpha = effectiveAlpha

        strokePaint.color = if (config.isDragHighlighted) Color.WHITE else Color.argb(90, 255, 255, 255)
        strokePaint.strokeWidth = (if (config.isDragHighlighted) 2.5f else 1f) * density
        strokePaint.alpha = effectiveAlpha

        val inset = strokePaint.strokeWidth / 2f
        val rect = RectF(inset, inset, widthPx - inset, heightPx - inset)

        if (config.isRectangle) {
            val radiusPx = config.cornerRadiusDp * density
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
            canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
        } else {
            val cx = widthPx / 2f
            val cy = heightPx / 2f
            val r = (minOf(widthPx, heightPx) / 2f) - inset
            canvas.drawCircle(cx, cy, r, fillPaint)
            canvas.drawCircle(cx, cy, r, strokePaint)
        }
    }
}
