package com.example.babysleep.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF454A86),
    onPrimary = Color.White,
    background = Color(0xFFF3F5FA),
    onBackground = Color(0xFF18213A),
    surface = Color.White,
    onSurface = Color(0xFF18213A),
    onSurfaceVariant = Color(0xFF515D76),
    secondaryContainer = Color(0xFFE6E8FF),
    onSecondaryContainer = Color(0xFF393E78),
    tertiaryContainer = Color(0xFFFFEBCB),
    onTertiaryContainer = Color(0xFF6B4C1D),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFC5C9FF),
    onPrimary = Color(0xFF262C5F),
    background = Color(0xFF111525),
    onBackground = Color(0xFFEDF0FC),
    surface = Color(0xFF1B2135),
    onSurface = Color(0xFFEDF0FC),
    onSurfaceVariant = Color(0xFFC3CAE1),
    secondaryContainer = Color(0xFF363B61),
    onSecondaryContainer = Color(0xFFE0E3FF),
    tertiaryContainer = Color(0xFF483922),
    onTertiaryContainer = Color(0xFFFBE3B1),
)

@Composable
fun BabySleepTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content,
    )
}
