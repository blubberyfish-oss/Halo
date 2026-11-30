package com.yogeshpaliyal.halo.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.yogeshpaliyal.halo.R

/**
 * Turns the screen off, the same way the power button does (so fingerprint and face unlock
 * keep working). Android only lets apps do that through an accessibility service, from
 * Android 9. This one subscribes to no events and can't read window content: it only
 * presses "lock screen" when the user picks the Screen off action.
 */
class ScreenOffService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: ScreenOffService? = null

        /** GLOBAL_ACTION_LOCK_SCREEN arrived in Android 9. */
        val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = ComponentName(context, ScreenOffService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /**
         * Locks the screen, or, when the service isn't turned on yet, explains why and opens
         * Accessibility settings so the user can turn it on.
         */
        fun turnOff(context: Context): Boolean {
            if (!isSupported) return false
            val service = instance
            if (service != null && service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) return true
            Toast.makeText(context, R.string.screen_off_enable, Toast.LENGTH_LONG).show()
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }
    }
}
