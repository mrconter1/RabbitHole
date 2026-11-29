package com.rabbithole.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF241300),
    primaryContainer = AmberDeep,
    onPrimaryContainer = AmberSoft,
    secondary = Moss,
    onSecondary = Color(0xFF0E2418),
    secondaryContainer = Color(0xFF23392D),
    onSecondaryContainer = Moss,
    background = InkBackground,
    onBackground = OnInk,
    surface = InkSurface,
    onSurface = OnInk,
    surfaceVariant = InkSurfaceVariant,
    onSurfaceVariant = OnInkMuted,
    outline = Color(0xFF4A4552),
    outlineVariant = Color(0xFF2E2A38),
)

private val LightColors = lightColorScheme(
    primary = AmberOnPaper,
    onPrimary = Color.White,
    primaryContainer = AmberContainerLight,
    onPrimaryContainer = Color(0xFF3D2200),
    secondary = Color(0xFF2F6B4E),
    background = PaperBackground,
    onBackground = OnPaper,
    surface = PaperSurface,
    onSurface = OnPaper,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = OnPaperMuted,
    outline = Color(0xFFB6AC9E),
    outlineVariant = Color(0xFFE0D8CB),
)

/** Soft, generous rounding across the app (cards, sheets, dialogs, fields). */
private val RabbitShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * @param themeMode 0 = follow system, 1 = light, 2 = dark. Dark is the app default.
 */
@Composable
fun RabbitholeTheme(
    themeMode: Int = 2,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = RabbitTypography,
        shapes = RabbitShapes,
    ) {
        // No stretch/glow when a list is pulled past its end, anywhere in the app.
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.LocalOverscrollConfiguration provides null,
            content = content,
        )
    }
}
