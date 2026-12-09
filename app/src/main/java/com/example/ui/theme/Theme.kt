package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = CrimsonPulse,
    onPrimary = Color.White,
    primaryContainer = CrimsonSoft,
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = CyanSpark,
    onSecondary = Color(0xFF00241E),
    secondaryContainer = CyanDeep,
    onSecondaryContainer = Color(0xFF8CFFEE),
    tertiary = AmberGlow,
    onTertiary = Color(0xFF281800),
    tertiaryContainer = AmberDeep,
    onTertiaryContainer = Color(0xFFFFDEA6),
    background = StudioObsidian,
    onBackground = TextPrimary,
    surface = StudioCarbon,
    onSurface = TextPrimary,
    surfaceVariant = StudioSlate,
    onSurfaceVariant = TextSecondary,
    outline = StudioBorder,
    outlineVariant = Color(0xFF1F2538),
    error = Color(0xFFFF5C77),
    onError = Color.White,
    errorContainer = Color(0xFF4E111E),
    onErrorContainer = Color(0xFFFFD8DE)
)

private val StudioLightColorScheme = lightColorScheme(
    primary = CrimsonPulse,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5EA),
    onPrimaryContainer = Color(0xFF6B001B),
    secondary = Color(0xFF008F7A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5F9F2),
    onSecondaryContainer = Color(0xFF00382F),
    tertiary = Color(0xFFC47F00),
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = Color(0xFFD3DAE8)
)

val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AutoTubeStudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) StudioDarkColorScheme else StudioLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}
