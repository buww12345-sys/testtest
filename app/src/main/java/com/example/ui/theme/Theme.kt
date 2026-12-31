package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorTokenHighest = androidx.compose.ui.graphics.Color(0xFF2B3546)

private val RoastLinkDarkColorScheme = darkColorScheme(
    primary = ThermalAmber,
    onPrimary = CarbonVoid,
    primaryContainer = ThermalAmberDark,
    onPrimaryContainer = ThermalAmber,
    secondary = AirflowCyan,
    onSecondary = CarbonVoid,
    secondaryContainer = AirflowCyanDark,
    onSecondaryContainer = AirflowCyan,
    tertiary = SignalGreen,
    onTertiary = CarbonVoid,
    background = CarbonVoid,
    onBackground = TextPrimary,
    surface = SteelSurface,
    onSurface = TextPrimary,
    surfaceVariant = SteelElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = CarbonVoid,
    surfaceContainerLow = SteelSurface,
    surfaceContainer = SteelElevated,
    surfaceContainerHigh = SteelHigh,
    surfaceContainerHighest = ColorTokenHighest,
    outline = SteelBorder,
    outlineVariant = SteelBorderSubtle,
    error = SignalRed,
    onError = TextPrimary,
    errorContainer = SignalRedDim,
    onErrorContainer = SignalRed
)

val RoastLinkShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun RoastLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RoastLinkDarkColorScheme,
        typography = RoastLinkTypography,
        shapes = RoastLinkShapes,
        content = content
    )
}
