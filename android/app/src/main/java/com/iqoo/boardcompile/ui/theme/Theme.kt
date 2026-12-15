package com.iqoo.boardcompile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OriginLightColorScheme = lightColorScheme(
    primary = OriginNavyPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EDF5),
    onPrimaryContainer = OriginNavyPrimary,
    secondary = OriginTealVerified,
    onSecondary = Color.White,
    secondaryContainer = OriginTealTint,
    onSecondaryContainer = OriginTealVerified,
    tertiary = OriginNavyPrimary,
    onTertiary = Color.White,
    background = OriginCanvas,
    onBackground = OriginTextPrimary,
    surface = OriginCard,
    onSurface = OriginTextPrimary,
    surfaceVariant = OriginCanvas,
    onSurfaceVariant = OriginTextSecondary,
    outline = OriginHairline,
    outlineVariant = OriginHairline,
    error = OriginRedBug,
    onError = Color.White,
    errorContainer = OriginRedTint,
    onErrorContainer = Color(0xFF991B1B),
)

@Composable
fun BoardCompileTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = OriginLightColorScheme,
        typography = Typography,
        content = content,
    )
}

@Composable
fun BoardCompileIRTheme(
    content: @Composable () -> Unit,
) {
    BoardCompileTheme(content = content)
}
