package com.zoya.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF07080D)
val SurfaceElevated = Color(0xFF11131D)
val HairlineStroke = Color(0xFF23273A)
val ElectricPurple = Color(0xFF7C3AED)
val PlasmaViolet = Color(0xFFA855F7)
val CobaltBlue = Color(0xFF3B82F6)
val CyanRim = Color(0xFF38BDF8)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)

private val ZoyaColorScheme = darkColorScheme(
    primary = ElectricPurple,
    secondary = CobaltBlue,
    tertiary = CyanRim,
    background = ObsidianBg,
    surface = SurfaceElevated,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    outline = HairlineStroke
)

@Composable
fun ZoyaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZoyaColorScheme,
        content = content
    )
}
