package com.monitum.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.monitum.app.data.preferences.TerminologyMode

object MonitumColors {
    val DeepSage = Color(0xFF556E62)
    val BrandSage = Color(0xFF7A9A82)
    val SlateBlue = Color(0xFF5D737E)
    val WarmBronze = Color(0xFF8C7254)
    val MutedClay = Color(0xFF8C5E58)
    val DuskPlum = Color(0xFF6B657C)

    val SwatchColors: List<Long> = listOf(
        0xFF556E62L,
        0xFF7A9A82L,
        0xFF5D737EL,
        0xFF8C7254L,
        0xFF8C5E58L,
        0xFF6B657CL
    )
}

private val SageIvoryLightColors = lightColorScheme(
    primary = Color(0xFF556E62),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDFE8E0),
    onPrimaryContainer = Color(0xFF1D2E25),
    secondary = Color(0xFF6B7D74),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6ECE7),
    onSecondaryContainer = Color(0xFF24332C),
    tertiary = Color(0xFF8C7254),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF3E8DA),
    onTertiaryContainer = Color(0xFF332515),
    background = Color(0xFFF5F5F0),
    onBackground = Color(0xFF232E28),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF232E28),
    surfaceVariant = Color(0xFFEAEEE9),
    onSurfaceVariant = Color(0xFF55625A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F8F4),
    surfaceContainer = Color(0xFFF0F3EE),
    surfaceContainerHigh = Color(0xFFE7ECE6),
    surfaceContainerHighest = Color(0xFFDFE5DD),
    outline = Color(0xFFC4CEC6),
    outlineVariant = Color(0xFFDCE2DC),
    error = Color(0xFFA93830),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9E2DF),
    onErrorContainer = Color(0xFF410E0B)
)

private val DeepForestSlateDarkColors = darkColorScheme(
    primary = Color(0xFFA5BBAA),
    onPrimary = Color(0xFF17271E),
    primaryContainer = Color(0xFF34473C),
    onPrimaryContainer = Color(0xFFE0EBE2),
    secondary = Color(0xFFB3C2B7),
    onSecondary = Color(0xFF1E2B24),
    secondaryContainer = Color(0xFF38463E),
    onSecondaryContainer = Color(0xFFDFE8E1),
    tertiary = Color(0xFFD5BE9E),
    onTertiary = Color(0xFF342614),
    tertiaryContainer = Color(0xFF4D3C27),
    onTertiaryContainer = Color(0xFFF3E8DA),
    background = Color(0xFF161C19),
    onBackground = Color(0xFFE6EBE5),
    surface = Color(0xFF1E2622),
    onSurface = Color(0xFFE6EBE5),
    surfaceVariant = Color(0xFF29332D),
    onSurfaceVariant = Color(0xFFADB9AE),
    surfaceContainerLowest = Color(0xFF121715),
    surfaceContainerLow = Color(0xFF1B221E),
    surfaceContainer = Color(0xFF212A25),
    surfaceContainerHigh = Color(0xFF2A342E),
    surfaceContainerHighest = Color(0xFF333F38),
    outline = Color(0xFF48544C),
    outlineVariant = Color(0xFF333E37),
    error = Color(0xFFE8A09A),
    onError = Color(0xFF561511),
    errorContainer = Color(0xFF7B2822),
    onErrorContainer = Color(0xFFFCE3E0)
)

private val MonitumTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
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
    val context = LocalContext.current
    val view = LocalView.current

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DeepForestSlateDarkColors
        else -> SageIvoryLightColors
    }

    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val terminology = resolveTerminology(terminologyMode, isEnglish)

    if (!view.isInEditMode) {
        SideEffect {
            val window = context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalTerminology provides terminology,
        LocalMonitumExtendedColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MonitumTypography,
            shapes = MonitumShapes,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
