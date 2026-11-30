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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.monitum.app.data.preferences.TerminologyMode

object MonitumColors {
    val InkBlue = Color(0xFF1E3A5F)
    val BronzeGold = Color(0xFF8C6D3F)
    val SlateTeal = Color(0xFF4A6572)
    val ForestSage = Color(0xFF3E6B52)
    val Terracotta = Color(0xFF7B4B3A)
    val PlumInk = Color(0xFF5A4A6A)

    val UrgentRed = Color(0xFFB3261E)
    val HighAmber = Color(0xFFB26A00)
    val NormalBlue = Color(0xFF1E3A5F)
    val LowSlate = Color(0xFF6B7280)

    val SwatchColors: List<Long> = listOf(
        0xFF1E3A5FL,
        0xFF8C6D3FL,
        0xFF4A6572L,
        0xFF3E6B52L,
        0xFF7B4B3AL,
        0xFF5A4A6AL
    )
}

private val InkPaperLightColors = lightColorScheme(
    primary = Color(0xFF1E3A5F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3F3),
    onPrimaryContainer = Color(0xFF0B223C),
    secondary = Color(0xFF8C6D3F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E4C9),
    onSecondaryContainer = Color(0xFF34240B),
    tertiary = Color(0xFF3E6B52),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3E9DC),
    onTertiaryContainer = Color(0xFF123020),
    background = Color(0xFFF8F6F1),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFFFDF9),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEFECE4),
    onSurfaceVariant = Color(0xFF474B52),
    surfaceContainerLow = Color(0xFFF5F2EB),
    surfaceContainer = Color(0xFFEFECE4),
    surfaceContainerHigh = Color(0xFFE8E4DA),
    outline = Color(0xFFD0C9BC),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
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
    tertiary = Color(0xFFA0CFBA),
    onTertiary = Color(0xFF103524),
    tertiaryContainer = Color(0xFF254E3A),
    onTertiaryContainer = Color(0xFFD3E9DC),
    background = Color(0xFF11161D),
    onBackground = Color(0xFFE6E4DE),
    surface = Color(0xFF181F29),
    onSurface = Color(0xFFE6E4DE),
    surfaceVariant = Color(0xFF232C38),
    onSurfaceVariant = Color(0xFFC2C6CE),
    surfaceContainerLow = Color(0xFF161D26),
    surfaceContainer = Color(0xFF1D2632),
    surfaceContainerHigh = Color(0xFF263140),
    outline = Color(0xFF3B4554),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

private val MonitumTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun MonitumTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    terminologyMode: TerminologyMode = TerminologyMode.GENERAL,
    isEnglish: Boolean = false,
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

    val terminology = resolveTerminology(terminologyMode, isEnglish)

    CompositionLocalProvider(LocalTerminology provides terminology) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MonitumTypography,
            content = content
        )
    }
}
