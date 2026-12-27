package com.personal.tunevault.worker

import android.content.Context
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.data.media.ffmpeg.ImageFormatSniffer
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzHttpClient
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.repository.SlicingDraftRepository
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.usecase.slice.AlbumSliceJobSpec
import com.personal.tunevault.domain.usecase.slice.SliceAlbumUseCase
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Background `mediaProcessing` (API 35+, `dataSync` fallback on API 29–34) worker that slices an
 * album draft via FFmpeg, copies tagged tracks to public SAF storage, indexes them in Room, and
 * gracefully stops FFmpeg + cleans temp files when Android triggers `onTimeout()` (ADR-04, ADR-05).
 */
@HiltWorker
class AlbumSliceWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sliceAlbumUseCase: SliceAlbumUseCase,
    private val slicingDraftRepository: SlicingDraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val storageGateway: StorageGateway,
    private val audioSlicerGateway: AudioSlicerGateway,
    @param:MusicBrainzHttpClient private val httpClient: HttpClient
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val draftId = inputData.getLong(KEY_DRAFT_ID, -1L)
        if (draftId <= 0L) {
            return Result.failure(workDataOf(KEY_ERROR to "ID do rascunho de fatiamento ausente."))
        }

        val draft = slicingDraftRepository.getDraftById(draftId)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Rascunho não encontrado (id=$draftId)."))

        if (draft.segments.isEmpty()) {
            return Result.failure(workDataOf(KEY_ERROR to "Nenhuma faixa definida no rascunho."))
        }

        val targetTreeUri = inputData.getString(KEY_TARGET_TREE_URI)?.takeIf { it.isNotBlank() }
            ?: resolvePrimaryTreeUri()
            ?: return Result.failure(
                workDataOf(KEY_ERROR to "Nenhuma pasta raiz SAF configurada para salvar as faixas.")
            )

        val processId = "slice_draft_${draftId}_${id}"
        val workDir = File(applicationContext.cacheDir, "slices/$processId")
        workDir.mkdirs()

        val notificationId = WorkerNotificationHelper.SLICE_NOTIFICATION_BASE_ID +
            ((draftId.hashCode() and 0x7FFFFFFF) % 500)
        val totalTracks = draft.segments.size

        runCatching {
            setForeground(
                WorkerNotificationHelper.buildSliceForegroundInfo(
                    context = applicationContext,
                    workerId = id,
                    notificationId = notificationId,
                    title = draft.albumTitle.ifBlank { "Fatiando álbum" },
                    contentText = "Preparando $totalTracks faixas…",
                    currentTrack = 0,
                    totalTracks = totalTracks,
                    indeterminate = true
                )
            )
        }

        return try {
            val localSourcePath = resolveLocalSourcePath(
                rawSourcePath = draft.sourceFilePath,
                workDir = workDir
            ) ?: return Result.failure(
                workDataOf(KEY_ERROR to "Não foi possível acessar o arquivo de áudio de origem.")
            )

            val outputFormat = inputData.getString(KEY_OUTPUT_FORMAT)?.let { raw ->
                AudioFormat.entries.firstOrNull {
                    it.name.equals(raw, ignoreCase = true) ||
                        it.extension.equals(raw, ignoreCase = true)
                }
            }
            val deleteSourceAfterSlice = inputData.getBoolean(KEY_DELETE_SOURCE_AFTER_SLICE, false)
            val targetPlaylistId = inputData.getLong(KEY_TARGET_PLAYLIST_ID, -1L)
                .takeIf { it > 0L }
            val playlistName = inputData.getString(KEY_PLAYLIST_NAME)?.takeIf { it.isNotBlank() }
            val sourceDocumentUriToDelete = inputData.getString(KEY_SOURCE_DOCUMENT_URI)
                ?.takeIf { deleteSourceAfterSlice && it.isNotBlank() }

            val resolvedCoverArtPath = resolveOfflineCoverArt(
                draftId = draftId,
                rawCoverArtPath = draft.coverArtPath
            )

            val request = SliceRequest(
                processId = processId,
                sourceFilePath = localSourcePath,
                workDirectoryPath = workDir.absolutePath,
                targetTreeUri = targetTreeUri,
                targetRelativePath = draft.targetRelativePath,
                albumTitle = draft.albumTitle,
                artistName = draft.artistName,
                coverArtPath = resolvedCoverArtPath,
                outputFormat = outputFormat,
                segments = draft.segments
            )

            val jobSpec = AlbumSliceJobSpec(
                request = request,
                draftId = draft.id,
                createPlaylist = draft.createPlaylist && targetPlaylistId == null,
                playlistName = playlistName ?: draft.albumTitle,
                targetPlaylistId = targetPlaylistId,
                sourceYoutubeId = draft.sourceYoutubeUrl?.let(YoutubeUrlSanitizer::extractVideoId),
                thumbnailPath = resolvedCoverArtPath?.takeUnless {
                    it.startsWith("http://", ignoreCase = true) ||
                        it.startsWith("https://", ignoreCase = true)
                },
                sourceDocumentUriToDelete = sourceDocumentUriToDelete
            )

            when (
                val result = sliceAlbumUseCase(jobSpec) { currentTrack, total, trackTitle ->
                    runCatching {
                        setForeground(
                            WorkerNotificationHelper.buildSliceForegroundInfo(
                                context = applicationContext,
                                workerId = id,
                                notificationId = notificationId,
                                title = draft.albumTitle.ifBlank { "Fatiando álbum" },
                                contentText = "Fatiando faixa $currentTrack de $total: $trackTitle",
                                currentTrack = currentTrack,
                                totalTracks = total,
                                indeterminate = false
                            )
                        )
                    }
                    setProgress(
                        workDataOf(
                            KEY_CURRENT_TRACK to currentTrack,
                            KEY_TOTAL_TRACKS to total,
                            KEY_TRACK_TITLE to trackTitle
                        )
                    )
                }
            ) {
                is AppResult.Success -> {
                    val summary = result.data
                    if (!summary.cancelled && deleteSourceAfterSlice) {
                        deleteLocalSourceIfManaged(draft.sourceFilePath)
                    }
                    Result.success(
                        workDataOf(
                            KEY_DRAFT_ID to draftId,
                            KEY_CREATED_COUNT to summary.createdMediaIds.size,
                            KEY_PLAYLIST_ID to (summary.playlistId ?: -1L),
                            KEY_CANCELLED to summary.cancelled
                        )
                    )
                }
                is AppResult.Failure -> {
                    Result.failure(
                        workDataOf(
                            KEY_DRAFT_ID to draftId,
                            KEY_ERROR to result.error.message
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            val timedOut = isForegroundTimeout()
            withContext(NonCancellable) {
                if (timedOut) {
                    handleForegroundTimeout(processId = processId, workDir = workDir)
                } else {
                    audioSlicerGateway.cancelProcess(processId)
                    runCatching { workDir.deleteRecursively() }
                }
            }
            Result.failure(
                workDataOf(
                    KEY_DRAFT_ID to draftId,
                    KEY_TIMED_OUT to timedOut,
                    KEY_ERROR to if (timedOut) {
                        "Tempo limite de processamento atingido (onTimeout). O rascunho foi preservado."
                    } else {
                        "Fatiamento cancelado."
                    }
                )
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Graceful `onTimeout()` handler for Android 15/16 `mediaProcessing` foreground limits (ADR-05 item 3).
     * Immediately kills FFmpeg, cleans temp files, and preserves the [com.personal.tunevault.domain.model.SlicingDraft]
     * and original source audio so the user can retry without losing edits.
     */
    internal suspend fun handleForegroundTimeout(
        processId: String,
        workDir: File
    ) {
        audioSlicerGateway.cancelProcess(processId)
        runCatching { workDir.deleteRecursively() }
    }

    private suspend fun resolveLocalSourcePath(
        rawSourcePath: String,
        workDir: File
    ): String? {
        if (!rawSourcePath.startsWith("content://", ignoreCase = true)) {
            return rawSourcePath.takeIf { File(it).exists() }
        }

        val mediaFileName = mediaRepository.getMediaByDocumentUri(rawSourcePath)?.fileName
        val ext = mediaFileName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
            ?: "m4a"

        val localCopy = File(workDir, "source_input.$ext")
        return when (
            val copyResult = storageGateway.copySafFileToLocal(
                documentUri = rawSourcePath,
                localDestPath = localCopy.absolutePath
            )
        ) {
            is AppResult.Success -> copyResult.data
            is AppResult.Failure -> null
        }
    }

    private suspend fun resolveOfflineCoverArt(
        draftId: Long,
        rawCoverArtPath: String?
    ): String? {
        val raw = rawCoverArtPath?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
            return raw
        }
        return try {
            val response = httpClient.get(raw) {
                header(HttpHeaders.UserAgent, MusicBrainzApiClient.USER_AGENT)
            }
            if (!response.status.isSuccess()) return raw
            val bytes = response.readRawBytes()
            if (bytes.isEmpty()) return raw
            val thumbsDir = File(applicationContext.filesDir, "thumbnails")
            thumbsDir.mkdirs()
            val detectedExt = ImageFormatSniffer.detectExtension(bytes, raw)
            val target = File(thumbsDir, "cover_draft_${draftId}.$detectedExt")
            target.writeBytes(bytes)
            target.absolutePath
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            raw
        }
    }

    private suspend fun resolvePrimaryTreeUri(): String? {
        val preferred = preferencesRepository.getPreferences().primaryRootUri
        if (!preferred.isNullOrBlank()) return preferred
        val roots = mediaRepository.getMonitoredRootsSnapshot()
        return roots.firstOrNull { it.isPrimaryRoot }?.treeUri
            ?: roots.firstOrNull()?.treeUri
    }

    private fun deleteLocalSourceIfManaged(sourceFilePath: String) {
        if (sourceFilePath.startsWith("content://", ignoreCase = true)) return
        val managedRoot = File(applicationContext.filesDir, "album_sources").absolutePath
        val sourceFile = File(sourceFilePath)
        if (sourceFile.absolutePath.startsWith(managedRoot)) {
            runCatching { sourceFile.delete() }
            sourceFile.parentFile?.takeIf { dir ->
                dir.absolutePath != managedRoot && dir.listFiles().isNullOrEmpty()
            }?.let { dir -> runCatching { dir.delete() } }
        }
    }

    private fun isForegroundTimeout(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            isForegroundTimeoutStopReason(stopReason)

    private fun isForegroundTimeoutStopReason(reason: Int): Boolean =
        reason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ||
            reason == WorkInfo.STOP_REASON_TIMEOUT

    companion object {
        const val KEY_DRAFT_ID = "draft_id"
        const val KEY_OUTPUT_FORMAT = "output_format"
        const val KEY_DELETE_SOURCE_AFTER_SLICE = "delete_source_after_slice"
        const val KEY_TARGET_PLAYLIST_ID = "target_playlist_id"
        const val KEY_PLAYLIST_NAME = "playlist_name"
        const val KEY_TARGET_TREE_URI = "target_tree_uri"
        const val KEY_SOURCE_DOCUMENT_URI = "source_document_uri"

        const val KEY_CURRENT_TRACK = "current_track"
        const val KEY_TOTAL_TRACKS = "total_tracks"
        const val KEY_TRACK_TITLE = "track_title"
        const val KEY_CREATED_COUNT = "created_count"
        const val KEY_PLAYLIST_ID = "playlist_id"
        const val KEY_CANCELLED = "cancelled"
        const val KEY_TIMED_OUT = "timed_out"
        const val KEY_ERROR = "error"

        const val TAG_SLICE = "tunevault_slice"

        fun uniqueWorkName(draftId: Long): String = "slice_draft_$draftId"

        fun createRequest(
            draftId: Long,
            outputFormat: AudioFormat? = null,
            deleteSourceAfterSlice: Boolean = false,
            targetPlaylistId: Long? = null,
            playlistName: String? = null,
            targetTreeUri: String? = null,
            sourceDocumentUri: String? = null
        ): OneTimeWorkRequest = OneTimeWorkRequestBuilder<AlbumSliceWorker>()
            .setInputData(
                workDataOf(
                    KEY_DRAFT_ID to draftId,
                    KEY_OUTPUT_FORMAT to outputFormat?.name,
                    KEY_DELETE_SOURCE_AFTER_SLICE to deleteSourceAfterSlice,
                    KEY_TARGET_PLAYLIST_ID to (targetPlaylistId ?: -1L),
                    KEY_PLAYLIST_NAME to playlistName,
                    KEY_TARGET_TREE_URI to targetTreeUri,
                    KEY_SOURCE_DOCUMENT_URI to sourceDocumentUri
                )
            )
            .addTag(TAG_SLICE)
            .build()

        fun enqueue(
            workManager: WorkManager,
            draftId: Long,
            outputFormat: AudioFormat? = null,
            deleteSourceAfterSlice: Boolean = false,
            targetPlaylistId: Long? = null,
            playlistName: String? = null,
            targetTreeUri: String? = null,
            sourceDocumentUri: String? = null,
            replaceExisting: Boolean = true
        ) {
            val policy = if (replaceExisting) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.KEEP
            }
            workManager.enqueueUniqueWork(
                uniqueWorkName(draftId),
                policy,
                createRequest(
                    draftId = draftId,
                    outputFormat = outputFormat,
                    deleteSourceAfterSlice = deleteSourceAfterSlice,
                    targetPlaylistId = targetPlaylistId,
                    playlistName = playlistName,
                    targetTreeUri = targetTreeUri,
                    sourceDocumentUri = sourceDocumentUri
                )
            )
        }
    }
}
