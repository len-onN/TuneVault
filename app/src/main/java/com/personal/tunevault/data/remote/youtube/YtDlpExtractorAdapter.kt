package com.personal.tunevault.data.remote.youtube

import android.content.Context
import android.media.MediaMetadataRetriever
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.core.common.map
import com.personal.tunevault.data.local.saf.SupportedMediaFormats
import com.personal.tunevault.data.media.NativeBinaryInitializer
import com.personal.tunevault.domain.model.AudioStreamProbe
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadProgress
import com.personal.tunevault.domain.model.DownloadRequest
import com.personal.tunevault.domain.model.DownloadResult
import com.personal.tunevault.domain.model.ExtractorUpdateStatus
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.PlaylistInfo
import com.personal.tunevault.domain.model.VideoComment
import com.personal.tunevault.domain.model.VideoInfo
import com.personal.tunevault.domain.repository.PreferencesRepository
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.NoOpDiagnosticLogger
import com.personal.tunevault.domain.service.VideoExtractorGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.SanitizedYoutubeTarget
import com.personal.tunevault.domain.util.YoutubeUrlSanitizer
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Concrete [VideoExtractorGateway] backed by `io.github.junkfood02.youtubedl-android` (ADR-01, ADR-03)
 * with automatic first-run `yt-dlp` bootstrap (`NIGHTLY` with `STABLE` fallback) and multi-stage
 * recovery for YouTube `HTTP Error 403: Forbidden` / SABR stream rejections.
 */
