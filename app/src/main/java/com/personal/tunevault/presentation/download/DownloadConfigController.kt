package com.personal.tunevault.presentation.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.core.common.TimeFormatters
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.AudioTrackOption
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.model.toPartialVideoInfo
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PlaylistRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.NoOpYoutubeQuickPreviewGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.service.YoutubeQuickPreviewGateway
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadParams
import com.personal.tunevault.domain.usecase.download.EnqueueDownloadUseCase
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchParams
import com.personal.tunevault.domain.usecase.download.EnqueuePlaylistBatchUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubePlaylistUseCase
import com.personal.tunevault.domain.usecase.download.InspectYoutubeUrlUseCase
import com.personal.tunevault.domain.usecase.storage.DeleteFolderUseCase
import com.personal.tunevault.domain.usecase.storage.RenameFolderUseCase
import com.personal.tunevault.domain.util.AudioLanguageFormatter
import com.personal.tunevault.domain.util.FolderPathUtils
import com.personal.tunevault.domain.util.SanitizedYoutubeTarget
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import com.personal.tunevault.presentation.common.FolderDeletePromptState
import com.personal.tunevault.presentation.common.computeVirtualOnlyFolders
import com.personal.tunevault.presentation.common.deleteVirtualFolderSet
import com.personal.tunevault.presentation.common.hasSiblingFolderConflict
import com.personal.tunevault.presentation.common.inspectVirtualSubfolder
import com.personal.tunevault.presentation.common.isVirtualOnlyFolder
import com.personal.tunevault.presentation.common.rewriteVirtualFolderSet
import com.personal.tunevault.presentation.common.validateRelativeFolderPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Reusable state holder managing download metadata inspection (single video & flat-playlist),
 * mode/quality selection, checklist curation, quick-trim validation, SAF subfolder management,
 * playlist creation, and single/batch enqueuing.
 *
 * Composed into both [DownloadViewModel] and [ShareReceiverViewModel] to avoid any `BaseViewModel`.
 */
