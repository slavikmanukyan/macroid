package dev.macroid.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/** Maps the palette onto Material's slots so stock components match without per-call colors. */
private fun MacroidColors.toColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val fill = controlFill.compositeOver(card)
    fun wash(color: Color) = color.copy(alpha = 0.12f).compositeOver(card)
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = fill,
        onPrimaryContainer = text,
        inversePrimary = if (isDark) text else background,
        secondary = secondaryText,
        onSecondary = background,
        secondaryContainer = fill,
        onSecondaryContainer = text,
        tertiary = success,
        onTertiary = background,
        tertiaryContainer = wash(success),
        onTertiaryContainer = text,
        error = danger,
        onError = if (isDark) background else Color.White,
        errorContainer = wash(danger),
        onErrorContainer = text,
        background = background,
        onBackground = text,
        surface = background,
        onSurface = text,
        surfaceVariant = fill,
        onSurfaceVariant = secondaryText,
        surfaceTint = Color.Transparent,
        outline = text.copy(alpha = 0.32f).compositeOver(card),
        outlineVariant = text.copy(alpha = 0.14f).compositeOver(card),
        inverseSurface = if (isDark) Color(0xFF2E2E2E) else text,
        inverseOnSurface = if (isDark) text else background,
        surfaceDim = background,
        surfaceBright = raised,
        surfaceContainerLowest = if (isDark) Color(0xFF090909) else card,
        surfaceContainerLow = card,
        surfaceContainer = card,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = fill
    )
}

private val LightScheme = LightPalette.toColorScheme()
private val DarkScheme = DarkPalette.toColorScheme()

@Composable
fun MacroidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    CompositionLocalProvider(
        LocalMacroidColors provides palette,
        // Nested dark themes have no Surface of their own to set this.
        LocalContentColor provides palette.text
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = MacroidTypography,
            shapes = MacroidShapes,
            content = content
        )
    }
}
