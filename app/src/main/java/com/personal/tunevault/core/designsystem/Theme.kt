package com.personal.tunevault.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = TuneVaultSky,
    onPrimary = Color(0xFF003258),
    primaryContainer = TuneVaultSkyContainerDark,
    onPrimaryContainer = TuneVaultSkyContainerLight,
    secondary = TuneVaultViolet,
    onSecondary = Color(0xFF230E52),
    secondaryContainer = TuneVaultVioletContainerDark,
    onSecondaryContainer = TuneVaultVioletContainerLight,
    tertiary = TuneVaultTeal,
    onTertiary = Color(0xFF003731),
    background = TuneVaultBackgroundDark,
    onBackground = TuneVaultOnDark,
    surface = TuneVaultSurfaceDark,
    onSurface = TuneVaultOnDark,
    surfaceVariant = TuneVaultSurfaceVariantDark,
    onSurfaceVariant = TuneVaultOnSurfaceVariantDark
)

private val LightColorScheme = lightColorScheme(
    primary = TuneVaultSkyDark,
    onPrimary = Color.White,
    primaryContainer = TuneVaultSkyContainerLight,
    onPrimaryContainer = Color(0xFF001E30),
    secondary = TuneVaultVioletDark,
    onSecondary = Color.White,
    secondaryContainer = TuneVaultVioletContainerLight,
    onSecondaryContainer = Color(0xFF1F005D),
    tertiary = TuneVaultTealDark,
    onTertiary = Color.White,
    background = TuneVaultBackgroundLight,
    onBackground = TuneVaultOnLight,
    surface = TuneVaultSurfaceLight,
    onSurface = TuneVaultOnLight,
    surfaceVariant = TuneVaultSurfaceVariantLight,
    onSurfaceVariant = TuneVaultOnSurfaceVariantLight
)

@Composable
fun TuneVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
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
        typography = TuneVaultTypography,
        content = content
    )
}
