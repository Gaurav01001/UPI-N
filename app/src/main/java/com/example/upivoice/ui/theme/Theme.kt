package com.example.upivoice.ui.theme

// Theme — Material 3 color scheme, typography, and shapes. Large touch targets for shop use.

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F6D48),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA7F3D0),
    onPrimaryContainer = Color(0xFF002114),
    background = Color(0xFFF8FAF9),
    onBackground = Color(0xFF111815),
    surface = Color.White,
    onSurface = Color(0xFF111815),
    surfaceVariant = Color(0xFFE7ECE9),
    onSurfaceVariant = Color(0xFF424B47)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6EE7B7),
    onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF005136),
    onPrimaryContainer = Color(0xFFA7F3D0),
    background = Color(0xFF101412),
    onBackground = Color(0xFFE3E7E4),
    surface = Color(0xFF161B18),
    onSurface = Color(0xFFE3E7E4),
    surfaceVariant = Color(0xFF28302C),
    onSurfaceVariant = Color(0xFFBFC9C3)
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold
    ),
    bodyLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun UpiVoiceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
