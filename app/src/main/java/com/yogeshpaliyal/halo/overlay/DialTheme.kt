package com.yogeshpaliyal.halo.overlay

import androidx.annotation.StringRes
import com.yogeshpaliyal.halo.R

/** How the radial menu looks. */
enum class DialTheme(@StringRes val labelRes: Int) {
    CLASSIC(R.string.dial_classic),
    MATCH(R.string.dial_match),
    GLASS(R.string.dial_glass),
    NEON(R.string.dial_neon),
    DAYLIGHT(R.string.dial_daylight),
}

/**
 * The colours one theme resolves to. Shared by the real dial and the previews in settings.
 * [edgeOuter]/[edgeInner] are thin lines along the band's edges (0 = none); [edgeGlow] makes
 * them glow; [blur] asks Android to blur the screen behind the dial where supported.
 */
data class DialColors(
    val scrim: Int,
    val scrimAlpha: Int,
    val band: Int,
    val edgeOuter: Int = 0,
    val edgeInner: Int = 0,
    val edgeGlow: Boolean = false,
    val glow: Int,
    val pill: Int,
    val pillText: Int,
    val hintText: Int,
    val blur: Boolean = false,
) {
    companion object {
        fun of(theme: DialTheme, palette: BubblePalette): DialColors = when (theme) {
            DialTheme.CLASSIC -> DialColors(
                scrim = 0xFF000000.toInt(), scrimAlpha = 175,
                band = 0xE61E1B2E.toInt(),
                glow = 0x59B9A8FF,
                pill = 0xF2F1EDFF.toInt(), pillText = 0xFF14121F.toInt(), hintText = 0xFFFFFFFF.toInt(),
            )
            DialTheme.MATCH -> DialColors(
                scrim = 0xFF000000.toInt(), scrimAlpha = 160,
                // The bubble's own gradient ends, lightly see-through, so icons still read.
                band = withAlpha(palette.bottom, 0xEB),
                edgeOuter = withAlpha(palette.top, 0xCC),
                glow = withAlpha(palette.top, 0x80),
                pill = palette.top, pillText = palette.face, hintText = 0xFFFFFFFF.toInt(),
            )
            DialTheme.GLASS -> DialColors(
                scrim = 0xFF000000.toInt(), scrimAlpha = 115,
                band = 0x8A12141A.toInt(),
                edgeOuter = 0x38FFFFFF, edgeInner = 0x1FFFFFFF,
                glow = 0x4DFFFFFF,
                pill = 0xE61C1F26.toInt(), pillText = 0xFFFFFFFF.toInt(), hintText = 0xFFFFFFFF.toInt(),
                blur = true,
            )
            DialTheme.NEON -> DialColors(
                scrim = 0xFF000000.toInt(), scrimAlpha = 115,
                band = 0x8A12141A.toInt(),
                edgeOuter = 0x6606070A, edgeInner = 0x3306070A,
                glow = 0x33FFFFFF,
                pill = 0xE61C1F26.toInt(), pillText = 0xFFFFFFFF.toInt(), hintText = 0xFFFFFFFF.toInt(),
                blur = true,
            )
            DialTheme.DAYLIGHT -> DialColors(
                scrim = 0xFF000000.toInt(), scrimAlpha = 115,
                band = 0x8A12141A.toInt(),
                edgeOuter = 0x38FFFFFF, edgeInner = 0x1FFFFFFF,
                glow = 0x4DFFFFFF,
                pill = 0xE61C1F26.toInt(), pillText = 0xFFFFFFFF.toInt(), hintText = 0xFFFFFFFF.toInt(),
                blur = true,
            )
        }

        private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
    }
}
