package dev.macroid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Everything the app is drawn with. Surfaces and controls are neutral; hue is
 * kept for state (connected, needs attention, failed), so it always means something.
 */
@Immutable
data class MacroidColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val raised: Color,
    val cardBorder: Color,
    val text: Color,
    val secondaryText: Color,
    val accent: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val divider: Color,
    val controlFill: Color,
    val selectedFill: Color,
    val switchOff: Color,
    val switchOffThumb: Color
)

internal val LightPalette = MacroidColors(
    isDark = false,
    background = Color(0xFFEFEFEF),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFFFFFFF),
    cardBorder = Color.Black.copy(alpha = 0.07f),
    text = Color(0xFF171717),
    secondaryText = Color(0xFF636363),
    accent = Color(0xFF171717),
    onAccent = Color(0xFFFAFAFA),
    success = Color(0xFF17884F),
    warning = Color(0xFFA86400),
    danger = Color(0xFFC93434),
    divider = Color.Black.copy(alpha = 0.06f),
    controlFill = Color.Black.copy(alpha = 0.05f),
    selectedFill = Color.White,
    switchOff = Color.Black.copy(alpha = 0.18f),
    switchOffThumb = Color.White
)

internal val DarkPalette = MacroidColors(
    isDark = true,
    background = Color(0xFF0D0D0D),
    card = Color(0xFF1A1A1A),
    raised = Color(0xFF242424),
    cardBorder = Color.Transparent,
    text = Color(0xFFF2F2F2),
    secondaryText = Color(0xFF999999),
    accent = Color(0xFFF2F2F2),
    onAccent = Color(0xFF171717),
    success = Color(0xFF3DD68C),
    warning = Color(0xFFF5A524),
    danger = Color(0xFFF87171),
    divider = Color.White.copy(alpha = 0.07f),
    controlFill = Color.White.copy(alpha = 0.07f),
    selectedFill = Color.White.copy(alpha = 0.13f),
    switchOff = Color.White.copy(alpha = 0.13f),
    switchOffThumb = Color(0xFF8E8E8E)
)

internal val LocalMacroidColors = staticCompositionLocalOf { DarkPalette }

val MaterialTheme.macroid: MacroidColors
    @Composable
    @ReadOnlyComposable
    get() = LocalMacroidColors.current
