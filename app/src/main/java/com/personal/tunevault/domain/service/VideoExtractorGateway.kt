package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import kotlinx.coroutines.flow.Flow

/**
 * Gateway isolating `youtubedl-android` (`yt-dlp`) behind pure Kotlin async contracts (ADR-01, ADR-03).
 */
interface VideoExtractorGateway {
    suspend fun ensureInitialized(): AppResult<Unit, DomainError>

    suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError>

    suspend fun fetchPlaylistInfo(
        url: String,
        maxEntries: Int = DEFAULT_MAX_PLAYLIST_ENTRIES
    ): AppResult<PlaylistInfo, DomainError> = AppResult.Failure(
        DomainError.Extraction("Inspeção de playlist não suportada.")
    )

    suspend fun fetchTopComments(
        url: String,
        maxComments: Int = 30
    ): AppResult<List<VideoComment>, DomainError>

    fun download(request: DownloadRequest): Flow<DownloadProgress>

    suspend fun cancelProcess(processId: String)

    suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError>

    suspend fun getExtractorVersion(): String?

    companion object {
        const val DEFAULT_MAX_PLAYLIST_ENTRIES = 100
    }
}
