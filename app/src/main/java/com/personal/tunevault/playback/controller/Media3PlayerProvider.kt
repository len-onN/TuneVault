package com.personal.tunevault.playback.controller

import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow

/**
 * Android-layer interface exposing the active Media3 [Player] (backed by `MediaController`) so
 * Jetpack Compose video UI (`PlayerView`) can attach/detach its rendering surface while keeping
 * `domain` 100% free of Media3 dependencies (ADR-05).
 */
interface Media3PlayerProvider {
    val activePlayer: StateFlow<Player?>
}
