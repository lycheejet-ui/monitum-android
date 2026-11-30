package com.monitum.app

import androidx.compose.ui.graphics.Color
import com.monitum.app.ui.theme.MonitumColorPalettes
import com.monitum.app.ui.theme.createExtendedColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class MonitumThemeContrastTest {

    @Test
    fun allTenThemeAndModeCombinations_meetWcagAaContrastRatios() {
        MonitumColorPalettes.AllPalettes.forEach { spec ->
            listOf(false to spec.lightColorScheme, true to spec.darkColorScheme).forEach { (isDark, scheme) ->
                val mode = if (isDark) "Dark" else "Light"
                val label = "${spec.displayNameEn}($mode)"

                val textPairs = listOf(
                    "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
                    "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
                    "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary),
                    "onSecondaryContainer/secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
                    "onTertiary/tertiary" to (scheme.onTertiary to scheme.tertiary),
                    "onTertiaryContainer/tertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
                    "onBackground/background" to (scheme.onBackground to scheme.background),
                    "onSurface/surface" to (scheme.onSurface to scheme.surface),
                    "onSurfaceVariant/surface" to (scheme.onSurfaceVariant to scheme.surface),
                    "onSurfaceVariant/surfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant),
                    "onSurface/surfaceContainerLow" to (scheme.onSurface to scheme.surfaceContainerLow),
                    "onSurface/surfaceContainerHigh" to (scheme.onSurface to scheme.surfaceContainerHigh),
                    "onError/error" to (scheme.onError to scheme.error),
                    "onErrorContainer/errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
                    "inverseOnSurface/inverseSurface" to (scheme.inverseOnSurface to scheme.inverseSurface)
                )

                textPairs.forEach { (pairName, colors) ->
                    val ratio = contrastRatio(colors.first, colors.second)
                    assertTrue(
                        "$label $pairName failed WCAG AA (>=4.5): got $ratio",
                        ratio >= 4.5
                    )
                }

                val ext = createExtendedColors(scheme, isDark, spec.seedColor)
                val extPairs = listOf(
                    "onPriorityUrgentContainer/priorityUrgentContainer" to (ext.onPriorityUrgentContainer to ext.priorityUrgentContainer),
                    "onPriorityHighContainer/priorityHighContainer" to (ext.onPriorityHighContainer to ext.priorityHighContainer),
                    "onPriorityNormalContainer/priorityNormalContainer" to (ext.onPriorityNormalContainer to ext.priorityNormalContainer),
                    "pending/pendingContainer" to (ext.pending to ext.pendingContainer),
                    "synchronized/synchronizedContainer" to (ext.synchronized to ext.synchronizedContainer)
                )
                extPairs.forEach { (pairName, colors) ->
                    val ratio = contrastRatio(colors.first, colors.second)
                    assertTrue(
                        "$label $pairName failed WCAG AA (>=4.5): got $ratio",
                        ratio >= 4.5
                    )
                }
            }
        }
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun channel(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
