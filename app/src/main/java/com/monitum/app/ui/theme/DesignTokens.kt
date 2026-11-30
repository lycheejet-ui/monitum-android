package com.monitum.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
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
    val success: Color,
    val successContainer: Color,
    val subtleBorder: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val brandTint: Color
)

val LightExtendedColors = MonitumExtendedColors(
    priorityUrgent = Color(0xFFA93830),
    priorityUrgentContainer = Color(0xFFF9E2DF),
    onPriorityUrgentContainer = Color(0xFF561511),
    priorityHigh = Color(0xFF8C6226),
    priorityHighContainer = Color(0xFFF6EAD4),
    onPriorityHighContainer = Color(0xFF472F0D),
    priorityNormal = Color(0xFF556E62),
    priorityNormalContainer = Color(0xFFEAEEE9),
    onPriorityNormalContainer = Color(0xFF232E28),
    priorityLow = Color(0xFF6B776F),
    priorityLowContainer = Color(0xFFF0F3EE),
    onPriorityLowContainer = Color(0xFF4B574F),
    overdue = Color(0xFFA93830),
    overdueContainer = Color(0xFFF9E2DF),
    success = Color(0xFF4A7358),
    successContainer = Color(0xFFDFEBE2),
    subtleBorder = Color(0xFFDCE2DC),
    cardSurface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFF0F3EE),
    brandTint = Color(0xFF7A9A82)
)

val DarkExtendedColors = MonitumExtendedColors(
    priorityUrgent = Color(0xFFE8A09A),
    priorityUrgentContainer = Color(0xFF69221D),
    onPriorityUrgentContainer = Color(0xFFFCE3E0),
    priorityHigh = Color(0xFFE0BC85),
    priorityHighContainer = Color(0xFF4F3B1B),
    onPriorityHighContainer = Color(0xFFF8E8CC),
    priorityNormal = Color(0xFFA5BBAA),
    priorityNormalContainer = Color(0xFF29332D),
    onPriorityNormalContainer = Color(0xFFE6EBE5),
    priorityLow = Color(0xFF9AA89D),
    priorityLowContainer = Color(0xFF232B26),
    onPriorityLowContainer = Color(0xFFC4CEC6),
    overdue = Color(0xFFE8A09A),
    overdueContainer = Color(0xFF5E221D),
    success = Color(0xFF9AC2A6),
    successContainer = Color(0xFF284231),
    subtleBorder = Color(0xFF333E37),
    cardSurface = Color(0xFF1E2622),
    elevatedSurface = Color(0xFF27312B),
    brandTint = Color(0xFFA5BBAA)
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
