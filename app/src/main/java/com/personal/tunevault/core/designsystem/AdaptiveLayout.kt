package com.personal.tunevault.core.designsystem

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/**
 * Shared spacing tokens and adaptive window helpers aligned with Material 3 breakpoints:
 * - Compact: `< 600dp` (phones in portrait, e.g., Samsung M52) -> `NavigationBar`
 * - Medium: `600dp..839dp` (tablets portrait, foldables, split-screen) -> `NavigationRail`
 * - Expanded: `>= 840dp` (tablets landscape, e.g., Redmi Pad 11") -> `NavigationRail` + Two-Pane
 */
object TuneVaultSpacing {
    val ExtraSmall = 4.dp
    val Small = 8.dp
    val Medium = 12.dp
    val Large = 16.dp
    val ExtraLarge = 24.dp
    val Huge = 32.dp
    val MaxReadableWidth = 960.dp
}

enum class AdaptivePaneTier {
    COMPACT,
    MEDIUM,
    EXPANDED;

    val usesNavigationRail: Boolean
        get() = this != COMPACT

    val supportsTwoPane: Boolean
        get() = this == EXPANDED
}

@Composable
fun rememberAdaptivePaneTier(): AdaptivePaneTier {
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            AdaptivePaneTier.EXPANDED
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            AdaptivePaneTier.MEDIUM
        else -> AdaptivePaneTier.COMPACT
    }
}
