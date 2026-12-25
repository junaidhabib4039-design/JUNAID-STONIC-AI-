package com.junaid.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StonicObsidian = Color(0xFF040806)
val StonicSurface = Color(0xFF0B1510)
val StonicSurfaceElevated = Color(0xFF102219)
val StonicEmerald = Color(0xFF10B981)
val StonicEmeraldBright = Color(0xFF34D399)
val StonicTextPrimary = Color(0xFFECFDF5)
val StonicTextMuted = Color(0xFF86EFAC)
val StonicCrimson = Color(0xFF9F1239)
val StonicMatteRed = Color(0xFF24070B)
val StonicMatteRedBorder = Color(0xFF7F1D1D)

private val JunaidDarkColors = darkColorScheme(
    primary = StonicEmerald,
    onPrimary = Color(0xFF031009),
    secondary = StonicEmeraldBright,
    background = StonicObsidian,
    onBackground = StonicTextPrimary,
    surface = StonicSurface,
    onSurface = StonicTextPrimary,
    surfaceVariant = StonicSurfaceElevated,
    outline = Color(0x3310B981),
    error = StonicCrimson
)

@Composable
fun JunaidTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JunaidDarkColors,
        content = content
    )
}