@Singleton
class YtDlpExtractorAdapter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val nativeInitializer: NativeBinaryInitializer,
    private val engine: YtDlpEngine,
    private val requestBuilder: YtDlpRequestBuilder,
    private val preferencesRepository: PreferencesRepository,
    private val json: Json,
    private val dispatchers: DispatcherProvider,
    private val diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
) : VideoExtractorGateway {

    private val updateMutex = Mutex()
    private val executionGate = ExtractorExecutionGate()
    private val cancelledProcessIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    internal var lastAutoUpdateAttemptMs: Long = Long.MIN_VALUE / 2

    internal var clock: () -> Long = { System.currentTimeMillis() }

    internal var localMediaProber: (File) -> LocalFileProbe = ::probeLocalMediaFile

    internal val inspectionCache = InspectionMetadataCache(clock = { clock() })
    internal val workingClientCache = WorkingPlayerClientCache(clock = { clock() })

    override suspend fun ensureInitialized(): AppResult<Unit, DomainError> =
        nativeInitializer.ensureInitialized().map { }

    override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(url)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        inspectionCache.getVideo(sanitized.canonicalUrl)?.let { cached ->
            return AppResult.Success(cached)
        }

        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> {
                recordFailure(
                    category = DiagnosticCategory.INSPECT_VIDEO,
                    operation = "fetchVideoInfo.init",
                    summaryMessage = initResult.error.message,
                    targetUrlOrPath = sanitized.canonicalUrl,
                    stageTrail = "init",
                    technicalDetails = formatDomainErrorDetails(initResult.error)
                )
                return initResult
            }
            is AppResult.Success -> Unit
        }

        val result = executeInspectionWithRecovery(
            category = DiagnosticCategory.INSPECT_VIDEO,
            operation = "fetchVideoInfo",
            targetUrl = sanitized.canonicalUrl
        ) { clientsOverride ->
            executeVideoInfoAttempt(
                canonicalUrl = sanitized.canonicalUrl,
                fallbackYoutubeId = sanitized.videoId,
                clientsOverride = clientsOverride
            )
        }
        if (result is AppResult.Success) {
            inspectionCache.putVideo(sanitized.canonicalUrl, result.data)
        }
        return result
    }

    private suspend fun executeVideoInfoAttempt(
        canonicalUrl: String,
        fallbackYoutubeId: String,
        clientsOverride: String?
    ): AppResult<VideoInfo, DomainError> {
        val processId = "info_${UUID.randomUUID()}"
        val ytRequest = requestBuilder.buildVideoInfoRequest(
            canonicalUrl = canonicalUrl,
            youtubePlayerClientsOverride = clientsOverride
        )

        return executionGate.withReadLock {
            withContext(dispatchers.io) {
                try {
                    val response = engine.execute(ytRequest, processId)
                    val info = YtDlpJsonParser.parseVideoInfo(
                        rawJson = response.out,
                        fallbackCanonicalUrl = canonicalUrl,
                        fallbackYoutubeId = fallbackYoutubeId,
                        json = json
                    )
                    AppResult.Success(info)
                } catch (e: CancellationException) {
                    runCatching { engine.destroyProcessById(processId) }
                    throw e
                } catch (e: YoutubeDL.CanceledException) {
                    AppResult.Failure(DomainError.Extraction("Consulta de metadados cancelada.", e))
                } catch (e: YoutubeDLException) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Não foi possível obter os metadados do vídeo: ${e.message}",
                            cause = e
                        )
                    )
                } catch (e: Exception) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Erro inesperado ao inspecionar vídeo: ${e.message}",
                            cause = e
                        )
                    )
                } finally {
                    cancelledProcessIds.remove(processId)
                }
            }
        }
    }

    override suspend fun fetchPlaylistInfo(
        url: String,
        maxEntries: Int
    ): AppResult<PlaylistInfo, DomainError> {
        val target = when (val result = YoutubeUrlSanitizer.sanitizeTargetOrError(url)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        val (playlistId, canonicalPlaylistUrl) = when (target) {
            is SanitizedYoutubeTarget.PlaylistOnly -> target.playlistId to target.canonicalPlaylistUrl
            is SanitizedYoutubeTarget.VideoInPlaylist -> target.playlistId to target.canonicalPlaylistUrl
            is SanitizedYoutubeTarget.SingleVideo -> return AppResult.Failure(
                DomainError.InvalidInput("O link informado não contém uma playlist válida do YouTube.")
            )
        }

        val cacheKey = "$canonicalPlaylistUrl|$maxEntries"
        inspectionCache.getPlaylist(cacheKey)?.let { cached ->
            return AppResult.Success(cached)
        }

        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> {
                recordFailure(
                    category = DiagnosticCategory.INSPECT_PLAYLIST,
                    operation = "fetchPlaylistInfo.init",
                    summaryMessage = initResult.error.message,
                    targetUrlOrPath = canonicalPlaylistUrl,
                    stageTrail = "init",
                    technicalDetails = formatDomainErrorDetails(initResult.error)
                )
                return initResult
            }
            is AppResult.Success -> Unit
        }

        val result = executeInspectionWithRecovery(
            category = DiagnosticCategory.INSPECT_PLAYLIST,
            operation = "fetchPlaylistInfo",
            targetUrl = canonicalPlaylistUrl
        ) { clientsOverride ->
            executePlaylistInfoAttempt(
                canonicalPlaylistUrl = canonicalPlaylistUrl,
                fallbackPlaylistId = playlistId,
                maxEntries = maxEntries,
                clientsOverride = clientsOverride
            )
        }

        if (result is AppResult.Success) {
            if (result.data.availableEntries.isEmpty()) {
                val emptyMessage = "Nenhuma faixa disponível encontrada nesta playlist."
                recordFailure(
                    category = DiagnosticCategory.INSPECT_PLAYLIST,
                    operation = "fetchPlaylistInfo",
                    summaryMessage = emptyMessage,
                    targetUrlOrPath = canonicalPlaylistUrl,
                    contextTitle = result.data.title.takeIf { it.isNotBlank() },
                    stageTrail = "$STAGE_DEFAULT_LABEL: empty_available_entries",
                    technicalDetails = "entries=${result.data.entries.size}, unavailableCount=${result.data.unavailableCount}",
                    severity = DiagnosticSeverity.WARNING
                )
                return AppResult.Failure(DomainError.NotFound(emptyMessage))
            }
            inspectionCache.putPlaylist(cacheKey, result.data)
        }
        return result
    }

    private suspend fun <T> executeInspectionWithRecovery(
        category: DiagnosticCategory,
        operation: String,
        targetUrl: String,
        attemptBlock: suspend (clientsOverride: String?) -> AppResult<T, DomainError>
    ): AppResult<T, DomainError> {
        val stageTrail = mutableListOf<String>()
        val stageDetails = mutableListOf<String>()
        val stickyClient = workingClientCache.getValidClient()

        if (stickyClient != null) {
            val stickyAttempt = attemptBlock(stickyClient)
            if (stickyAttempt is AppResult.Success) return stickyAttempt

            val stickyFailure = (stickyAttempt as AppResult.Failure).error
            val stickyCause = (stickyFailure as? DomainError.Extraction)?.cause
            if (isCancellationCause(stickyCause)) return stickyAttempt

            appendStageFailure(
                stageLabel = "StageSticky($stickyClient)",
                message = stickyFailure.message,
                cause = stickyCause,
                stageTrail = stageTrail,
                stageDetails = stageDetails
            )
            if (stickyCause == null || !isRecoverableYoutubeBlock(stickyCause)) {
                recordFailure(
                    category = category,
                    operation = operation,
                    summaryMessage = stickyFailure.message,
                    targetUrlOrPath = targetUrl,
                    stageTrail = stageTrail.joinToString(" -> "),
                    technicalDetails = stageDetails.joinToString("\n\n")
                )
                return stickyAttempt
            }
            workingClientCache.clear()
        }

        var lastResult = attemptBlock(null)
        if (lastResult is AppResult.Success) return lastResult

        var lastFailure = (lastResult as AppResult.Failure).error
        var lastCause = (lastFailure as? DomainError.Extraction)?.cause
        if (isCancellationCause(lastCause)) return lastResult

        appendStageFailure(
            stageLabel = STAGE_DEFAULT_LABEL,
            message = lastFailure.message,
            cause = lastCause,
            stageTrail = stageTrail,
            stageDetails = stageDetails
        )
        if (lastCause == null || !isRecoverableYoutubeBlock(lastCause)) {
            recordFailure(
                category = category,
                operation = operation,
                summaryMessage = lastFailure.message,
                targetUrlOrPath = targetUrl,
                stageTrail = stageTrail.joinToString(" -> "),
                technicalDetails = stageDetails.joinToString("\n\n")
            )
            return lastResult
        }

        val updateResult = performExtractorUpdate(forceCheck = false)
        val updated = updateResult is AppResult.Success && updateResult.data.updated

        if (updated) {
            lastResult = attemptBlock(null)
            if (lastResult is AppResult.Success) return lastResult

            lastFailure = (lastResult as AppResult.Failure).error
            lastCause = (lastFailure as? DomainError.Extraction)?.cause
            if (isCancellationCause(lastCause)) return lastResult

            appendStageFailure(
                stageLabel = STAGE_UPDATE_LABEL,
                message = lastFailure.message,
                cause = lastCause,
                stageTrail = stageTrail,
                stageDetails = stageDetails
            )
            if (lastCause == null || !isRecoverableYoutubeBlock(lastCause)) {
                recordFailure(
                    category = category,
                    operation = operation,
                    summaryMessage = lastFailure.message,
                    targetUrlOrPath = targetUrl,
                    stageTrail = stageTrail.joinToString(" -> "),
                    technicalDetails = stageDetails.joinToString("\n\n")
                )
                return lastResult
            }
        }

        if (updated || stickyClient != FALLBACK_CLIENTS_PRIMARY) {
            lastResult = attemptBlock(FALLBACK_CLIENTS_PRIMARY)
            if (lastResult is AppResult.Success) {
                workingClientCache.recordSuccess(FALLBACK_CLIENTS_PRIMARY)
                return lastResult
            }
            lastFailure = (lastResult as AppResult.Failure).error
            lastCause = (lastFailure as? DomainError.Extraction)?.cause
            if (isCancellationCause(lastCause)) return lastResult

            appendStageFailure(
                stageLabel = "StageB($FALLBACK_CLIENTS_PRIMARY)",
                message = lastFailure.message,
                cause = lastCause,
                stageTrail = stageTrail,
                stageDetails = stageDetails
            )
            if (lastCause == null || !isRecoverableYoutubeBlock(lastCause)) {
                recordFailure(
                    category = category,
                    operation = operation,
                    summaryMessage = lastFailure.message,
                    targetUrlOrPath = targetUrl,
                    stageTrail = stageTrail.joinToString(" -> "),
                    technicalDetails = stageDetails.joinToString("\n\n")
                )
                return lastResult
            }
        }

        if (updated || stickyClient != FALLBACK_CLIENTS_SECONDARY) {
            lastResult = attemptBlock(FALLBACK_CLIENTS_SECONDARY)
            if (lastResult is AppResult.Success) {
                workingClientCache.recordSuccess(FALLBACK_CLIENTS_SECONDARY)
                return lastResult
            }
            lastFailure = (lastResult as AppResult.Failure).error
            lastCause = (lastFailure as? DomainError.Extraction)?.cause
            if (isCancellationCause(lastCause)) return lastResult

            appendStageFailure(
                stageLabel = "StageC($FALLBACK_CLIENTS_SECONDARY)",
                message = lastFailure.message,
                cause = lastCause,
                stageTrail = stageTrail,
                stageDetails = stageDetails
            )
        }

        recordFailure(
            category = category,
            operation = operation,
            summaryMessage = lastFailure.message,
            targetUrlOrPath = targetUrl,
            stageTrail = stageTrail.joinToString(" -> "),
            technicalDetails = stageDetails.joinToString("\n\n")
        )
        return lastResult
    }

    private suspend fun executePlaylistInfoAttempt(
        canonicalPlaylistUrl: String,
        fallbackPlaylistId: String,
        maxEntries: Int,
        clientsOverride: String?
    ): AppResult<PlaylistInfo, DomainError> {
        val processId = "playlist_${UUID.randomUUID()}"
        val ytRequest = requestBuilder.buildPlaylistInfoRequest(
            canonicalPlaylistUrl = canonicalPlaylistUrl,
            maxEntries = maxEntries,
            youtubePlayerClientsOverride = clientsOverride
        )

        return executionGate.withReadLock {
            withContext(dispatchers.io) {
                try {
                    val response = engine.execute(ytRequest, processId)
                    val info = YtDlpJsonParser.parsePlaylistInfo(
                        rawJson = response.out,
                        fallbackCanonicalUrl = canonicalPlaylistUrl,
                        fallbackPlaylistId = fallbackPlaylistId,
                        maxEntries = maxEntries,
                        json = json
                    )
                    AppResult.Success(info)
                } catch (e: CancellationException) {
                    runCatching { engine.destroyProcessById(processId) }
                    throw e
                } catch (e: YoutubeDL.CanceledException) {
                    AppResult.Failure(DomainError.Extraction("Consulta de playlist cancelada.", e))
                } catch (e: YoutubeDLException) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Não foi possível inspecionar a playlist: ${e.message}",
                            cause = e
                        )
                    )
                } catch (e: Exception) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Erro inesperado ao inspecionar playlist: ${e.message}",
                            cause = e
                        )
                    )
                } finally {
                    cancelledProcessIds.remove(processId)
                }
            }
        }
    }

    override suspend fun fetchTopComments(
        url: String,
        maxComments: Int
    ): AppResult<List<VideoComment>, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(url)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> {
                recordFailure(
                    category = DiagnosticCategory.INSPECT_VIDEO,
                    operation = "fetchTopComments.init",
                    summaryMessage = initResult.error.message,
                    targetUrlOrPath = sanitized.canonicalUrl,
                    stageTrail = "init",
                    technicalDetails = formatDomainErrorDetails(initResult.error)
                )
                return initResult
            }
            is AppResult.Success -> Unit
        }

        val processId = "comments_${UUID.randomUUID()}"
        val ytRequest = requestBuilder.buildTopCommentsRequest(
            canonicalUrl = sanitized.canonicalUrl,
            maxComments = maxComments
        )

        return executionGate.withReadLock {
            withContext(dispatchers.io) {
                try {
                    val response = engine.execute(ytRequest, processId)
                    val comments = YtDlpJsonParser.parseComments(response.out, json)
                    AppResult.Success(comments)
                } catch (e: CancellationException) {
                    runCatching { engine.destroyProcessById(processId) }
                    throw e
                } catch (e: YoutubeDL.CanceledException) {
                    AppResult.Failure(DomainError.Extraction("Busca de comentários cancelada.", e))
                } catch (e: YoutubeDLException) {
                    val error = DomainError.Extraction(
                        message = "Não foi possível buscar os comentários: ${e.message}",
                        cause = e
                    )
                    recordFailure(
                        category = DiagnosticCategory.INSPECT_VIDEO,
                        operation = "fetchTopComments",
                        summaryMessage = error.message,
                        targetUrlOrPath = sanitized.canonicalUrl,
                        stageTrail = "$STAGE_DEFAULT_LABEL: ${summarizeStageReason(e, error.message)}",
                        technicalDetails = formatStageDetailBlock(STAGE_DEFAULT_LABEL, error.message, e)
                    )
                    AppResult.Failure(error)
                } catch (e: Exception) {
                    val error = DomainError.Extraction(
                        message = "Erro inesperado ao buscar comentários: ${e.message}",
                        cause = e
                    )
                    recordFailure(
                        category = DiagnosticCategory.INSPECT_VIDEO,
                        operation = "fetchTopComments",
                        summaryMessage = error.message,
                        targetUrlOrPath = sanitized.canonicalUrl,
                        stageTrail = "$STAGE_DEFAULT_LABEL: ${summarizeStageReason(e, error.message)}",
                        technicalDetails = formatStageDetailBlock(STAGE_DEFAULT_LABEL, error.message, e)
                    )
                    AppResult.Failure(error)
                } finally {
                    cancelledProcessIds.remove(processId)
                }
            }
        }
    }

    override fun download(request: DownloadRequest): Flow<DownloadProgress> = channelFlow {
        val sanitized = YoutubeUrlSanitizer.sanitize(request.url)
        val effectiveRequest = if (sanitized != null) {
            request.copy(url = sanitized.canonicalUrl)
        } else {
            request
        }

        val initResult = nativeInitializer.ensureInitialized()
        if (initResult is AppResult.Failure) {
            recordFailure(
                category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                operation = "download.init",
                summaryMessage = initResult.error.message,
                targetUrlOrPath = effectiveRequest.url,
                taskId = effectiveRequest.processId,
                stageTrail = "init",
                technicalDetails = formatDomainErrorDetails(initResult.error)
            )
            send(DownloadProgress.Failed(initResult.error.message))
            return@channelFlow
        }

        val outputDir = File(effectiveRequest.outputDirectoryPath)
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            val dirError = "Não foi possível criar diretório temporário de download: ${outputDir.absolutePath}"
            recordFailure(
                category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                operation = "download.mkdirs",
                summaryMessage = dirError,
                targetUrlOrPath = outputDir.absolutePath,
                taskId = effectiveRequest.processId,
                stageTrail = "mkdirs",
                technicalDetails = dirError
            )
            send(DownloadProgress.Failed(dirError))
            return@channelFlow
        }

        cancelledProcessIds.remove(effectiveRequest.processId)
        val stageTrail = mutableListOf<String>()
        val stageDetails = mutableListOf<String>()

        try {
            // Fresh installs ship a static yt-dlp snapshot whose default YouTube client can trigger 403.
            if (!engine.hasCompletedOnlineUpdate() && effectiveRequest.processId !in cancelledProcessIds) {
                trySend(
                    DownloadProgress.Progress(
                        percent = 0,
                        etaSeconds = null,
                        line = "Atualizando motor yt-dlp…"
                    )
                )
                performExtractorUpdate(forceCheck = false)
            }

            if (effectiveRequest.processId in cancelledProcessIds) {
                send(DownloadProgress.Cancelled)
                return@channelFlow
            }

            val progressEmitter: (Int, Long?, String?) -> Unit = { percent, eta, line ->
                trySend(
                    DownloadProgress.Progress(
                        percent = percent,
                        etaSeconds = eta,
                        line = line
                    )
                )
            }

            val stickyClient = workingClientCache.getValidClient()
            var outcome: AttemptOutcome? = null

            // ADR-06 Part B.4: reuse last working fallback player_client immediately on tracks 2..N.
            if (stickyClient != null && effectiveRequest.processId !in cancelledProcessIds) {
                val stickyOutcome = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = stickyClient,
                    fromStickyCache = true,
                    onProgress = progressEmitter
                )
                if (stickyOutcome is AttemptOutcome.Failed && effectiveRequest.processId !in cancelledProcessIds) {
                    appendStageFailure(
                        stageLabel = "StageSticky($stickyClient)",
                        message = stickyOutcome.message,
                        cause = stickyOutcome.cause,
                        stageTrail = stageTrail,
                        stageDetails = stageDetails
                    )
                    if (isRecoverableYoutubeBlock(stickyOutcome.cause)) {
                        workingClientCache.clear()
                        cleanOutputDirectory(outputDir)
                    } else {
                        outcome = stickyOutcome
                    }
                } else {
                    outcome = stickyOutcome
                }
            }

            // Stage 0: Default yt-dlp clients.
            if (outcome == null && effectiveRequest.processId !in cancelledProcessIds) {
                outcome = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = null,
                    fromStickyCache = false,
                    onProgress = progressEmitter
                )
                if (outcome is AttemptOutcome.Failed && effectiveRequest.processId !in cancelledProcessIds) {
                    appendStageFailure(
                        stageLabel = STAGE_DEFAULT_LABEL,
                        message = outcome.message,
                        cause = outcome.cause,
                        stageTrail = stageTrail,
                        stageDetails = stageDetails
                    )
                }
            }

            var otaUpdated = false

            // Stage A: Self-update OTA and retry default clients if a newer binary was installed.
            if (outcome is AttemptOutcome.Failed &&
                isRecoverableYoutubeBlock(outcome.cause) &&
                effectiveRequest.processId !in cancelledProcessIds
            ) {
                val updateResult = performExtractorUpdate(forceCheck = false)
                if (effectiveRequest.processId in cancelledProcessIds) {
                    send(DownloadProgress.Cancelled)
                    return@channelFlow
                }
                if (updateResult is AppResult.Success && updateResult.data.updated) {
                    otaUpdated = true
                    cleanOutputDirectory(outputDir)
                    trySend(
                        DownloadProgress.Progress(
                            percent = 0,
                            etaSeconds = null,
                            line = "Motor yt-dlp atualizado. Tentando novamente…"
                        )
                    )
                    outcome = executeDownloadAttempt(
                        request = effectiveRequest,
                        outputDir = outputDir,
                        sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                        sanitizedVideoId = sanitized?.videoId.orEmpty(),
                        clientsOverride = null,
                        fromStickyCache = false,
                        onProgress = progressEmitter
                    )
                    if (outcome is AttemptOutcome.Failed && effectiveRequest.processId !in cancelledProcessIds) {
                        appendStageFailure(
                            stageLabel = STAGE_UPDATE_LABEL,
                            message = outcome.message,
                            cause = outcome.cause,
                            stageTrail = stageTrail,
                            stageDetails = stageDetails
                        )
                    }
                }
            }

            // Stage B: Alternative clients without PO-Token requirement (1/2).
            if (outcome is AttemptOutcome.Failed &&
                isRecoverableYoutubeBlock(outcome.cause) &&
                effectiveRequest.processId !in cancelledProcessIds &&
                (otaUpdated || stickyClient != FALLBACK_CLIENTS_PRIMARY)
            ) {
                cleanOutputDirectory(outputDir)
                trySend(
                    DownloadProgress.Progress(
                        percent = 0,
                        etaSeconds = null,
                        line = "Tentando cliente alternativo do YouTube (1/2)…"
                    )
                )
                val stageB = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = FALLBACK_CLIENTS_PRIMARY,
                    fromStickyCache = false,
                    onProgress = progressEmitter
                )
                outcome = stageB
                if (stageB is AttemptOutcome.Failed && effectiveRequest.processId !in cancelledProcessIds) {
                    appendStageFailure(
                        stageLabel = "StageB($FALLBACK_CLIENTS_PRIMARY)",
                        message = stageB.message,
                        cause = stageB.cause,
                        stageTrail = stageTrail,
                        stageDetails = stageDetails
                    )
                }
            }

            // Stage C: Secondary alternative clients (2/2).
            if (outcome is AttemptOutcome.Failed &&
                isRecoverableYoutubeBlock(outcome.cause) &&
                effectiveRequest.processId !in cancelledProcessIds &&
                (otaUpdated || stickyClient != FALLBACK_CLIENTS_SECONDARY)
            ) {
                cleanOutputDirectory(outputDir)
                trySend(
                    DownloadProgress.Progress(
                        percent = 0,
                        etaSeconds = null,
                        line = "Tentando cliente alternativo do YouTube (2/2)…"
                    )
                )
                val stageC = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = FALLBACK_CLIENTS_SECONDARY,
                    fromStickyCache = false,
                    onProgress = progressEmitter
                )
                outcome = stageC
                if (stageC is AttemptOutcome.Failed && effectiveRequest.processId !in cancelledProcessIds) {
                    appendStageFailure(
                        stageLabel = "StageC($FALLBACK_CLIENTS_SECONDARY)",
                        message = stageC.message,
                        cause = stageC.cause,
                        stageTrail = stageTrail,
                        stageDetails = stageDetails
                    )
                }
            }

            when (val finalOutcome = outcome ?: AttemptOutcome.Cancelled) {
                is AttemptOutcome.Completed -> {
                    handleCompletedDownloadQualityGuard(
                        request = effectiveRequest,
                        result = finalOutcome.result,
                        clientsOverride = finalOutcome.clientsOverride,
                        fromStickyCache = finalOutcome.fromStickyCache
                    )
                    send(DownloadProgress.Completed(finalOutcome.result))
                }
                AttemptOutcome.Cancelled -> send(DownloadProgress.Cancelled)
                is AttemptOutcome.Failed -> {
                    if (effectiveRequest.processId in cancelledProcessIds) {
                        send(DownloadProgress.Cancelled)
                    } else {
                        recordFailure(
                            category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                            operation = "download(${effectiveRequest.mode.name})",
                            summaryMessage = finalOutcome.message,
                            targetUrlOrPath = effectiveRequest.url,
                            taskId = effectiveRequest.processId,
                            stageTrail = stageTrail.joinToString(" -> ").ifBlank { STAGE_DEFAULT_LABEL },
                            technicalDetails = stageDetails.joinToString("\n\n").ifBlank { finalOutcome.message }
                        )
                        send(
                            DownloadProgress.Failed(
                                message = finalOutcome.message,
                                cause = finalOutcome.cause
                            )
                        )
                    }
                }
            }
        } finally {
            cancelledProcessIds.remove(effectiveRequest.processId)
        }
    }.flowOn(dispatchers.io)

    private suspend fun executeDownloadAttempt(
        request: DownloadRequest,
        outputDir: File,
        sanitizedCanonicalUrl: String,
        sanitizedVideoId: String,
        clientsOverride: String?,
        fromStickyCache: Boolean,
        onProgress: (Int, Long?, String?) -> Unit
    ): AttemptOutcome {
        val ytRequest = try {
            requestBuilder.buildDownloadRequest(
                request = request,
                youtubePlayerClientsOverride = clientsOverride
            )
        } catch (e: IllegalArgumentException) {
            return AttemptOutcome.Failed(
                message = e.message ?: "Parâmetros de download inválidos.",
                cause = e
            )
        }

        return executionGate.withReadLock {
            withContext(dispatchers.io) {
                try {
                    engine.execute(
                        request = ytRequest,
                        processId = request.processId
                    ) { progress, etaInSeconds, line ->
                        val safePercent = if (progress.isFinite()) {
                            progress.roundToInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        onProgress(
                            safePercent,
                            etaInSeconds.takeIf { it >= 0L },
                            line.takeIf { it.isNotBlank() }
                        )
                    }

                    if (request.processId in cancelledProcessIds) {
                        return@withContext AttemptOutcome.Cancelled
                    }

                    val downloadedFile = locateDownloadedMediaFile(outputDir)
                        ?: return@withContext AttemptOutcome.Failed(
                            message = "Download finalizado, mas o arquivo de mídia não foi encontrado em ${outputDir.name}.",
                            cause = null
                        )

                    val videoInfo = readCompanionInfoJson(
                        outputDir = outputDir,
                        fallbackCanonicalUrl = sanitizedCanonicalUrl,
                        fallbackYoutubeId = sanitizedVideoId
                    )
                    val resolvedMediaType = SupportedMediaFormats.mediaTypeForFileName(downloadedFile.name)
                        ?: if (request.mode == DownloadMode.VIDEO) {
                            MediaType.VIDEO
                        } else {
                            MediaType.AUDIO
                        }
                    val localProbe = localMediaProber(downloadedFile)
                    val durationMs = localProbe.durationMs
                        .takeIf { it > 0L }
                        ?: videoInfo?.durationMs
                        ?: 0L
                    val fileSizeBytes = downloadedFile.length().coerceAtLeast(0L)
                    val audioProbe = resolveAudioStreamProbe(
                        downloadedFileName = downloadedFile.name,
                        mediaType = resolvedMediaType,
                        durationMs = durationMs,
                        fileSizeBytes = fileSizeBytes,
                        localBitrateKbps = localProbe.bitrateKbps,
                        videoInfo = videoInfo
                    )

                    AttemptOutcome.Completed(
                        result = DownloadResult(
                            outputFilePath = downloadedFile.absolutePath,
                            fileName = downloadedFile.name,
                            mediaType = resolvedMediaType,
                            durationMs = durationMs,
                            fileSizeBytes = fileSizeBytes,
                            videoInfo = videoInfo,
                            audioProbe = audioProbe
                        ),
                        clientsOverride = clientsOverride,
                        fromStickyCache = fromStickyCache
                    )
                } catch (e: YoutubeDL.CanceledException) {
                    AttemptOutcome.Cancelled
                } catch (e: CancellationException) {
                    runCatching { engine.destroyProcessById(request.processId) }
                    throw e
                } catch (e: Exception) {
                    if (request.processId in cancelledProcessIds) {
                        AttemptOutcome.Cancelled
                    } else {
                        AttemptOutcome.Failed(
                            message = formatDownloadErrorMessage(e),
                            cause = e
                        )
                    }
                }
            }
        }
    }

    override suspend fun cancelProcess(processId: String) {
        if (processId.isBlank()) return
        cancelledProcessIds += processId
        withContext(dispatchers.io) {
            runCatching { engine.destroyProcessById(processId) }
        }
    }

    override suspend fun updateExtractor(): AppResult<ExtractorUpdateStatus, DomainError> =
        performExtractorUpdate(forceCheck = true)

    private suspend fun performExtractorUpdate(
        forceCheck: Boolean
    ): AppResult<ExtractorUpdateStatus, DomainError> {
        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> return initResult
            is AppResult.Success -> Unit
        }

        return updateMutex.withLock {
            val now = clock()
            if (!forceCheck && (now - lastAutoUpdateAttemptMs) < AUTO_UPDATE_COOLDOWN_MS) {
                val version = withContext(dispatchers.io) { engine.readInstalledVersion() }
                return@withLock AppResult.Success(
                    ExtractorUpdateStatus(
                        updated = false,
                        version = version,
                        message = "Motor yt-dlp já verificado recentemente."
                    )
                )
            }

            lastAutoUpdateAttemptMs = now
            executionGate.withWriteLock {
                withContext(dispatchers.io) {
                    try {
                        val (status, channelLabel) = updateNightlyWithStableFallback()
                        val version = engine.readInstalledVersion()
                        if (!version.isNullOrBlank()) {
                            runCatching { preferencesRepository.setYtDlpVersion(version) }
                        }
                        val result = when (status) {
                            YtDlpRawUpdateStatus.DONE -> {
                                workingClientCache.clear()
                                inspectionCache.clear()
                                ExtractorUpdateStatus(
                                    updated = true,
                                    version = version,
                                    message = if (version != null) {
                                        "yt-dlp atualizado para $version ($channelLabel)."
                                    } else {
                                        "yt-dlp atualizado com sucesso ($channelLabel)."
                                    }
                                )
                            }
                            YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE -> ExtractorUpdateStatus(
                                updated = false,
                                version = version,
                                message = if (version != null) {
                                    "yt-dlp já está na versão mais recente ($version)."
                                } else {
                                    "yt-dlp já está atualizado."
                                }
                            )
                            null -> ExtractorUpdateStatus(
                                updated = false,
                                version = version,
                                message = "Não foi possível confirmar o status de atualização do yt-dlp."
                            )
                        }
                        AppResult.Success(result)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: YoutubeDLException) {
                        val error = DomainError.Network(
                            message = "Falha ao atualizar o motor yt-dlp: ${e.message}",
                            cause = e
                        )
                        if (forceCheck) {
                            recordFailure(
                                category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                                operation = "updateExtractor",
                                summaryMessage = error.message,
                                targetUrlOrPath = null,
                                stageTrail = "NIGHTLY -> STABLE",
                                technicalDetails = formatStageDetailBlock("updateExtractor", error.message, e)
                            )
                        }
                        AppResult.Failure(error)
                    } catch (e: Exception) {
                        val error = DomainError.Network(
                            message = "Erro inesperado ao atualizar o motor yt-dlp: ${e.message}",
                            cause = e
                        )
                        if (forceCheck) {
                            recordFailure(
                                category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                                operation = "updateExtractor",
                                summaryMessage = error.message,
                                targetUrlOrPath = null,
                                stageTrail = "NIGHTLY -> STABLE",
                                technicalDetails = formatStageDetailBlock("updateExtractor", error.message, e)
                            )
                        }
                        AppResult.Failure(error)
                    }
                }
            }
        }
    }

    private fun updateNightlyWithStableFallback(): Pair<YtDlpRawUpdateStatus?, String> {
        return try {
            engine.updateYoutubeDL(YtDlpUpdateChannel.NIGHTLY) to "Nightly"
        } catch (e: CancellationException) {
            throw e
        } catch (nightlyError: Exception) {
            try {
                engine.updateYoutubeDL(YtDlpUpdateChannel.STABLE) to "Stable"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw nightlyError
            }
        }
    }

    override suspend fun getExtractorVersion(): String? = withContext(dispatchers.io) {
        engine.readInstalledVersion()
    }

    private fun cleanOutputDirectory(outputDir: File) {
        outputDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    private fun locateDownloadedMediaFile(outputDir: File): File? {
        val candidates = outputDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    !file.name.endsWith(".info.json", ignoreCase = true) &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    !file.name.endsWith(".ytdl", ignoreCase = true) &&
                    !file.name.endsWith(".temp", ignoreCase = true) &&
                    file.extension.lowercase() !in IGNORED_SIDE_EXTENSIONS
            }
            .orEmpty()

        return candidates
            .filter { SupportedMediaFormats.isSupportedFileName(it.name) }
            .maxByOrNull { it.lastModified() }
            ?: candidates.maxByOrNull { it.lastModified() }
    }

    private fun readCompanionInfoJson(
        outputDir: File,
        fallbackCanonicalUrl: String,
        fallbackYoutubeId: String
    ): VideoInfo? {
        val infoFile = outputDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".info.json", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
            ?: return null

        return runCatching {
            val rawJson = infoFile.readText(Charsets.UTF_8)
            YtDlpJsonParser.parseVideoInfo(
                rawJson = rawJson,
                fallbackCanonicalUrl = fallbackCanonicalUrl,
                fallbackYoutubeId = fallbackYoutubeId,
                json = json
            )
        }.getOrNull()
    }

    private suspend fun handleCompletedDownloadQualityGuard(
        request: DownloadRequest,
        result: DownloadResult,
        clientsOverride: String?,
        fromStickyCache: Boolean
    ) {
        val probe = result.audioProbe
        val isDegraded = AudioQualityClassifier.isDegradedDownload(probe)
        if (isDegraded) {
            if (fromStickyCache) {
                workingClientCache.clear()
            }
            val clientLabel = clientsOverride ?: STAGE_DEFAULT_LABEL
            val codecLabel = probe.audioCodec ?: "desconhecido"
            val bitrateLabel = probe.audioBitrateKbps?.let { "$it kbps" } ?: "bitrate desconhecido"
            val formatLabel = probe.sourceFormatId ?: "n/a"
            val summary = "Download concluído com áudio degradado ($codecLabel • $bitrateLabel • itag=$formatLabel)."
            val details = buildString {
                appendLine("qualityTier=${AudioQualityClassifier.classify(probe)}")
                appendLine("audioCodec=$codecLabel")
                appendLine("audioBitrateKbps=${probe.audioBitrateKbps}")
                appendLine("sourceFormatId=$formatLabel")
                appendLine("wasReencoded=${probe.wasReencoded}")
                appendLine("playerClient=$clientLabel")
                appendLine("fromStickyCache=$fromStickyCache")
                appendLine("mode=${request.mode.name}")
                appendLine("requestedFormat=${request.audioFormat.name}")
                append("fileName=${result.fileName}")
            }
            recordFailure(
                category = DiagnosticCategory.DOWNLOAD_EXTRACTOR,
                operation = "download_low_quality_fallback",
                summaryMessage = summary,
                targetUrlOrPath = request.url,
                stageTrail = clientLabel,
                technicalDetails = details,
                taskId = request.processId,
                contextTitle = result.videoInfo?.title?.takeIf { it.isNotBlank() } ?: result.fileName,
                severity = DiagnosticSeverity.WARNING
            )
        } else if (clientsOverride != null && !fromStickyCache) {
            workingClientCache.recordSuccess(clientsOverride)
        }
    }

    private fun probeLocalMediaFile(file: File): LocalFileProbe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            val bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.trim()
                ?.toLongOrNull()
                ?.let { bitsPerSec -> (bitsPerSec / 1_000.0).roundToInt() }
                ?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            LocalFileProbe(
                durationMs = durationMs,
                bitrateKbps = bitrateKbps
            )
        } catch (_: Exception) {
            LocalFileProbe()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun recordFailure(
        category: DiagnosticCategory,
        operation: String,
        summaryMessage: String,
        targetUrlOrPath: String?,
        stageTrail: String?,
        technicalDetails: String,
        taskId: String? = null,
        contextTitle: String? = null,
        severity: DiagnosticSeverity = DiagnosticSeverity.ERROR
    ) {
        val version = withContext(dispatchers.io) {
            runCatching { engine.readInstalledVersion() }.getOrNull()
        }
        diagnosticLogger.record(
            DiagnosticLogEntry(
                timestampEpochMs = clock(),
                severity = severity,
                category = category,
                operation = operation,
                summaryMessage = summaryMessage,
                technicalDetails = technicalDetails.ifBlank { summaryMessage },
                targetUrlOrPath = targetUrlOrPath,
                contextTitle = contextTitle,
                taskId = taskId,
                stageOrAttempt = stageTrail,
                extractorVersion = version
            )
        )
    }

    private fun appendStageFailure(
        stageLabel: String,
        message: String,
        cause: Throwable?,
        stageTrail: MutableList<String>,
        stageDetails: MutableList<String>
    ) {
        stageTrail += "$stageLabel: ${summarizeStageReason(cause, message)}"
        stageDetails += formatStageDetailBlock(stageLabel, message, cause)
    }

    private fun isCancellationCause(cause: Throwable?): Boolean =
        cause is CancellationException || cause is YoutubeDL.CanceledException

    private fun formatDomainErrorDetails(error: DomainError): String = buildString {
        append(error::class.simpleName ?: "DomainError")
        append(": ")
        append(error.message)
        val cause = when (error) {
            is DomainError.Extraction -> error.cause
            is DomainError.Network -> error.cause
            is DomainError.Storage -> error.cause
            is DomainError.MediaProcessing -> error.cause
            is DomainError.Unexpected -> error.cause
            else -> null
        }
        if (cause != null) {
            append("\nCaused by: ")
            append(cause::class.simpleName ?: "Throwable")
            cause.message?.takeIf { it.isNotBlank() }?.let {
                append(": ")
                append(it)
            }
        }
    }

    internal data class LocalFileProbe(
        val durationMs: Long = 0L,
        val bitrateKbps: Int? = null
    )

    private sealed interface AttemptOutcome {
        data class Completed(
            val result: DownloadResult,
            val clientsOverride: String? = null,
            val fromStickyCache: Boolean = false
        ) : AttemptOutcome
        data object Cancelled : AttemptOutcome
        data class Failed(val message: String, val cause: Throwable?) : AttemptOutcome
    }

    companion object {
        internal const val STAGE_DEFAULT_LABEL = "Stage0(default)"
        internal const val STAGE_UPDATE_LABEL = "StageA(update_default)"
        internal const val FALLBACK_CLIENTS_PRIMARY = "android_vr,web_safari,web_embedded"
        internal const val FALLBACK_CLIENTS_SECONDARY = "web_safari,mweb,tv"
        internal const val AUTO_UPDATE_COOLDOWN_MS = 15L * 60L * 1_000L
        internal const val MIN_VALID_BITRATE_KBPS = 16
        internal const val MAX_VALID_BITRATE_KBPS = 5_000

        private val COVERLESS_AUDIO_EXTENSIONS = setOf("opus", "ogg", "wav", "aac")
        private val HE_AAC_ITAG_IDS = setOf("139", "233")
        private val IGNORED_SIDE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "json", "txt", "vtt", "srt")

        /**
         * Resolves final [AudioStreamProbe] strictly following ADR-07 Part A.3:
         * - Never reports total video+audio bitrate as audio bitrate for [MediaType.VIDEO].
         * - Detects post-download transcoding (e.g. Opus -> MP3/M4A) so codec and bitrate match the final file.
         * - Only applies `(fileSizeBytes * 8) / durationMs` math fallback on coverless audio containers.
         */
        internal fun resolveAudioStreamProbe(
            downloadedFileName: String,
            mediaType: MediaType,
            durationMs: Long,
            fileSizeBytes: Long,
            localBitrateKbps: Int?,
            videoInfo: VideoInfo?
        ): AudioStreamProbe {
            val ext = downloadedFileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
            val containerCodec = AudioQualityClassifier.codecFromExtension(ext)
            val formatId = videoInfo?.selectedFormatId?.trim()?.takeIf { it.isNotEmpty() }

            val isHeAacFormatId = formatId != null && formatId.lowercase().split('+').any { token ->
                val clean = token.trim()
                HE_AAC_ITAG_IDS.any { id -> clean == id || clean.startsWith("$id-") }
            }
            val sourceCodecFromInfo = when {
                isHeAacFormatId -> "HE-AAC"
                else -> AudioQualityClassifier.normalizeCodec(videoInfo?.selectedAudioCodec)
            }

            val wasReencoded = mediaType == MediaType.AUDIO &&
                sourceCodecFromInfo != null &&
                containerCodec != null &&
                !isCompatibleWithoutReencode(sourceCodec = sourceCodecFromInfo, containerCodec = containerCodec)

            val resolvedCodec = if (wasReencoded) {
                containerCodec
            } else {
                sourceCodecFromInfo ?: containerCodec
            }

            val safeLocalBitrate = localBitrateKbps?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            val infoAbrKbps = videoInfo?.selectedAudioBitrateKbps
                ?.roundToInt()
                ?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            val infoAudioOnlyTbrKbps = if (videoInfo?.selectedVideoCodec.equals("none", ignoreCase = true)) {
                videoInfo?.selectedTotalBitrateKbps
                    ?.roundToInt()
                    ?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            } else {
                null
            }

            val resolvedBitrateKbps = when (mediaType) {
                MediaType.VIDEO -> infoAbrKbps
                MediaType.AUDIO -> {
                    val primary = if (wasReencoded) {
                        safeLocalBitrate
                    } else {
                        safeLocalBitrate ?: infoAbrKbps ?: infoAudioOnlyTbrKbps
                    }
                    primary ?: computeCoverlessMathBitrateKbps(
                        extension = ext,
                        durationMs = durationMs,
                        fileSizeBytes = fileSizeBytes
                    )
                }
            }

            return AudioStreamProbe(
                audioCodec = resolvedCodec,
                audioBitrateKbps = resolvedBitrateKbps,
                sourceFormatId = formatId,
                wasReencoded = wasReencoded
            )
        }

        private fun isCompatibleWithoutReencode(sourceCodec: String, containerCodec: String): Boolean =
            when (containerCodec) {
                "AAC" -> sourceCodec == "AAC" || sourceCodec == "HE-AAC"
                "OPUS" -> sourceCodec == "OPUS" || sourceCodec == "VORBIS"
                else -> sourceCodec == containerCodec
            }

        private fun computeCoverlessMathBitrateKbps(
            extension: String,
            durationMs: Long,
            fileSizeBytes: Long
        ): Int? {
            if (extension !in COVERLESS_AUDIO_EXTENSIONS) return null
            if (durationMs < 1_000L || fileSizeBytes <= 0L) return null
            return ((fileSizeBytes * 8L) / durationMs)
                .toInt()
                .takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
        }

        private val RECOVERABLE_MARKERS = listOf(
            "http error 403",
            "403: forbidden",
            "status code: 403",
            "http error 429",
            "unable to download video data",
            "requested format is not available",
            "sabr",
            "nsig extraction failed",
            "signature extraction failed",
            "failed to extract any player response",
            "unable to extract",
            "sign in to confirm",
            "not a bot"
        )

        internal fun summarizeStageReason(cause: Throwable?, fallbackMessage: String): String {
            val raw = buildString {
                cause?.message?.let { append(it).append('\n') }
                append(fallbackMessage)
            }
            val lower = raw.lowercase()
            return when {
                lower.contains("http error 403") || lower.contains("403: forbidden") || lower.contains("status code: 403") ->
                    "HTTP 403"
                lower.contains("http error 429") || lower.contains("429: too many") ->
                    "HTTP 429"
                lower.contains("requested format is not available") || lower.contains("requested format not available") ->
                    "Requested format not available"
                lower.contains("sabr") ->
                    "SABR stream blocked"
                else -> {
                    val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    val picked = lines.lastOrNull { it.startsWith("ERROR:", ignoreCase = true) }
                        ?: lines.lastOrNull { !it.startsWith("WARNING:", ignoreCase = true) }
                        ?: lines.lastOrNull()
                        ?: fallbackMessage
                    if (picked.length > 100) picked.take(99) + "…" else picked
                }
            }
        }

        internal fun formatStageDetailBlock(
            stageLabel: String,
            message: String,
            cause: Throwable?
        ): String = buildString {
            append("=== ")
            append(stageLabel)
            appendLine(" ===")
            if (cause != null) {
                append(cause::class.simpleName ?: "Throwable")
                val causeMessage = cause.message?.takeIf { it.isNotBlank() }
                if (causeMessage != null) {
                    append(": ")
                    appendLine(causeMessage)
                } else {
                    appendLine()
                }
                cause.cause?.let { inner ->
                    append("Caused by: ")
                    append(inner::class.simpleName ?: "Throwable")
                    inner.message?.takeIf { it.isNotBlank() }?.let {
                        append(": ")
                        appendLine(it)
                    } ?: appendLine()
                }
            } else {
                appendLine(message)
            }
        }.trimEnd()

        internal fun isRecoverableYoutubeBlock(error: Throwable?): Boolean {
            if (error == null || error is CancellationException || error is YoutubeDL.CanceledException) {
                return false
            }
            val combined = buildString {
                error.message?.let { append(it).append('\n') }
                error.cause?.message?.let { append(it) }
            }.lowercase()
            return RECOVERABLE_MARKERS.any { marker -> combined.contains(marker) }
        }

        internal fun formatDownloadErrorMessage(error: Throwable): String {
            val cleaned = error.message
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.startsWith("WARNING:", ignoreCase = true) }
                ?.joinToString(separator = "\n")
                ?.trim()
                .orEmpty()

            val lower = cleaned.lowercase()
            if (lower.contains("http error 403") || lower.contains("403: forbidden")) {
                return "O YouTube recusou o download do stream (HTTP 403) mesmo após atualizar o yt-dlp e testar clientes alternativos. Verifique se há VPN ativa ou alterne entre Wi-Fi e dados móveis e tente novamente."
            }
            return cleaned.ifBlank { "Falha ao baixar mídia com yt-dlp." }
        }
    }
}