class DownloadConfigController(
    private val scope: CoroutineScope,
    private val inspectYoutubeUrlUseCase: InspectYoutubeUrlUseCase,
    private val inspectYoutubePlaylistUseCase: InspectYoutubePlaylistUseCase,
    private val enqueueDownloadUseCase: EnqueueDownloadUseCase,
    private val enqueuePlaylistBatchUseCase: EnqueuePlaylistBatchUseCase,
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesRepository: PreferencesRepository,
    private val renameFolderUseCase: RenameFolderUseCase,
    private val deleteFolderUseCase: DeleteFolderUseCase,
    private val youtubeQuickPreviewGateway: YoutubeQuickPreviewGateway = NoOpYoutubeQuickPreviewGateway
) {
    private val _state = MutableStateFlow(DownloadConfigState())
    val state: StateFlow<DownloadConfigState> = _state.asStateFlow()

    private val stagedFolders = MutableStateFlow<Set<String>>(emptySet())
    private val safSubfolders = MutableStateFlow<List<String>>(emptyList())
    private var latestDbFolders: List<String> = emptyList()

    private var inspectJob: Job? = null
    private var inspectPlaylistJob: Job? = null
    private var lastLoadedRootUri: String? = null
    private var lastCreatedPlaylistId: Long? = null
    private var userChangedVideoQuality = false
    private var userChangedAudioFormat = false

    init {
        combine(
            preferencesRepository.observePreferences(),
            playlistRepository.observePlaylists(),
            mediaRepository.observeDistinctFolderPaths(),
            safSubfolders,
            stagedFolders
        ) { prefs, playlists, dbFolders, listedSafFolders, virtualFolders ->
            latestDbFolders = dbFolders
            val physicalFolders = dbFolders + listedSafFolders
            ConfigEnvironment(
                primaryRootUri = prefs.primaryRootUri,
                defaultVideoQuality = prefs.defaultVideoQuality,
                defaultAudioFormat = prefs.defaultAudioFormat,
                playlists = playlists,
                mergedFolders = mergeFolders(dbFolders, listedSafFolders, virtualFolders),
                virtualOnlyFolders = computeVirtualOnlyFolders(physicalFolders, virtualFolders)
            )
        }
            .onEach { env ->
                val pendingId = lastCreatedPlaylistId
                if (pendingId != null && env.playlists.any { it.id == pendingId }) {
                    lastCreatedPlaylistId = null
                }
                _state.update { current ->
                    current.copy(
                        primaryRootUri = env.primaryRootUri,
                        selectedVideoQuality = if (userChangedVideoQuality) {
                            current.selectedVideoQuality
                        } else {
                            env.defaultVideoQuality
                        },
                        selectedAudioFormat = if (userChangedAudioFormat) {
                            current.selectedAudioFormat
                        } else {
                            env.defaultAudioFormat
                        },
                        availablePlaylists = env.playlists,
                        selectedPlaylistId = current.selectedPlaylistId?.takeIf { id ->
                            id == lastCreatedPlaylistId || env.playlists.any { it.id == id }
                        },
                        availableFolders = env.mergedFolders,
                        stagedFolders = env.virtualOnlyFolders
                    )
                }

                if (!env.primaryRootUri.isNullOrBlank() && env.primaryRootUri != lastLoadedRootUri) {
                    lastLoadedRootUri = env.primaryRootUri
                    refreshSafSubfolders(env.primaryRootUri)
                }
            }
            .launchIn(scope)
    }

    fun prepareAndInspect(rawInput: String): AppResult<String, DomainError.InvalidInput> {
        val target = when (val result = YoutubeUrlSanitizer.sanitizeTargetOrError(rawInput)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        inspectJob?.cancel()
        inspectPlaylistJob?.cancel()

        return when (target) {
            is SanitizedYoutubeTarget.SingleVideo -> {
                val sameVideo = _state.value.youtubeId == target.videoId &&
                    _state.value.videoInfo?.isPartialPreview == false
                _state.update { current ->
                    current.copy(
                        rawInput = rawInput,
                        detectedTarget = target,
                        inspectionScope = TargetInspectionScope.SINGLE_VIDEO,
                        canonicalUrl = target.canonicalUrl,
                        youtubeId = target.videoId,
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = if (sameVideo) current.videoInfo else null,
                        inspectError = null,
                        playlistUrl = "",
                        playlistId = "",
                        isInspectingPlaylist = false,
                        playlistInfo = null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = emptySet(),
                        playlistAlbumTitleInput = "",
                        playlistArtistInput = "",
                        enqueueError = null,
                        selectedAudioTrackKeys = if (sameVideo) current.selectedAudioTrackKeys else emptyList(),
                        showAllAudioTracks = if (sameVideo) current.showAllAudioTracks else false,
                        trimError = if (sameVideo) current.trimError else null,
                        trimStartText = if (sameVideo) current.trimStartText else "",
                        trimEndText = if (sameVideo) current.trimEndText else "",
                        trimEnabled = if (sameVideo) current.trimEnabled else false,
                        reconfiguringTaskIds = emptySet()
                    )
                }
                if (!sameVideo) {
                    runInspection(target.canonicalUrl)
                }
                AppResult.Success(target.canonicalUrl)
            }

            is SanitizedYoutubeTarget.PlaylistOnly -> {
                val samePlaylist = _state.value.playlistId == target.playlistId && _state.value.playlistInfo != null
                _state.update { current ->
                    current.copy(
                        rawInput = rawInput,
                        detectedTarget = target,
                        inspectionScope = TargetInspectionScope.PLAYLIST,
                        canonicalUrl = "",
                        youtubeId = "",
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = null,
                        inspectError = null,
                        playlistUrl = target.canonicalPlaylistUrl,
                        playlistId = target.playlistId,
                        playlistInfo = if (samePlaylist) current.playlistInfo else null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = if (samePlaylist) current.selectedPlaylistEntryIds else emptySet(),
                        playlistAlbumTitleInput = if (samePlaylist) current.playlistAlbumTitleInput else "",
                        playlistArtistInput = if (samePlaylist) current.playlistArtistInput else "",
                        selectedMode = if (current.selectedMode == DownloadMode.ALBUM_TO_SLICE) {
                            DownloadMode.SINGLE_AUDIO
                        } else {
                            current.selectedMode
                        },
                        selectedAudioTrackKeys = emptyList(),
                        showAllAudioTracks = false,
                        trimEnabled = false,
                        trimStartText = "",
                        trimEndText = "",
                        trimError = null,
                        enqueueError = null,
                        reconfiguringTaskIds = emptySet()
                    )
                }
                if (!samePlaylist) {
                    runPlaylistInspection(target.canonicalPlaylistUrl)
                }
                AppResult.Success(target.canonicalPlaylistUrl)
            }

            is SanitizedYoutubeTarget.VideoInPlaylist -> {
                val sameVideo = _state.value.youtubeId == target.videoId &&
                    _state.value.videoInfo?.isPartialPreview == false
                val samePlaylist = _state.value.playlistId == target.playlistId && _state.value.playlistInfo != null
                _state.update { current ->
                    current.copy(
                        rawInput = rawInput,
                        detectedTarget = target,
                        inspectionScope = TargetInspectionScope.SINGLE_VIDEO,
                        canonicalUrl = target.canonicalVideoUrl,
                        youtubeId = target.videoId,
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = if (sameVideo) current.videoInfo else null,
                        inspectError = null,
                        playlistUrl = target.canonicalPlaylistUrl,
                        playlistId = target.playlistId,
                        playlistInfo = if (samePlaylist) current.playlistInfo else null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = if (samePlaylist) current.selectedPlaylistEntryIds else emptySet(),
                        playlistAlbumTitleInput = if (samePlaylist) current.playlistAlbumTitleInput else "",
                        playlistArtistInput = if (samePlaylist) current.playlistArtistInput else "",
                        enqueueError = null,
                        selectedAudioTrackKeys = if (sameVideo) current.selectedAudioTrackKeys else emptyList(),
                        showAllAudioTracks = if (sameVideo) current.showAllAudioTracks else false,
                        trimError = if (sameVideo) current.trimError else null,
                        trimStartText = if (sameVideo) current.trimStartText else "",
                        trimEndText = if (sameVideo) current.trimEndText else "",
                        trimEnabled = if (sameVideo) current.trimEnabled else false,
                        reconfiguringTaskIds = emptySet()
                    )
                }
                if (!sameVideo) {
                    runInspection(target.canonicalVideoUrl)
                }
                AppResult.Success(target.canonicalVideoUrl)
            }
        }
    }

    /**
     * Reopens download configuration pre-filled with the original URL and presets of one or more
     * cancelled tasks (RN-A04), reinjecting non-existent folders into [stagedFolders], triggering
     * automatic metadata inspection, and tracking [reconfiguringTaskIds] so replaced records are
     * removed only after the new download is confirmed.
     */
    fun prepareForReconfiguration(
        tasks: List<DownloadTask>
    ): AppResult<String, DomainError.InvalidInput> {
        val representative = tasks.firstOrNull()
            ?: return AppResult.Failure(
                DomainError.InvalidInput("Nenhum download cancelado selecionado.")
            )
        val rawUrl = representative.sourcePlaylistUrl?.takeIf { it.isNotBlank() }
            ?: representative.youtubeUrl
        val target = when (val result = YoutubeUrlSanitizer.sanitizeTargetOrError(rawUrl)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        inspectJob?.cancel()
        inspectPlaylistJob?.cancel()

        val cancelledIds = tasks
            .filter { it.status == DownloadStatus.CANCELLED }
            .map { it.id }
            .toSet()

        val restoredPath = normalizeFolderPath(representative.targetRelativePath)
        val physicalNow = currentPhysicalFolders()
        if (restoredPath.isNotEmpty() && physicalNow.none { it.equals(restoredPath, ignoreCase = true) }) {
            stagedFolders.update { it + restoredPath }
        }

        val currentQuality = _state.value.selectedVideoQuality
        val currentAudioFormat = _state.value.selectedAudioFormat
        val restoredVideoQuality = representative.requestedQuality
            ?.takeIf { representative.mode == DownloadMode.VIDEO }
            ?.let { token -> VideoQuality.entries.firstOrNull { it.name.equals(token, ignoreCase = true) } }
            ?.also { userChangedVideoQuality = true }
            ?: currentQuality
        val restoredAudioFormat = representative.requestedQuality
            ?.takeIf {
                representative.mode == DownloadMode.SINGLE_AUDIO ||
                    representative.mode == DownloadMode.ALBUM_TO_SLICE
            }
            ?.let { token -> AudioFormat.entries.firstOrNull { it.name.equals(token, ignoreCase = true) } }
            ?.also { userChangedAudioFormat = true }
            ?: currentAudioFormat

        val isBatchReconfig = target is SanitizedYoutubeTarget.PlaylistOnly ||
            (target is SanitizedYoutubeTarget.VideoInPlaylist &&
                (tasks.any { it.isPartOfBatch } || !representative.sourcePlaylistUrl.isNullOrBlank()))

        val restoredMode = if (isBatchReconfig && representative.mode == DownloadMode.ALBUM_TO_SLICE) {
            DownloadMode.SINGLE_AUDIO
        } else {
            representative.mode
        }

        val hasTrim = !isBatchReconfig &&
            restoredMode == DownloadMode.SINGLE_AUDIO &&
            (representative.trimStartMs != null || representative.trimEndMs != null)
        val restoredTrimStart = if (hasTrim) {
            representative.trimStartMs?.let(TimeFormatters::formatDisplay).orEmpty()
        } else {
            ""
        }
        val restoredTrimEnd = if (hasTrim) {
            representative.trimEndMs?.let(TimeFormatters::formatDisplay).orEmpty()
        } else {
            ""
        }

        val restoredPlaylistId = if (restoredMode == DownloadMode.ALBUM_TO_SLICE) {
            null
        } else {
            representative.targetPlaylistId
        }
        val restoredAlbumTitle = if (isBatchReconfig) {
            representative.albumOverride?.takeIf { it.isNotBlank() }
                ?: representative.batchTitle?.takeIf { it.isNotBlank() }
                ?: ""
        } else {
            ""
        }
        val restoredArtist = if (isBatchReconfig) {
            representative.artistOverride?.takeIf { it.isNotBlank() }.orEmpty()
        } else {
            ""
        }
        val restoredApplyMetadata = if (isBatchReconfig) {
            representative.trackNumber != null ||
                !representative.albumOverride.isNullOrBlank() ||
                !representative.artistOverride.isNullOrBlank()
        } else {
            _state.value.applyBatchNumberingAndMetadata
        }
        val restoredAudioTrackKeys = if (isBatchReconfig) {
            emptyList()
        } else {
            representative.requestedAudioTracks
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .let { keys ->
                    if (restoredMode == DownloadMode.VIDEO) keys else keys.take(1)
                }
        }

        val updatedVirtualOnly = computeVirtualOnlyFolders(physicalNow, stagedFolders.value)
        val updatedMergedFolders = mergeFolders(latestDbFolders, safSubfolders.value, stagedFolders.value)

        return when (target) {
            is SanitizedYoutubeTarget.SingleVideo -> {
                _state.update { current ->
                    current.copy(
                        rawInput = rawUrl,
                        detectedTarget = target,
                        inspectionScope = TargetInspectionScope.SINGLE_VIDEO,
                        canonicalUrl = target.canonicalUrl,
                        youtubeId = target.videoId,
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = null,
                        inspectError = null,
                        playlistUrl = "",
                        playlistId = "",
                        isInspectingPlaylist = false,
                        playlistInfo = null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = emptySet(),
                        playlistAlbumTitleInput = "",
                        playlistArtistInput = "",
                        selectedMode = restoredMode,
                        selectedVideoQuality = restoredVideoQuality,
                        selectedAudioFormat = restoredAudioFormat,
                        selectedAudioTrackKeys = restoredAudioTrackKeys,
                        showAllAudioTracks = false,
                        selectedRelativePath = restoredPath,
                        availableFolders = updatedMergedFolders,
                        stagedFolders = updatedVirtualOnly,
                        selectedPlaylistId = restoredPlaylistId,
                        trimEnabled = hasTrim,
                        trimStartText = restoredTrimStart,
                        trimEndText = restoredTrimEnd,
                        trimError = computeTrimError(hasTrim, restoredMode, restoredTrimStart, restoredTrimEnd, null),
                        folderError = null,
                        playlistError = null,
                        enqueueError = null,
                        reconfiguringTaskIds = cancelledIds
                    )
                }
                runInspection(target.canonicalUrl)
                AppResult.Success(target.canonicalUrl)
            }

            is SanitizedYoutubeTarget.PlaylistOnly -> {
                _state.update { current ->
                    current.copy(
                        rawInput = rawUrl,
                        detectedTarget = target,
                        inspectionScope = TargetInspectionScope.PLAYLIST,
                        canonicalUrl = "",
                        youtubeId = "",
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = null,
                        inspectError = null,
                        playlistUrl = target.canonicalPlaylistUrl,
                        playlistId = target.playlistId,
                        isInspectingPlaylist = false,
                        playlistInfo = null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = emptySet(),
                        playlistAlbumTitleInput = restoredAlbumTitle,
                        playlistArtistInput = restoredArtist,
                        createLocalPlaylistForBatch = false,
                        applyBatchNumberingAndMetadata = restoredApplyMetadata,
                        selectedMode = restoredMode,
                        selectedVideoQuality = restoredVideoQuality,
                        selectedAudioFormat = restoredAudioFormat,
                        selectedAudioTrackKeys = emptyList(),
                        showAllAudioTracks = false,
                        selectedRelativePath = restoredPath,
                        availableFolders = updatedMergedFolders,
                        stagedFolders = updatedVirtualOnly,
                        selectedPlaylistId = restoredPlaylistId,
                        trimEnabled = false,
                        trimStartText = "",
                        trimEndText = "",
                        trimError = null,
                        folderError = null,
                        playlistError = null,
                        enqueueError = null,
                        reconfiguringTaskIds = cancelledIds
                    )
                }
                runPlaylistInspection(target.canonicalPlaylistUrl)
                AppResult.Success(target.canonicalPlaylistUrl)
            }

            is SanitizedYoutubeTarget.VideoInPlaylist -> {
                val scopeOption = if (isBatchReconfig) {
                    TargetInspectionScope.PLAYLIST
                } else {
                    TargetInspectionScope.SINGLE_VIDEO
                }
                _state.update { current ->
                    current.copy(
                        rawInput = rawUrl,
                        detectedTarget = target,
                        inspectionScope = scopeOption,
                        canonicalUrl = target.canonicalVideoUrl,
                        youtubeId = target.videoId,
                        isInspecting = false,
                        isRefiningMetadata = false,
                        videoInfo = null,
                        inspectError = null,
                        playlistUrl = target.canonicalPlaylistUrl,
                        playlistId = target.playlistId,
                        isInspectingPlaylist = false,
                        playlistInfo = null,
                        playlistInspectError = null,
                        selectedPlaylistEntryIds = emptySet(),
                        playlistAlbumTitleInput = restoredAlbumTitle,
                        playlistArtistInput = restoredArtist,
                        createLocalPlaylistForBatch = if (isBatchReconfig) false else current.createLocalPlaylistForBatch,
                        applyBatchNumberingAndMetadata = restoredApplyMetadata,
                        selectedMode = restoredMode,
                        selectedVideoQuality = restoredVideoQuality,
                        selectedAudioFormat = restoredAudioFormat,
                        selectedAudioTrackKeys = restoredAudioTrackKeys,
                        showAllAudioTracks = false,
                        selectedRelativePath = restoredPath,
                        availableFolders = updatedMergedFolders,
                        stagedFolders = updatedVirtualOnly,
                        selectedPlaylistId = restoredPlaylistId,
                        trimEnabled = hasTrim,
                        trimStartText = restoredTrimStart,
                        trimEndText = restoredTrimEnd,
                        trimError = computeTrimError(hasTrim, restoredMode, restoredTrimStart, restoredTrimEnd, null),
                        folderError = null,
                        playlistError = null,
                        enqueueError = null,
                        reconfiguringTaskIds = cancelledIds
                    )
                }
                if (scopeOption == TargetInspectionScope.PLAYLIST) {
                    runPlaylistInspection(target.canonicalPlaylistUrl)
                    AppResult.Success(target.canonicalPlaylistUrl)
                } else {
                    runInspection(target.canonicalVideoUrl)
                    AppResult.Success(target.canonicalVideoUrl)
                }
            }
        }
    }

    /**
     * Cancels any in-flight video or playlist inspection jobs immediately so orphaned Python
     * processes are terminated instead of contending with `DownloadWorker` (ADR-06 Part B.3).
     */
    fun cancelActiveInspections() {
        inspectJob?.cancel()
        inspectJob = null
        inspectPlaylistJob?.cancel()
        inspectPlaylistJob = null
        _state.update { current ->
            if (!current.isInspecting && !current.isRefiningMetadata && !current.isInspectingPlaylist) {
                current
            } else {
                current.copy(
                    isInspecting = false,
                    isRefiningMetadata = false,
                    isInspectingPlaylist = false
                )
            }
        }
    }

    fun clearReconfiguration() {
        _state.update { current ->
            if (current.reconfiguringTaskIds.isEmpty()) current
            else current.copy(reconfiguringTaskIds = emptySet())
        }
    }

    fun selectInspectionScope(scopeOption: TargetInspectionScope) {
        val current = _state.value
        if (current.inspectionScope == scopeOption) return

        when (scopeOption) {
            TargetInspectionScope.SINGLE_VIDEO -> {
                if (current.canonicalUrl.isBlank()) return
                _state.update {
                    it.copy(
                        inspectionScope = TargetInspectionScope.SINGLE_VIDEO,
                        enqueueError = null
                    )
                }
                if (current.videoInfo == null && !current.isInspecting && !current.isRefiningMetadata) {
                    runInspection(current.canonicalUrl)
                }
            }
            TargetInspectionScope.PLAYLIST -> {
                if (current.playlistUrl.isBlank()) return
                _state.update { state ->
                    state.copy(
                        inspectionScope = TargetInspectionScope.PLAYLIST,
                        selectedMode = if (state.selectedMode == DownloadMode.ALBUM_TO_SLICE) {
                            DownloadMode.SINGLE_AUDIO
                        } else {
                            state.selectedMode
                        },
                        trimEnabled = false,
                        trimError = null,
                        enqueueError = null
                    )
                }
                if (current.playlistInfo == null && !current.isInspectingPlaylist) {
                    runPlaylistInspection(current.playlistUrl)
                }
            }
        }
    }

    fun retryInspection() {
        val snapshot = _state.value
        if (snapshot.isPlaylistMode) {
            if (snapshot.playlistUrl.isBlank()) return
            inspectPlaylistJob?.cancel()
            runPlaylistInspection(snapshot.playlistUrl)
        } else {
            if (snapshot.canonicalUrl.isBlank()) return
            inspectJob?.cancel()
            runInspection(snapshot.canonicalUrl)
        }
    }

    private fun runInspection(canonicalUrl: String) {
        inspectJob?.cancel()
        inspectJob = scope.launch {
            _state.update { current ->
                if (current.canonicalUrl != canonicalUrl) return@update current
                current.copy(
                    isInspecting = current.videoInfo == null,
                    isRefiningMetadata = current.videoInfo?.isPartialPreview == true,
                    inspectError = null
                )
            }

            var fullInspectFinished = false

            // Stage 1 (Fast oEmbed ~200-350ms): runs concurrently with yt-dlp and merges monotonically.
            val quickPreviewJob = launch {
                when (val quickResult = youtubeQuickPreviewGateway.fetchQuickPreview(canonicalUrl)) {
                    is AppResult.Success -> {
                        val partialInfo = quickResult.data.toPartialVideoInfo()
                        _state.update { current ->
                            if (current.canonicalUrl != canonicalUrl) return@update current
                            // Monotonic guard (ADR-06 Part B.2): never overwrite complete VideoInfo.
                            if (current.videoInfo?.isPartialPreview == false) return@update current
                            current.copy(
                                videoInfo = partialInfo,
                                isInspecting = false,
                                isRefiningMetadata = !fullInspectFinished,
                                inspectError = null
                            )
                        }
                    }
                    is AppResult.Failure -> Unit
                }
            }

            // Stage 2 (Full yt-dlp enrichment): populates duration, availableHeights, chapters & description.
            when (val result = inspectYoutubeUrlUseCase(canonicalUrl)) {
                is AppResult.Success -> {
                    fullInspectFinished = true
                    quickPreviewJob.cancel()
                    val fullInfo = result.data.copy(isPartialPreview = false)
                    _state.update { current ->
                        if (current.canonicalUrl != canonicalUrl) return@update current
                        val adjustedQuality = pickBestMatchingQuality(
                            preferred = current.selectedVideoQuality,
                            availableHeights = fullInfo.availableHeights
                        )
                        val resolvedAudioTrackKeys = reconcileAudioTrackSelection(
                            availableTracks = fullInfo.availableAudioTracks,
                            existingKeys = current.selectedAudioTrackKeys,
                            mode = current.selectedMode
                        )
                        current.copy(
                            isInspecting = false,
                            isRefiningMetadata = false,
                            videoInfo = fullInfo,
                            inspectError = null,
                            selectedVideoQuality = if (userChangedVideoQuality) {
                                current.selectedVideoQuality
                            } else {
                                adjustedQuality
                            },
                            selectedAudioTrackKeys = resolvedAudioTrackKeys,
                            showAllAudioTracks = if (fullInfo.hasMultipleAudioTracks) {
                                current.showAllAudioTracks
                            } else {
                                false
                            },
                            trimError = computeTrimError(
                                enabled = current.trimEnabled,
                                mode = current.selectedMode,
                                startText = current.trimStartText,
                                endText = current.trimEndText,
                                durationMs = fullInfo.durationMs.takeIf { it > 0L }
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    fullInspectFinished = true
                    _state.update { current ->
                        if (current.canonicalUrl != canonicalUrl) return@update current
                        if (current.videoInfo != null) {
                            // Preserve fast oEmbed preview (title, thumbnail, folder suggestion) cleanly.
                            current.copy(
                                isInspecting = false,
                                isRefiningMetadata = false,
                                inspectError = null
                            )
                        } else {
                            current.copy(
                                isInspecting = false,
                                isRefiningMetadata = false,
                                inspectError = result.error.message
                            )
                        }
                    }
                }
            }
        }
    }

    private fun runPlaylistInspection(canonicalPlaylistUrl: String) {
        inspectPlaylistJob = scope.launch {
            _state.update { it.copy(isInspectingPlaylist = true, playlistInspectError = null) }
            when (val result = inspectYoutubePlaylistUseCase(canonicalPlaylistUrl)) {
                is AppResult.Success -> {
                    val info = result.data
                    _state.update { current ->
                        if (current.playlistUrl != canonicalPlaylistUrl) return@update current
                        val initialSelection = info.availableEntries
                            .filterNot { it.alreadyInLibrary }
                            .map { it.youtubeId }
                            .toSet()
                        current.copy(
                            isInspectingPlaylist = false,
                            playlistInfo = info,
                            playlistInspectError = null,
                            selectedPlaylistEntryIds = initialSelection,
                            playlistAlbumTitleInput = current.playlistAlbumTitleInput
                                .takeIf { it.isNotBlank() }
                                ?: cleanAlbumTitle(info.title),
                            playlistArtistInput = current.playlistArtistInput
                                .takeIf { it.isNotBlank() }
                                ?: cleanArtistName(info.uploader).orEmpty()
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update { current ->
                        if (current.playlistUrl != canonicalPlaylistUrl) return@update current
                        current.copy(
                            isInspectingPlaylist = false,
                            playlistInspectError = result.error.message
                        )
                    }
                }
            }
        }
    }

    fun togglePlaylistEntry(youtubeId: String) {
        val info = _state.value.playlistInfo ?: return
        val entry = info.entries.firstOrNull { it.youtubeId == youtubeId } ?: return
        if (!entry.isAvailable) return

        _state.update { current ->
            val updated = if (youtubeId in current.selectedPlaylistEntryIds) {
                current.selectedPlaylistEntryIds - youtubeId
            } else {
                current.selectedPlaylistEntryIds + youtubeId
            }
            current.copy(selectedPlaylistEntryIds = updated, enqueueError = null)
        }
    }

    fun selectAllPlaylistEntries() {
        val info = _state.value.playlistInfo ?: return
        _state.update { current ->
            current.copy(
                selectedPlaylistEntryIds = info.availableEntries.map { it.youtubeId }.toSet(),
                enqueueError = null
            )
        }
    }

    fun selectOnlyNewPlaylistEntries() {
        val info = _state.value.playlistInfo ?: return
        _state.update { current ->
            current.copy(
                selectedPlaylistEntryIds = info.availableEntries
                    .filterNot { it.alreadyInLibrary }
                    .map { it.youtubeId }
                    .toSet(),
                enqueueError = null
            )
        }
    }

    fun clearPlaylistSelection() {
        _state.update { it.copy(selectedPlaylistEntryIds = emptySet(), enqueueError = null) }
    }

    fun setPlaylistAlbumTitle(value: String) {
        _state.update { it.copy(playlistAlbumTitleInput = value, enqueueError = null) }
    }

    fun setPlaylistArtist(value: String) {
        _state.update { it.copy(playlistArtistInput = value, enqueueError = null) }
    }

    fun setCreateLocalPlaylistForBatch(enabled: Boolean) {
        _state.update { it.copy(createLocalPlaylistForBatch = enabled, enqueueError = null) }
    }

    fun setApplyBatchNumberingAndMetadata(enabled: Boolean) {
        _state.update { it.copy(applyBatchNumberingAndMetadata = enabled, enqueueError = null) }
    }

    fun selectMode(mode: DownloadMode) {
        _state.update { current ->
            val effectiveMode = if (current.isPlaylistMode && mode == DownloadMode.ALBUM_TO_SLICE) {
                DownloadMode.SINGLE_AUDIO
            } else {
                mode
            }
            val adjustedAudioTracks = if (
                effectiveMode != DownloadMode.VIDEO && current.selectedAudioTrackKeys.size > 1
            ) {
                current.selectedAudioTrackKeys.take(1)
            } else {
                current.selectedAudioTrackKeys
            }
            current.copy(
                selectedMode = effectiveMode,
                selectedAudioTrackKeys = adjustedAudioTracks,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = effectiveMode,
                    startText = current.trimStartText,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun toggleAudioTrack(selectionKey: String) {
        val cleanKey = selectionKey.trim()
        if (cleanKey.isEmpty()) return
        _state.update { current ->
            val available = current.videoInfo?.availableAudioTracks.orEmpty()
            if (available.isNotEmpty() && available.none { it.selectionKey == cleanKey }) {
                return@update current
            }
            val updated = when (current.selectedMode) {
                DownloadMode.VIDEO -> {
                    val existing = current.selectedAudioTrackKeys
                    if (cleanKey in existing) {
                        if (existing.size > 1) {
                            existing.filterNot { it == cleanKey }
                        } else {
                            existing
                        }
                    } else {
                        existing + cleanKey
                    }
                }
                DownloadMode.SINGLE_AUDIO,
                DownloadMode.ALBUM_TO_SLICE -> listOf(cleanKey)
            }
            current.copy(
                selectedAudioTrackKeys = updated,
                enqueueError = null
            )
        }
    }

    fun resetExtraAudioTracks() {
        _state.update { current ->
            if (current.selectedAudioTrackKeys.size <= 1) {
                current
            } else {
                current.copy(
                    selectedAudioTrackKeys = current.selectedAudioTrackKeys.take(1),
                    enqueueError = null
                )
            }
        }
    }

    fun toggleShowAllAudioTracks() {
        _state.update { current ->
            current.copy(showAllAudioTracks = !current.showAllAudioTracks)
        }
    }

    fun selectVideoQuality(quality: VideoQuality) {
        userChangedVideoQuality = true
        _state.update { it.copy(selectedVideoQuality = quality, enqueueError = null) }
    }

    fun selectAudioFormat(format: AudioFormat) {
        userChangedAudioFormat = true
        _state.update { it.copy(selectedAudioFormat = format, enqueueError = null) }
    }

    fun setTrimEnabled(enabled: Boolean) {
        _state.update { current ->
            current.copy(
                trimEnabled = enabled,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = enabled,
                    mode = current.selectedMode,
                    startText = current.trimStartText,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun setTrimStartText(value: String) {
        _state.update { current ->
            current.copy(
                trimStartText = value,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = current.selectedMode,
                    startText = value,
                    endText = current.trimEndText,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun setTrimEndText(value: String) {
        _state.update { current ->
            current.copy(
                trimEndText = value,
                enqueueError = null,
                trimError = computeTrimError(
                    enabled = current.trimEnabled,
                    mode = current.selectedMode,
                    startText = current.trimStartText,
                    endText = value,
                    durationMs = current.videoInfo?.durationMs?.takeIf { it > 0L }
                )
            )
        }
    }

    fun selectFolder(relativePath: String) {
        _state.update { it.copy(selectedRelativePath = normalizeFolderPath(relativePath), folderError = null) }
    }

    fun createSubfolder(rawName: String) {
        val validated = when (val result = validateRelativeFolderPath(rawName)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> {
                val msg = result.error.message
                _state.update {
                    it.copy(
                        folderError = msg,
                        folderManagement = it.folderManagement.copy(errorMessage = msg)
                    )
                }
                return
            }
        }
        val treeUri = _state.value.primaryRootUri
        if (treeUri.isNullOrBlank()) {
            val msg = "Configure uma pasta raiz nos Ajustes primeiro."
            _state.update {
                it.copy(
                    folderError = msg,
                    folderManagement = it.folderManagement.copy(errorMessage = msg)
                )
            }
            return
        }

        val existing = _state.value.availableFolders.firstOrNull {
            it.equals(validated, ignoreCase = true)
        }
        if (existing != null) {
            selectFolder(existing)
            _state.update {
                it.copy(
                    folderManagement = it.folderManagement.copy(errorMessage = null)
                )
            }
            return
        }

        // Lazy/virtual staging: no physical SAF directory is created until copyLocalFileToSaf (ADR-02 item 4).
        stagedFolders.update { it + validated }
        val updatedVirtualOnly = computeVirtualOnlyFolders(currentPhysicalFolders(), stagedFolders.value)
        val updatedMerged = mergeFolders(latestDbFolders, safSubfolders.value, stagedFolders.value)
        _state.update { current ->
            current.copy(
                isCreatingFolder = false,
                selectedRelativePath = validated,
                availableFolders = updatedMerged,
                stagedFolders = updatedVirtualOnly,
                folderError = null,
                folderManagement = current.folderManagement.copy(
                    isCreatingFolder = false,
                    errorMessage = null
                )
            )
        }
    }

    fun applySuggestedFolder(suggestedPath: String) {
        val normalized = normalizeFolderPath(suggestedPath)
        if (normalized.isEmpty()) return
        val existing = _state.value.availableFolders.firstOrNull {
            it.equals(normalized, ignoreCase = true)
        }
        if (existing != null) {
            selectFolder(existing)
        } else {
            createSubfolder(normalized)
        }
    }

    fun renameFolder(oldRelativePath: String, newFolderName: String) {
        val oldPath = normalizeFolderPath(oldRelativePath)
        if (oldPath.isEmpty()) return

        if (isVirtualOnlyFolder(oldPath, currentPhysicalFolders(), stagedFolders.value)) {
            val validatedName = when (val validation = FolderPathUtils.validateSingleFolderName(newFolderName)) {
                is AppResult.Success -> validation.data
                is AppResult.Failure -> {
                    val msg = validation.error.message
                    _state.update {
                        it.copy(
                            folderError = msg,
                            folderManagement = it.folderManagement.copy(errorMessage = msg)
                        )
                    }
                    return
                }
            }
            if (hasSiblingFolderConflict(oldPath, validatedName, _state.value.availableFolders)) {
                val msg = "Já existe uma pasta com o nome \"$validatedName\" neste local."
                _state.update {
                    it.copy(
                        folderError = msg,
                        folderManagement = it.folderManagement.copy(errorMessage = msg)
                    )
                }
                return
            }
            val newPath = FolderPathUtils.joinPath(FolderPathUtils.parentPathOf(oldPath), validatedName)
            stagedFolders.update { set -> rewriteVirtualFolderSet(set, oldPath, newPath) }
            val updatedVirtualOnly = computeVirtualOnlyFolders(currentPhysicalFolders(), stagedFolders.value)
            val updatedMerged = mergeFolders(latestDbFolders, safSubfolders.value, stagedFolders.value)
            _state.update { current ->
                val updatedSelected = FolderPathUtils.rewritePathPrefix(
                    current.selectedRelativePath,
                    oldPath,
                    newPath
                ) ?: current.selectedRelativePath
                current.copy(
                    selectedRelativePath = updatedSelected,
                    availableFolders = updatedMerged,
                    stagedFolders = updatedVirtualOnly,
                    folderError = null,
                    folderManagement = current.folderManagement.copy(
                        isRenamingFolder = false,
                        errorMessage = null
                    )
                )
            }
            return
        }

        scope.launch {
            _state.update {
                it.copy(
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        isRenamingFolder = true,
                        errorMessage = null
                    )
                )
            }
            when (val result = renameFolderUseCase(oldPath, newFolderName)) {
                is AppResult.Success -> {
                    val newPath = result.data.newRelativePath
                    stagedFolders.update { set -> rewriteVirtualFolderSet(set, oldPath, newPath) }
                    safSubfolders.update { list ->
                        list.map { folder ->
                            FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
                        }.filter { it.isNotEmpty() }.distinct()
                    }
                    _state.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)
                    _state.update { current ->
                        val updatedSelected = FolderPathUtils.rewritePathPrefix(
                            current.selectedRelativePath,
                            oldPath,
                            newPath
                        ) ?: current.selectedRelativePath
                        current.copy(
                            selectedRelativePath = updatedSelected,
                            folderError = null,
                            folderManagement = current.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isRenamingFolder = false,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun requestDeleteFolder(relativePath: String) {
        val targetPath = normalizeFolderPath(relativePath)
        if (targetPath.isEmpty()) return

        if (isVirtualOnlyFolder(targetPath, currentPhysicalFolders(), stagedFolders.value)) {
            val inspection = inspectVirtualSubfolder(targetPath, stagedFolders.value)
            _state.update {
                it.copy(
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Ready(inspection),
                        errorMessage = null
                    )
                )
            }
            return
        }

        scope.launch {
            _state.update {
                it.copy(
                    folderError = null,
                    folderManagement = it.folderManagement.copy(
                        deletePrompt = FolderDeletePromptState.Inspecting(targetPath),
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase.inspect(targetPath)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Ready(result.data)
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun dismissDeleteFolderPrompt() {
        _state.update {
            it.copy(
                folderManagement = it.folderManagement.copy(
                    deletePrompt = FolderDeletePromptState.Idle
                )
            )
        }
    }

    fun confirmDeleteFolder(relativePath: String, moveContentsToParent: Boolean) {
        val targetPath = normalizeFolderPath(relativePath)
        if (targetPath.isEmpty()) return

        if (isVirtualOnlyFolder(targetPath, currentPhysicalFolders(), stagedFolders.value)) {
            val parentPath = FolderPathUtils.parentPathOf(targetPath)
            stagedFolders.update { set ->
                deleteVirtualFolderSet(set, targetPath, moveContentsToParent)
            }
            val updatedVirtualOnly = computeVirtualOnlyFolders(currentPhysicalFolders(), stagedFolders.value)
            val updatedMerged = mergeFolders(latestDbFolders, safSubfolders.value, stagedFolders.value)
            _state.update { current ->
                val updatedSelected = if (FolderPathUtils.isSameOrDescendant(current.selectedRelativePath, targetPath)) {
                    if (moveContentsToParent) {
                        FolderPathUtils.rewritePathPrefix(current.selectedRelativePath, targetPath, parentPath)
                            ?: parentPath
                    } else {
                        parentPath
                    }
                } else {
                    current.selectedRelativePath
                }
                current.copy(
                    selectedRelativePath = updatedSelected,
                    availableFolders = updatedMerged,
                    stagedFolders = updatedVirtualOnly,
                    folderError = null,
                    folderManagement = current.folderManagement.copy(
                        isDeletingFolder = false,
                        deletePrompt = FolderDeletePromptState.Idle,
                        errorMessage = null
                    )
                )
            }
            return
        }

        scope.launch {
            _state.update { current ->
                val ready = current.folderManagement.deletePrompt as? FolderDeletePromptState.Ready
                current.copy(
                    folderError = null,
                    folderManagement = current.folderManagement.copy(
                        isDeletingFolder = true,
                        deletePrompt = ready?.copy(isDeleting = true) ?: current.folderManagement.deletePrompt,
                        errorMessage = null
                    )
                )
            }
            when (val result = deleteFolderUseCase(targetPath, moveContentsToParent)) {
                is AppResult.Success -> {
                    val parentPath = FolderPathUtils.parentPathOf(targetPath)
                    stagedFolders.update { set ->
                        deleteVirtualFolderSet(set, targetPath, moveContentsToParent)
                    }
                    safSubfolders.update { list ->
                        list.mapNotNull { folder ->
                            when {
                                !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
                                moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                                    ?.takeIf { it.isNotEmpty() }
                                else -> null
                            }
                        }.distinct()
                    }
                    _state.value.primaryRootUri?.takeIf { it.isNotBlank() }?.let(::refreshSafSubfolders)
                    _state.update { current ->
                        val updatedSelected = if (FolderPathUtils.isSameOrDescendant(current.selectedRelativePath, targetPath)) {
                            if (moveContentsToParent) {
                                FolderPathUtils.rewritePathPrefix(current.selectedRelativePath, targetPath, parentPath)
                                    ?: parentPath
                            } else {
                                parentPath
                            }
                        } else {
                            current.selectedRelativePath
                        }
                        current.copy(
                            selectedRelativePath = updatedSelected,
                            folderError = null,
                            folderManagement = current.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = null
                            )
                        )
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            folderError = result.error.message,
                            folderManagement = it.folderManagement.copy(
                                isDeletingFolder = false,
                                deletePrompt = FolderDeletePromptState.Idle,
                                errorMessage = result.error.message
                            )
                        )
                    }
                }
            }
        }
    }

    fun selectPlaylist(playlistId: Long?) {
        _state.update { it.copy(selectedPlaylistId = playlistId, playlistError = null) }
    }

    fun createPlaylist(rawName: String) {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(playlistError = "Informe um nome para a playlist.") }
            return
        }
        scope.launch {
            _state.update { it.copy(isCreatingPlaylist = true, playlistError = null) }
            try {
                val createdId = playlistRepository.createPlaylist(trimmed)
                lastCreatedPlaylistId = createdId
                _state.update { current ->
                    current.copy(
                        isCreatingPlaylist = false,
                        selectedPlaylistId = createdId,
                        playlistError = null
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isCreatingPlaylist = false,
                        playlistError = e.message ?: "Não foi possível criar a playlist."
                    )
                }
            }
        }
    }

    fun clearFolderError() {
        _state.update {
            it.copy(
                folderError = null,
                folderManagement = it.folderManagement.copy(errorMessage = null)
            )
        }
    }

    fun clearPlaylistError() {
        _state.update { it.copy(playlistError = null) }
    }

    fun clearEnqueueError() {
        _state.update { it.copy(enqueueError = null) }
    }

    suspend fun enqueue(): AppResult<EnqueueActionResult, DomainError> {
        // ADR-06 Part B.3: abort any in-flight Python inspection immediately before queuing work.
        cancelActiveInspections()
        val snapshot = _state.value
        return if (snapshot.isPlaylistMode) {
            enqueueBatch(snapshot)
        } else {
            enqueueSingle(snapshot)
        }
    }

    private suspend fun enqueueBatch(
        snapshot: DownloadConfigState
    ): AppResult<EnqueueActionResult, DomainError> {
        val info: PlaylistInfo = snapshot.playlistInfo
            ?: return failEnqueue(
                DomainError.InvalidInput("Aguarde a análise da playlist antes de enfileirar.")
            )

        if (snapshot.needsStorageSetup) {
            return failEnqueue(
                DomainError.PermissionDenied(
                    "Configure a pasta principal (SAF) no TuneVault antes de salvar downloads."
                )
            )
        }

        val effectiveMode = if (snapshot.selectedMode == DownloadMode.ALBUM_TO_SLICE) {
            DownloadMode.SINGLE_AUDIO
        } else {
            snapshot.selectedMode
        }

        _state.update { it.copy(isEnqueuing = true, enqueueError = null) }
        val result = enqueuePlaylistBatchUseCase(
            EnqueuePlaylistBatchParams(
                playlistInfo = info,
                selectedYoutubeIds = snapshot.selectedPlaylistEntryIds,
                mode = effectiveMode,
                albumTitle = snapshot.playlistAlbumTitleInput.ifBlank { info.title },
                artistName = snapshot.playlistArtistInput.ifBlank { info.uploader.orEmpty() }
                    .takeIf { it.isNotBlank() },
                targetRelativePath = snapshot.selectedRelativePath,
                targetPlaylistId = snapshot.selectedPlaylistId,
                createLocalPlaylistForBatch = snapshot.createLocalPlaylistForBatch,
                applyTrackNumberingAndMetadata = snapshot.applyBatchNumberingAndMetadata,
                videoQuality = snapshot.selectedVideoQuality,
                audioFormat = snapshot.selectedAudioFormat
            )
        )

        return when (result) {
            is AppResult.Success -> {
                _state.update { it.copy(isEnqueuing = false, enqueueError = null) }
                AppResult.Success(EnqueueActionResult.Batch(result.data))
            }
            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        isEnqueuing = false,
                        enqueueError = result.error.message
                    )
                }
                result
            }
        }
    }

    private suspend fun enqueueSingle(
        snapshot: DownloadConfigState
    ): AppResult<EnqueueActionResult, DomainError> {
        if (!snapshot.hasValidUrl) {
            return failEnqueue(
                DomainError.InvalidInput("Informe um link válido do YouTube antes de baixar.")
            )
        }

        if (snapshot.selectedMode != DownloadMode.ALBUM_TO_SLICE && snapshot.needsStorageSetup) {
            return failEnqueue(
                DomainError.PermissionDenied(
                    "Configure a pasta principal (SAF) no TuneVault antes de salvar downloads."
                )
            )
        }

        val durationMs = snapshot.videoInfo?.durationMs?.takeIf { it > 0L }
        val trimValidationError = computeTrimError(
            enabled = snapshot.trimEnabled,
            mode = snapshot.selectedMode,
            startText = snapshot.trimStartText,
            endText = snapshot.trimEndText,
            durationMs = durationMs
        )
        if (trimValidationError != null) {
            val error = DomainError.InvalidInput(trimValidationError)
            _state.update { it.copy(trimError = trimValidationError, enqueueError = error.message) }
            return AppResult.Failure(error)
        }

        val trimStartMs = if (snapshot.selectedMode == DownloadMode.SINGLE_AUDIO && snapshot.trimEnabled) {
            snapshot.trimStartText.trim().takeIf { it.isNotEmpty() }?.let(TimeFormatters::parseToMillis)
        } else {
            null
        }
        val trimEndMs = if (snapshot.selectedMode == DownloadMode.SINGLE_AUDIO && snapshot.trimEnabled) {
            snapshot.trimEndText.trim().takeIf { it.isNotEmpty() }?.let(TimeFormatters::parseToMillis)
        } else {
            null
        }

        val effectiveAudioTrackKeys = if (snapshot.selectedMode == DownloadMode.VIDEO) {
            snapshot.selectedAudioTrackKeys
        } else {
            snapshot.selectedAudioTrackKeys.take(1)
        }

        _state.update { it.copy(isEnqueuing = true, enqueueError = null) }
        val result = enqueueDownloadUseCase(
            EnqueueDownloadParams(
                rawUrlOrText = snapshot.canonicalUrl,
                title = snapshot.videoInfo?.title ?: snapshot.displayTitle,
                mode = snapshot.selectedMode,
                targetRelativePath = snapshot.selectedRelativePath,
                targetPlaylistId = snapshot.selectedPlaylistId,
                videoQuality = snapshot.selectedVideoQuality,
                audioFormat = snapshot.selectedAudioFormat,
                trimStartMs = trimStartMs,
                trimEndMs = trimEndMs,
                knownDurationMs = durationMs,
                selectedAudioTrackKeys = effectiveAudioTrackKeys
            )
        )

        return when (result) {
            is AppResult.Success -> {
                _state.update { it.copy(isEnqueuing = false, enqueueError = null) }
                AppResult.Success(EnqueueActionResult.Single(result.data))
            }
            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        isEnqueuing = false,
                        enqueueError = result.error.message
                    )
                }
                result
            }
        }
    }

    private fun failEnqueue(error: DomainError): AppResult.Failure<DomainError> {
        _state.update { it.copy(enqueueError = error.message) }
        return AppResult.Failure(error)
    }

    fun resetAfterEnqueue() {
        cancelActiveInspections()
        userChangedVideoQuality = false
        userChangedAudioFormat = false
        _state.update { current ->
            current.copy(
                rawInput = "",
                canonicalUrl = "",
                youtubeId = "",
                isInspecting = false,
                isRefiningMetadata = false,
                videoInfo = null,
                inspectError = null,
                detectedTarget = null,
                inspectionScope = TargetInspectionScope.SINGLE_VIDEO,
                playlistUrl = "",
                playlistId = "",
                isInspectingPlaylist = false,
                playlistInfo = null,
                playlistInspectError = null,
                selectedPlaylistEntryIds = emptySet(),
                playlistAlbumTitleInput = "",
                playlistArtistInput = "",
                createLocalPlaylistForBatch = true,
                applyBatchNumberingAndMetadata = true,
                selectedAudioTrackKeys = emptyList(),
                showAllAudioTracks = false,
                trimEnabled = false,
                trimStartText = "",
                trimEndText = "",
                trimError = null,
                isEnqueuing = false,
                enqueueError = null,
                reconfiguringTaskIds = emptySet()
            )
        }
    }

    private fun currentPhysicalFolders(): List<String> =
        latestDbFolders + safSubfolders.value

    private fun refreshSafSubfolders(treeUri: String) {
        scope.launch {
            when (val result = storageGateway.listSubfolders(treeUri)) {
                is AppResult.Success -> safSubfolders.value = result.data
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun mergeFolders(
        dbFolders: List<String>,
        listedSafFolders: List<String>,
        createdFolders: Set<String>
    ): List<String> = buildSet {
        dbFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
        listedSafFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
        createdFolders.forEach { raw ->
            normalizeFolderPath(raw).takeIf { it.isNotEmpty() }?.let(::add)
        }
    }.sortedWith(String.CASE_INSENSITIVE_ORDER)

    private fun pickBestMatchingQuality(
        preferred: VideoQuality,
        availableHeights: List<Int>
    ): VideoQuality {
        if (availableHeights.isEmpty() || preferred.heightPx in availableHeights) {
            return preferred
        }
        val maxAvailable = availableHeights.maxOrNull() ?: return preferred
        return VideoQuality.entries.firstOrNull { it.heightPx <= maxAvailable }
            ?: VideoQuality.P360
    }

    private fun reconcileAudioTrackSelection(
        availableTracks: List<AudioTrackOption>,
        existingKeys: List<String>,
        mode: DownloadMode
    ): List<String> {
        if (availableTracks.size <= 1) return emptyList()
        val defaultTrack = availableTracks.firstOrNull { it.isOriginal } ?: availableTracks.first()
        if (existingKeys.isEmpty()) return listOf(defaultTrack.selectionKey)

        val matched = existingKeys
            .mapNotNull { rawKey ->
                val clean = rawKey.trim()
                if (clean.isEmpty()) return@mapNotNull null
                availableTracks.firstOrNull { it.selectionKey == clean }
                    ?: AudioLanguageFormatter.parseSelectionKey(clean)?.let { parsed ->
                        availableTracks.firstOrNull { option ->
                            option.role == parsed.role &&
                                AudioLanguageFormatter.canonicalBaseLanguage(option.languageCode) == parsed.baseLanguage
                        }
                    }
            }
            .map { it.selectionKey }
            .distinct()

        val resolved = matched.ifEmpty { listOf(defaultTrack.selectionKey) }
        return if (mode == DownloadMode.VIDEO) resolved else resolved.take(1)
    }

    private data class ConfigEnvironment(
        val primaryRootUri: String?,
        val defaultVideoQuality: VideoQuality,
        val defaultAudioFormat: AudioFormat,
        val playlists: List<com.personal.tunevault.domain.model.Playlist>,
        val mergedFolders: List<String>,
        val virtualOnlyFolders: Set<String>
    )

    companion object {
        internal fun cleanAlbumTitle(rawTitle: String): String =
            rawTitle
                .trim()
                .removePrefix("Album - ")
                .removePrefix("Album – ")
                .trim()

        internal fun cleanArtistName(rawUploader: String?): String? =
            rawUploader
                ?.trim()
                ?.removeSuffix(" - Topic")
                ?.removeSuffix(" – Topic")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        internal fun normalizeFolderPath(rawPath: String): String =
            rawPath
                .replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "." && it != ".." }
                .joinToString(separator = "/")

        internal fun computeTrimError(
            enabled: Boolean,
            mode: DownloadMode,
            startText: String,
            endText: String,
            durationMs: Long?
        ): String? {
            if (!enabled || mode != DownloadMode.SINGLE_AUDIO) return null

            val cleanStart = startText.trim()
            val cleanEnd = endText.trim()
            val parsedStart = if (cleanStart.isEmpty()) {
                null
            } else {
                TimeFormatters.parseToMillis(cleanStart)
                    ?: return "Use o formato MM:SS ou H:MM:SS no início."
            }
            val parsedEnd = if (cleanEnd.isEmpty()) {
                null
            } else {
                TimeFormatters.parseToMillis(cleanEnd)
                    ?: return "Use o formato MM:SS ou H:MM:SS no fim."
            }

            if (parsedStart != null && durationMs != null && parsedStart >= durationMs) {
                return "O início deve ser menor que ${TimeFormatters.formatDisplay(durationMs)}."
            }
            if (parsedEnd != null) {
                val baseStart = parsedStart ?: 0L
                if (parsedEnd <= baseStart) {
                    return "O fim deve ser maior que o início."
                }
                if (durationMs != null && parsedEnd > durationMs) {
                    return "O fim não pode ultrapassar ${TimeFormatters.formatDisplay(durationMs)}."
                }
            }
            return null
        }
    }
}
