package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

private val AuraDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF001F28),
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = Color(0xFFB3F6FF),
    secondary = AuroraViolet,
    onSecondary = Color(0xFF1D0D42),
    secondaryContainer = DeepVioletContainer,
    onSecondaryContainer = Color(0xFFE7D9FF),
    tertiary = BioluminescentEmerald,
    onTertiary = Color(0xFF002417),
    tertiaryContainer = DeepEmeraldContainer,
    onTertiaryContainer = Color(0xFFB5FFE3),
    error = CoralPulse,
    onError = Color(0xFF3E0012),
    errorContainer = DeepCoralContainer,
    onErrorContainer = Color(0xFFFFD9E0),
    background = ObsidianBackground,
    onBackground = DarkOnBackground,
    surface = ObsidianSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerHigh = ObsidianCardElevated,
    outline = DarkOutline,
    outlineVariant = Color(0xFF1E2A47)
)

private val AuraLightColorScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = Color.White,
    primaryContainer = DaylightPrimaryContainer,
    onPrimaryContainer = Color(0xFF001F27),
    secondary = DaylightSecondary,
    onSecondary = Color.White,
    secondaryContainer = DaylightSecondaryContainer,
    onSecondaryContainer = Color(0xFF1B085B),
    tertiary = DaylightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = DaylightTertiaryContainer,
    onTertiaryContainer = Color(0xFF002114),
    error = DaylightError,
    onError = Color.White,
    errorContainer = DaylightErrorContainer,
    onErrorContainer = Color(0xFF410010),
    background = DaylightBackground,
    onBackground = DaylightOnBackground,
    surface = DaylightSurface,
    onSurface = DaylightOnBackground,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightOnSurfaceVariant,
    surfaceContainerHigh = Color(0xFFE2E9F6),
    outline = DaylightOutline,
    outlineVariant = Color(0xFFDDE5F5)
)

val AuraShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun AuraTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) AuraDarkColorScheme else AuraLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AuraShapes,
        content = content
    )
}
