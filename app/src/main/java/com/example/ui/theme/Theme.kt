package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val DarkColorScheme = darkColorScheme(
    primary = SlateAccentDark,
    onPrimary = SlateOnAccentDark,
    primaryContainer = SlateAccentContainerDark,
    onPrimaryContainer = SlateOnAccentContainerDark,
    secondary = NeutralSecondaryDark,
    onSecondary = NeutralOnSecondaryDark,
    secondaryContainer = NeutralSecondaryContainerDark,
    onSecondaryContainer = NeutralOnSecondaryContainerDark,
    tertiary = StatusSuccessDark,
    onTertiary = Color(0xFF052E16),
    background = NeutralBackgroundDark,
    onBackground = NeutralOnSurfaceDark,
    surface = NeutralSurfaceDark,
    onSurface = NeutralOnSurfaceDark,
    surfaceVariant = NeutralSurfaceVariantDark,
    onSurfaceVariant = NeutralOnSurfaceVariantDark,
    surfaceContainerLow = Color(0xFF13171C),
    surfaceContainer = NeutralSurfaceDark,
    surfaceContainerHigh = NeutralSurfaceVariantDark,
    outline = NeutralOutlineDark,
    outlineVariant = NeutralOutlineVariantDark,
    error = StatusDangerDark,
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF3B1518),
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = SlateAccentLight,
    onPrimary = SlateOnAccentLight,
    primaryContainer = SlateAccentContainerLight,
    onPrimaryContainer = SlateOnAccentContainerLight,
    secondary = NeutralSecondaryLight,
    onSecondary = NeutralOnSecondaryLight,
    secondaryContainer = NeutralSecondaryContainerLight,
    onSecondaryContainer = NeutralOnSecondaryContainerLight,
    tertiary = StatusSuccessLight,
    onTertiary = Color(0xFFFFFFFF),
    background = NeutralBackgroundLight,
    onBackground = NeutralOnSurfaceLight,
    surface = NeutralSurfaceLight,
    onSurface = NeutralOnSurfaceLight,
    surfaceVariant = NeutralSurfaceVariantLight,
    onSurfaceVariant = NeutralOnSurfaceVariantLight,
    surfaceContainerLow = Color(0xFFF8F9FB),
    surfaceContainer = NeutralSurfaceLight,
    surfaceContainerHigh = NeutralSurfaceVariantLight,
    outline = NeutralOutlineLight,
    outlineVariant = NeutralOutlineVariantLight,
    error = StatusDangerLight,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
