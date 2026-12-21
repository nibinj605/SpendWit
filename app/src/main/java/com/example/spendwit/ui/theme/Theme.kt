package com.example.spendwit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = ForestGreen,
    onPrimary = Color.White,
    primaryContainer = SoftMint,
    onPrimaryContainer = DeepPine,
    secondary = SlateTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF0F172A),
    background = OffWhite,
    onBackground = CharcoalText,
    surface = Color.White,
    onSurface = CharcoalText,
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = MutedSlateText,
    outline = CoolGrayBorder,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F5F9),
    surfaceContainer = Color(0xFFE2E8F0),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE2E8F0),
)

private val DarkColors = darkColorScheme(
    primary = MintEmerald,
    onPrimary = DeepPine,
    primaryContainer = ForestGreen,
    onPrimaryContainer = PaleMint,
    secondary = CoolSlate,
    onSecondary = DeepPine,
    secondaryContainer = Color(0xFF1F2E2A),
    onSecondaryContainer = PaleMint,
    background = ObsidianCharcoal,
    onBackground = SoftWhiteText,
    surface = DeepMossGray,
    onSurface = SoftWhiteText,
    surfaceVariant = Color(0xFF1A2421),
    onSurfaceVariant = MutedGrayGreenText,
    outline = DarkPineBorder,
    surfaceContainerLowest = Color(0xFF080B0A),
    surfaceContainerLow = Color(0xFF0E1412),
    surfaceContainer = DeepMossGray,
    surfaceContainerHigh = Color(0xFF19221F),
    surfaceContainerHighest = Color(0xFF1F2E2A),
)

@Composable
fun SpendWitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content
    )
}