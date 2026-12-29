package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val RanzorrDarkColorScheme = darkColorScheme(
    primary = TungstenAmber,
    onPrimary = ObsidianBlack,
    primaryContainer = TungstenAmberSoft,
    onPrimaryContainer = TungstenAmber,
    secondary = OpticalCyan,
    onSecondary = ObsidianBlack,
    secondaryContainer = GraphiteElevated,
    onSecondaryContainer = OpticalCyan,
    tertiary = SignalEmerald,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = OpticalWhite,
    surface = CharcoalSurface,
    onSurface = OpticalWhite,
    surfaceVariant = GraphiteElevated,
    onSurfaceVariant = TitaniumMuted,
    outline = SlateBorder,
    outlineVariant = GraphiteElevated,
    error = CinemaCrimson,
    onError = OpticalWhite
)

private val RanzorrShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun RanzorrCameraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RanzorrDarkColorScheme,
        typography = Typography,
        shapes = RanzorrShapes,
        content = content
    )
}
