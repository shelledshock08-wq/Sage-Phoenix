package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val VelourDarkColorScheme = darkColorScheme(
    primary = RoseSilk,
    onPrimary = ObsidianBg,
    primaryContainer = RoseSilkMuted,
    onPrimaryContainer = AlabasterText,
    secondary = ChampagneGold,
    onSecondary = ObsidianBg,
    secondaryContainer = VelvetSurfaceElevated,
    onSecondaryContainer = ChampagneGold,
    tertiary = PearlMint,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = AlabasterText,
    surface = VelvetSurface,
    onSurface = AlabasterText,
    surfaceVariant = VelvetSurfaceElevated,
    onSurfaceVariant = AlabasterMuted,
    outline = VelvetGlassBorder,
    error = CrimsonRecord,
    onError = AlabasterText
)

@Composable
fun VelourTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VelourDarkColorScheme,
        typography = VelourTypography,
        content = content
    )
}
