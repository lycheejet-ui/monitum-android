package com.monitum.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val InkPaperLightColors = lightColorScheme(
    primary = Color(0xFF1E3A5F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3F3),
    onPrimaryContainer = Color(0xFF0B223C),
    secondary = Color(0xFF8C6D3F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E4C9),
    onSecondaryContainer = Color(0xFF34240B),
    background = Color(0xFFF8F6F1),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFFFDF9),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEFECE4),
    onSurfaceVariant = Color(0xFF474B52),
    outline = Color(0xFFD0C9BC),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF)
)

private val InkPaperDarkColors = darkColorScheme(
    primary = Color(0xFF9BC4F0),
    onPrimary = Color(0xFF0A2540),
    primaryContainer = Color(0xFF1A3A5C),
    onPrimaryContainer = Color(0xFFD6E3F3),
    secondary = Color(0xFFDFC08A),
    onSecondary = Color(0xFF3B2A0E),
    secondaryContainer = Color(0xFF553F1A),
    onSecondaryContainer = Color(0xFFF5E5C8),
    background = Color(0xFF11161D),
    onBackground = Color(0xFFE6E4DE),
    surface = Color(0xFF181F29),
    onSurface = Color(0xFFE6E4DE),
    surfaceVariant = Color(0xFF232C38),
    onSurfaceVariant = Color(0xFFC2C6CE),
    outline = Color(0xFF3B4554),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410)
)

@Composable
fun MonitumTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> InkPaperDarkColors
        else -> InkPaperLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}
