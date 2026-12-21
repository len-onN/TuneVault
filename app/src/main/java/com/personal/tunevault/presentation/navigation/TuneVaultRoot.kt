package com.personal.tunevault.presentation.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.personal.tunevault.presentation.download.DownloadRoute
import com.personal.tunevault.presentation.library.LibraryRoute
import com.personal.tunevault.presentation.onboarding.OnboardingRoute
import com.personal.tunevault.presentation.player.ExpandedPlayerRoute
import com.personal.tunevault.presentation.settings.SettingsRoute
import com.personal.tunevault.presentation.studio.SlicingStudioRoute

@Composable
fun TuneVaultRoot(
    isInPictureInPictureMode: Boolean = false,
    onEnterPictureInPicture: (() -> Unit)? = null,
    viewModel: TuneVaultAppViewModel = hiltViewModel()
) {
    val entryState by viewModel.entryState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()

    when (entryState) {
        AppEntryState.Loading -> {
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }

        AppEntryState.NeedsOnboarding -> {
            OnboardingRoute(
                onCompleted = {
                    // Entry state updates automatically via PreferencesRepository Flow.
                }
            )
        }

        AppEntryState.Ready -> {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = AppDestination.fromRoute(backStackEntry?.destination?.route)
            var pendingStudioDraftId by rememberSaveable { mutableStateOf<Long?>(null) }
            var pendingStudioMediaId by rememberSaveable { mutableStateOf<Long?>(null) }
            var isPlayerExpanded by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(playbackState.currentItem?.id) {
                if (playbackState.currentItem == null) {
                    isPlayerExpanded = false
                }
            }

            BackHandler(enabled = isPlayerExpanded && !isInPictureInPictureMode) {
                isPlayerExpanded = false
            }

            val navigateTo: (AppDestination) -> Unit = { destination ->
                navController.navigate(destination.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            if (isInPictureInPictureMode && playbackState.currentItem != null) {
                ExpandedPlayerRoute(
                    isInPictureInPictureMode = true,
                    onCollapse = { isPlayerExpanded = false },
                    onEnterPictureInPicture = onEnterPictureInPicture
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    AdaptiveAppScaffold(
                        currentDestination = currentDestination,
                        onDestinationSelected = navigateTo,
                        hasActiveMiniPlayer = playbackState.currentItem != null,
                        miniPlayer = {
                            MiniPlayerSlot(
                                playbackState = playbackState,
                                onPlayPause = viewModel::onPlayPause,
                                onSkipPrevious = viewModel::onSkipPrevious,
                                onSkipNext = viewModel::onSkipNext,
                                onExpand = { isPlayerExpanded = true }
                            )
                        }
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = AppDestination.LIBRARY.route
                        ) {
                            composable(AppDestination.LIBRARY.route) {
                                LibraryRoute(
                                    onOpenSettings = { navigateTo(AppDestination.SETTINGS) },
                                    onOpenMediaInStudio = { mediaId ->
                                        pendingStudioMediaId = mediaId
                                        pendingStudioDraftId = null
                                        navigateTo(AppDestination.STUDIO)
                                    }
                                )
                            }
                            composable(AppDestination.DOWNLOAD.route) {
                                DownloadRoute(
                                    onOpenSettings = { navigateTo(AppDestination.SETTINGS) },
                                    onOpenInStudio = { draftId ->
                                        pendingStudioDraftId = draftId
                                        pendingStudioMediaId = null
                                        navigateTo(AppDestination.STUDIO)
                                    }
                                )
                            }
                            composable(AppDestination.STUDIO.route) {
                                SlicingStudioRoute(
                                    pendingDraftId = pendingStudioDraftId,
                                    pendingMediaId = pendingStudioMediaId,
                                    onConsumePendingDraft = { pendingStudioDraftId = null },
                                    onConsumePendingMedia = { pendingStudioMediaId = null },
                                    onOpenSettings = { navigateTo(AppDestination.SETTINGS) }
                                )
                            }
                            composable(AppDestination.SETTINGS.route) {
                                SettingsRoute()
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = isPlayerExpanded && playbackState.currentItem != null,
                        enter = slideInVertically { it } + fadeIn(),
                        exit = slideOutVertically { it } + fadeOut()
                    ) {
                        ExpandedPlayerRoute(
                            isInPictureInPictureMode = false,
                            onCollapse = { isPlayerExpanded = false },
                            onEnterPictureInPicture = onEnterPictureInPicture
                        )
                    }
                }
            }
        }
    }
}
