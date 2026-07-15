package com.rabbithole.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val Color0E = androidx.compose.ui.graphics.Color(0xFF0E0F13)

private val DarkColors = darkColorScheme(
    primary = RabbitPrimary,
    onPrimary = Color0E,
    primaryContainer = RabbitPrimaryContainerDark,
    onPrimaryContainer = RabbitOnSurfaceDark,
    secondary = RabbitAccent,
    background = RabbitBackgroundDark,
    onBackground = RabbitOnSurfaceDark,
    surface = RabbitSurfaceDark,
    onSurface = RabbitOnSurfaceDark,
    surfaceVariant = RabbitSurfaceVariantDark,
    onSurfaceVariant = RabbitOnSurfaceVariantDark,
)

private val LightColors = lightColorScheme(
    primary = RabbitAccent,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = RabbitPrimaryContainerLight,
    onPrimaryContainer = RabbitOnSurfaceLight,
    secondary = RabbitPrimary,
    background = RabbitBackgroundLight,
    onBackground = RabbitOnSurfaceLight,
    surface = RabbitSurfaceLight,
    onSurface = RabbitOnSurfaceLight,
    surfaceVariant = RabbitSurfaceVariantLight,
    onSurfaceVariant = RabbitOnSurfaceVariantLight,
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
        content = content,
    )
}
