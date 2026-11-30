package com.monitum.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class MonitumExtendedColors(
    val priorityUrgent: Color,
    val priorityUrgentContainer: Color,
    val onPriorityUrgentContainer: Color,
    val priorityHigh: Color,
    val priorityHighContainer: Color,
    val onPriorityHighContainer: Color,
    val priorityNormal: Color,
    val priorityNormalContainer: Color,
    val onPriorityNormalContainer: Color,
    val priorityLow: Color,
    val priorityLowContainer: Color,
    val onPriorityLowContainer: Color,
    val overdue: Color,
    val overdueContainer: Color,
    val pending: Color,
    val pendingContainer: Color,
    val synchronized: Color,
    val synchronizedContainer: Color,
    val success: Color,
    val successContainer: Color,
    val subtleBorder: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val brandTint: Color
)

/**
 * Derives palette-aware extended tokens from the active Material 3 ColorScheme while keeping
 * semantic status indicators (Overdue/Urgent terracotta, Important ochre, Completed sage)
 * distinct and accessible across all five curated MONITUM themes.
 */
fun createExtendedColors(
    scheme: ColorScheme,
    darkTheme: Boolean,
    seedColor: Color = scheme.primary
): MonitumExtendedColors = if (darkTheme) {
    MonitumExtendedColors(
        priorityUrgent = Color(0xFFE8A09A),
        priorityUrgentContainer = Color(0xFF69221D),
        onPriorityUrgentContainer = Color(0xFFFCE3E0),
        priorityHigh = Color(0xFFE0BC85),
        priorityHighContainer = Color(0xFF4F3B1B),
        onPriorityHighContainer = Color(0xFFF8E8CC),
        priorityNormal = scheme.primary,
        priorityNormalContainer = scheme.surfaceVariant,
        onPriorityNormalContainer = scheme.onSurface,
        priorityLow = scheme.onSurfaceVariant,
        priorityLowContainer = scheme.surfaceContainerLow,
        onPriorityLowContainer = scheme.onSurfaceVariant,
        overdue = Color(0xFFE8A09A),
        overdueContainer = Color(0xFF5E221D),
        pending = Color(0xFFE0B475),
        pendingContainer = Color(0xFF4A381D),
        synchronized = Color(0xFF94BE9F),
        synchronizedContainer = Color(0xFF233A2C),
        success = Color(0xFF9AC2A6),
        successContainer = Color(0xFF284231),
        subtleBorder = scheme.outlineVariant,
        cardSurface = scheme.surface,
        elevatedSurface = scheme.surfaceContainer,
        brandTint = seedColor
    )
} else {
    MonitumExtendedColors(
        priorityUrgent = Color(0xFFA63730),
        priorityUrgentContainer = Color(0xFFF9E2DF),
        onPriorityUrgentContainer = Color(0xFF4C1410),
        priorityHigh = Color(0xFF8A5F22),
        priorityHighContainer = Color(0xFFF6EAD4),
        onPriorityHighContainer = Color(0xFF472F0D),
        priorityNormal = scheme.primary,
        priorityNormalContainer = scheme.surfaceVariant,
        onPriorityNormalContainer = scheme.onSurface,
        priorityLow = scheme.onSurfaceVariant,
        priorityLowContainer = scheme.surfaceContainer,
        onPriorityLowContainer = scheme.onSurfaceVariant,
        overdue = Color(0xFFA63730),
        overdueContainer = Color(0xFFF9E2DF),
        pending = Color(0xFF7D531E),
        pendingContainer = Color(0xFFF6EAD7),
        synchronized = Color(0xFF395D47),
        synchronizedContainer = Color(0xFFE0ECE4),
        success = Color(0xFF446E53),
        successContainer = Color(0xFFDFEBE2),
        subtleBorder = scheme.outlineVariant,
        cardSurface = scheme.surface,
        elevatedSurface = scheme.surfaceContainer,
        brandTint = seedColor
    )
}

val LightExtendedColors = createExtendedColors(
    scheme = MonitumColorPalettes.AllPalettes.first().lightColorScheme,
    darkTheme = false,
    seedColor = MonitumColorPalettes.AllPalettes.first().seedColor
)

val DarkExtendedColors = createExtendedColors(
    scheme = MonitumColorPalettes.AllPalettes.first().darkColorScheme,
    darkTheme = true,
    seedColor = MonitumColorPalettes.AllPalettes.first().seedColor
)

val LocalMonitumExtendedColors = staticCompositionLocalOf { LightExtendedColors }

val MonitumShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object MonitumSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val cardPadding = 16.dp
    val screenHorizontal = 16.dp
}
