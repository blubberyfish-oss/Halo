package com.yogeshpaliyal.halo.data

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.StringRes
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.service.HaloAccessibilityService

/**
 * Non-app items that can sit in the favourites ring.
 */
enum class QuickAction(val key: String, @StringRes val labelRes: Int) {
    FLASHLIGHT("action:flashlight", R.string.action_flashlight),
    VOLUME("action:volume", R.string.action_volume),
    PLAY_PAUSE("action:play_pause", R.string.action_play_pause),
    SCREENSHOT("action:screenshot", R.string.action_screenshot),
    AUTO_BRIGHTNESS("action:auto_brightness", R.string.action_auto_brightness),
    ;

    companion object {
        const val PREFIX = "action:"
        fun fromKey(key: String): QuickAction? = entries.firstOrNull { it.key == key }
    }
}

object QuickActions {
    private var torchCameraId: String? = null
    private var callbackRegistered = false

    /** Current torch state, kept in sync by the system callback (also catches Quick Settings changes). */
    @Volatile
    var torchOn = false
        private set

    fun iconRes(action: QuickAction): Int = when (action) {
        QuickAction.FLASHLIGHT -> if (torchOn) R.drawable.ic_action_flashlight_on else R.drawable.ic_action_flashlight
        QuickAction.VOLUME -> R.drawable.ic_action_volume
        QuickAction.PLAY_PAUSE -> R.drawable.ic_action_play_pause
        QuickAction.SCREENSHOT -> R.drawable.ic_action_screenshot
        QuickAction.AUTO_BRIGHTNESS -> R.drawable.ic_action_auto_brightness
    }

    fun isAvailable(context: Context, action: QuickAction): Boolean =
        action != QuickAction.FLASHLIGHT || torchCamera(context) != null

    fun perform(context: Context, action: QuickAction): Boolean = when (action) {
        QuickAction.FLASHLIGHT -> toggleTorch(context)
        QuickAction.VOLUME -> {
            // ADJUST_SAME + FLAG_SHOW_UI opens the system volume slider without changing anything.
            audio(context).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            true
        }
        QuickAction.PLAY_PAUSE -> {
            val am = audio(context)
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            true
        }
        QuickAction.SCREENSHOT -> {
            if (HaloAccessibilityService.instance == null) {
                Toast.makeText(
                    context,
                    "Enable 'Halo' under Downloaded Apps in Accessibility",
                    Toast.LENGTH_LONG
                ).show()
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                false
            } else {
                // 180ms delay lets Halo's radial menu close cleanly before snapping
                Handler(Looper.getMainLooper()).postDelayed({
                    HaloAccessibilityService.takeScreenshot()
                }, 180L)
                true
            }
        }
        QuickAction.AUTO_BRIGHTNESS -> toggleAutoBrightness(context)
    }

    private fun toggleAutoBrightness(context: Context): Boolean {
        if (!Settings.System.canWrite(context)) {
            Toast.makeText(
                context,
                "Allow 'Modify system settings' for Halo",
                Toast.LENGTH_LONG,
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        return runCatching {
            val isAuto = Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
            ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            val nextMode = if (isAuto) {
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            } else {
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            }
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                nextMode,
            )
            Toast.makeText(
                context,
                if (!isAuto) "Auto-Brightness: ON" else "Auto-Brightness: OFF",
                Toast.LENGTH_SHORT,
            ).show()
            true
        }.getOrDefault(false)
    }

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    private fun toggleTorch(context: Context): Boolean {
        val id = torchCamera(context) ?: return false
        return try {
            context.getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn)
            true
        } catch (_: CameraAccessException) {
            // Usually another app (like the camera) is holding the camera right now.
            Toast.makeText(context, R.string.flashlight_busy, Toast.LENGTH_SHORT).show()
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /** The back camera with a flash, and a one-time callback that keeps [torchOn] accurate. */
    private fun torchCamera(context: Context): String? {
        torchCameraId?.let { return it }
        val cm = context.applicationContext.getSystemService(CameraManager::class.java) ?: return null
        val id = runCatching {
            cm.cameraIdList.firstOrNull { cid ->
                val c = cm.getCameraCharacteristics(cid)
                c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        }.getOrNull() ?: return null
        torchCameraId = id
        if (!callbackRegistered) {
            callbackRegistered = true
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == id) torchOn = enabled
                }
            }, Handler(Looper.getMainLooper()))
        }
        return id
    }
}
