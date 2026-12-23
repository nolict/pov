package com.pov.browser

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

// Palet dari material-theme.com: Oceanic (dark) dan Lighter (light).
private val OceanicColors = darkColorScheme(
    primary = Color(0xFF4DB6AC),
    onPrimary = Color(0xFF00332E),
    primaryContainer = Color(0xFF005046),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF00332F),
    secondaryContainer = Color(0xFF32424A),
    onSecondaryContainer = Color(0xFFB0BEC5),
    tertiary = Color(0xFF82AAFF),
    onTertiary = Color(0xFF0A2A5C),
    tertiaryContainer = Color(0xFF2E3C43),
    onTertiaryContainer = Color(0xFFD6E3FF),
    error = Color(0xFFFF5370),
    onError = Color(0xFF3B0008),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF1E272C),
    onBackground = Color(0xFFEEFFFF),
    surface = Color(0xFF263238),
    onSurface = Color(0xFFEEFFFF),
    surfaceVariant = Color(0xFF32424A),
    onSurfaceVariant = Color(0xFFB0BEC5),
    outline = Color(0xFF546E7A),
    outlineVariant = Color(0xFF3A4B54),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFDCE7EA),
    inverseOnSurface = Color(0xFF1B2428),
    inversePrimary = Color(0xFF00695C),
    surfaceDim = Color(0xFF1E272C),
    surfaceBright = Color(0xFF3A4C56),
    surfaceContainerLowest = Color(0xFF172025),
    surfaceContainerLow = Color(0xFF1E272C),
    surfaceContainer = Color(0xFF263238),
    surfaceContainerHigh = Color(0xFF2E3C43),
    surfaceContainerHighest = Color(0xFF374955),
)

private val LighterColors = lightColorScheme(
    primary = Color(0xFF00897B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00332E),
    secondary = Color(0xFF546E7A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E4EA),
    onSecondaryContainer = Color(0xFF263238),
    tertiary = Color(0xFF6182B8),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD9E2FF),
    onTertiaryContainer = Color(0xFF001B3D),
    error = Color(0xFFE53935),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF263238),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF263238),
    surfaceVariant = Color(0xFFE7ECEF),
    onSurfaceVariant = Color(0xFF546E7A),
    outline = Color(0xFF94A7B0),
    outlineVariant = Color(0xFFD3E1E8),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2E3C43),
    inverseOnSurface = Color(0xFFEEFFFF),
    inversePrimary = Color(0xFF80CBC4),
    surfaceDim = Color(0xFFE0E4E7),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F4F5),
    surfaceContainer = Color(0xFFEEF0F2),
    surfaceContainerHigh = Color(0xFFE7ECEF),
    surfaceContainerHighest = Color(0xFFDFE4E8),
)

private val PovTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
    ),
)

@Composable
fun PovTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) OceanicColors else LighterColors,
        typography = PovTypography,
        content = content,
    )
}
