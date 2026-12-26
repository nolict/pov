package com.pov.browser

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pov.browser.extensions.ExtensionTheme

/** Outside corners of cards and groups. */
val GroupShape = RoundedCornerShape(20.dp)

/** Corners where the parts of a group meet, [GROUP_GAP] apart. */
val InnerShape = RoundedCornerShape(4.dp)

/** Text fields, pictures and other small things inside a card. */
val SmallShape = RoundedCornerShape(12.dp)
val GROUP_GAP = 2.dp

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

/** The colors Android makes from the wallpaper; before Android 12 there are none, so Material's own. */
@Composable
fun systemColors(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return remember(context, dark) { systemColors(context, dark) }
}

fun systemColors(context: Context, dark: Boolean): ColorScheme = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> if (dark) darkColorScheme() else lightColorScheme()
    dark -> dynamicDarkColorScheme(context)
    else -> dynamicLightColorScheme(context)
}

@Composable
fun PovTheme(darkTheme: Boolean = isSystemInDarkTheme(), theme: ExtensionTheme? = null, content: @Composable () -> Unit) {
    val system = systemColors(darkTheme)
    MaterialTheme(
        colorScheme = remember(system, theme, darkTheme) { theme?.colors(darkTheme)?.on(system) ?: system },
        typography = PovTypography,
        content = content,
    )
}
