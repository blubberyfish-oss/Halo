package com.yogeshpaliyal.halo.data

import androidx.annotation.StringRes
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.overlay.ScreenOffService

/** What a tap or double tap on the bubble does. */
enum class TapAction(@StringRes val labelRes: Int, @StringRes val descriptionRes: Int) {
    PREVIOUS_APP(R.string.tap_previous, R.string.tap_previous_desc),
    SECOND_APP(R.string.tap_second, R.string.tap_second_desc),
    /** Opens one app (or quick action) the user picked for that gesture. */
    OPEN_APP(R.string.tap_open_app, R.string.tap_open_app_desc),
    OPEN_MENU(R.string.tap_menu, R.string.tap_menu_desc),
    /** Locks the phone, like the power button. Needs Android 9+ and Halo's accessibility service. */
    SCREEN_OFF(R.string.tap_screen_off, R.string.tap_screen_off_desc),
    NOTHING(R.string.tap_nothing, R.string.tap_nothing_desc),
    ;

    companion object {
        /** The choices this phone supports; screen off needs Android 9. */
        val available: List<TapAction>
            get() = entries.filter { it != SCREEN_OFF || ScreenOffService.isSupported }
    }
}

/** How long you hold the bubble before the menu opens. */
enum class HoldDelay(@StringRes val labelRes: Int, val millis: Long) {
    SHORT(R.string.delay_short, 200),
    MEDIUM(R.string.delay_medium, 280),
    LONG(R.string.delay_long, 400),
}

/** Size of the resting bubble. */
enum class BubbleSize(@StringRes val labelRes: Int, val dp: Int) {
    SMALL(R.string.size_small, 44),
    MEDIUM(R.string.size_medium, 52),
    LARGE(R.string.size_large, 62),
}

/** Size of the dial. Compact pulls the rings in for one-handed reach; the look stays the same. */
enum class DialSize(@StringRes val labelRes: Int, val scale: Float) {
    STANDARD(R.string.dial_size_standard, 1f),
    COMPACT(R.string.dial_size_compact, 0.8f),
}
