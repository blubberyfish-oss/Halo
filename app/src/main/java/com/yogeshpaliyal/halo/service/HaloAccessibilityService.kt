package com.yogeshpaliyal.halo.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

class HaloAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        reportImeHeight()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            reportImeHeight()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        onImeHeightChanged?.invoke(0)
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun reportImeHeight() {
        val imeWindow = windows?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val height = if (imeWindow != null) {
            val rect = Rect()
            imeWindow.getBoundsInScreen(rect)
            rect.height().coerceAtLeast(0)
        } else {
            0
        }
        onImeHeightChanged?.invoke(height)
    }

    fun takeNativeScreenshot(onResult: ((Boolean) -> Unit)? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            onResult?.invoke(true)
        } else {
            onResult?.invoke(false)
        }
    }

    companion object {
        @Volatile
        var instance: HaloAccessibilityService? = null
            private set

        @Volatile
        var onImeHeightChanged: ((Int) -> Unit)? = null

        fun takeScreenshot() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                instance?.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
        }
    }
}
