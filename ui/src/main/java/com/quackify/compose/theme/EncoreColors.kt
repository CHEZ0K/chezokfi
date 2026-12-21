package com.quackify.compose.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 */
object EncoreColors {
    val Green = Color(0xFF1DB954)
    val GreenLight = Color(0xFF1ED760)
    val GreenDark = Color(0xFF169C46)

    val PureBlack = Color(0xFF000000)

    // The static dark-gray defaults: what the dynamic properties below fall
    // back to while Pure Black Mode is off.
    private val DarkBackground = Color(0xFF121212)
    private val DarkSurface = Color(0xFF181818)

    /**
     * The app background. Reads Pure Black Mode as live state, so flipping
     * the toggle re-renders every surface that paints with it: #000000 with
     * the mode on (AMOLED pixels fully off), the standard gray otherwise.
     */
    val Background: Color
        @Composable
        @ReadOnlyComposable
        get() = if (ThemeOptions.pureBlack) PureBlack else DarkBackground

    /** Section surface on top of the background; black too under Pure Black Mode. */
    val Surface: Color
        @Composable
        @ReadOnlyComposable
        get() = if (ThemeOptions.pureBlack) PureBlack else DarkSurface

    // The static card tones: what non-composable readers (state defaults,
    // color math) keep using when the dynamic properties cannot be read.
    val CardGray = Color(0xFF282828)            // gray_15: Floating mini-player, elevated cards
    val CardElevatedGray = Color(0xFF333333)    // gray_20: Dialogs, sheets, bottom navigation

    /** Card surface; black under Pure Black Mode so cards, sheets and menus follow the background. */
    val Card: Color
        @Composable
        @ReadOnlyComposable
        get() = if (ThemeOptions.pureBlack) PureBlack else CardGray

    /** Elevated card surface; black under Pure Black Mode like [Card]. */
    val CardElevated: Color
        @Composable
        @ReadOnlyComposable
        get() = if (ThemeOptions.pureBlack) PureBlack else CardElevatedGray

    val Divider = Color(0xFF535353)         // gray_30: Subtle separators, outlines
    val Outline = Color(0x33FFFFFF)         // 20% white outline

    val TextPrimary = Color(0xFFFFFFFF)     // High-emphasis white
    val TextSecondary = Color(0xFFB3B3B3)   // gray_70: Subdued artist/metadata text
    val TextDisabled = Color(0xFF7F7F7F)    // gray_50: Disabled/placeholder text

    val Error = Color(0xFFE91429)
    val Beta = Color(0xFFFFD54F)
    val HeartActive = Color(0xFF1DB954)
    val ProgressBarBackground = Color(0x33FFFFFF)
    val ScrubberThumb = Color(0xFFFFFFFF)
}

@Immutable
data class EncoreColorScheme(
    val background: Color = Color(0xFF121212),
    val surface: Color = Color(0xFF181818),
    val card: Color = EncoreColors.CardGray,
    val cardElevated: Color = EncoreColors.CardElevatedGray,
    val primary: Color = EncoreColors.Green,
    val onPrimary: Color = EncoreColors.PureBlack,
    val textPrimary: Color = EncoreColors.TextPrimary,
    val textSecondary: Color = EncoreColors.TextSecondary,
    val divider: Color = EncoreColors.Divider,
    val error: Color = EncoreColors.Error
)
