package com.personal.tunevault.data.remote.youtube

import android.content.Context
import android.media.MediaMetadataRetriever
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.core.common.map
import com.personal.tunevault.data.local.saf.SupportedMediaFormats
import com.personal.tunevault.data.media.NativeBinaryInitializer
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
import com.personal.tunevault.domain.service.VideoExtractorGateway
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
    private val dispatchers: DispatcherProvider
) : VideoExtractorGateway {

    private val updateMutex = Mutex()
    private val executionGate = ExtractorExecutionGate()
    private val cancelledProcessIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    internal var lastAutoUpdateAttemptMs: Long = Long.MIN_VALUE / 2

    internal var clock: () -> Long = { System.currentTimeMillis() }

    override suspend fun ensureInitialized(): AppResult<Unit, DomainError> =
        nativeInitializer.ensureInitialized().map { }

    override suspend fun fetchVideoInfo(url: String): AppResult<VideoInfo, DomainError> {
        val sanitized = when (val result = YoutubeUrlSanitizer.sanitizeOrError(url)) {
            is AppResult.Success -> result.data
            is AppResult.Failure -> return result
        }

        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> return initResult
            is AppResult.Success -> Unit
        }

        val firstAttempt = executeVideoInfoAttempt(
            canonicalUrl = sanitized.canonicalUrl,
            fallbackYoutubeId = sanitized.videoId,
            clientsOverride = null
        )
        if (firstAttempt is AppResult.Success) return firstAttempt

        val firstFailure = (firstAttempt as AppResult.Failure).error
        val firstCause = (firstFailure as? DomainError.Extraction)?.cause
        if (firstCause == null || !isRecoverableYoutubeBlock(firstCause)) {
            return firstAttempt
        }

        val updateResult = performExtractorUpdate(forceCheck = false)
        val retryClients = if (updateResult is AppResult.Success && updateResult.data.updated) {
            null
        } else {
            FALLBACK_CLIENTS_PRIMARY
        }

        return executeVideoInfoAttempt(
            canonicalUrl = sanitized.canonicalUrl,
            fallbackYoutubeId = sanitized.videoId,
            clientsOverride = retryClients
        )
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

        when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Failure -> return initResult
            is AppResult.Success -> Unit
        }

        val firstAttempt = executePlaylistInfoAttempt(
            canonicalPlaylistUrl = canonicalPlaylistUrl,
            fallbackPlaylistId = playlistId,
            maxEntries = maxEntries,
            clientsOverride = null
        )
        if (firstAttempt is AppResult.Success) {
            return if (firstAttempt.data.availableEntries.isEmpty()) {
                AppResult.Failure(
                    DomainError.NotFound("Nenhuma faixa disponível encontrada nesta playlist.")
                )
            } else {
                firstAttempt
            }
        }

        val firstFailure = (firstAttempt as AppResult.Failure).error
        val firstCause = (firstFailure as? DomainError.Extraction)?.cause
        if (firstCause == null || !isRecoverableYoutubeBlock(firstCause)) {
            return firstAttempt
        }

        val updateResult = performExtractorUpdate(forceCheck = false)
        val retryClients = if (updateResult is AppResult.Success && updateResult.data.updated) {
            null
        } else {
            FALLBACK_CLIENTS_PRIMARY
        }

        val retryAttempt = executePlaylistInfoAttempt(
            canonicalPlaylistUrl = canonicalPlaylistUrl,
            fallbackPlaylistId = playlistId,
            maxEntries = maxEntries,
            clientsOverride = retryClients
        )
        if (retryAttempt is AppResult.Success && retryAttempt.data.availableEntries.isEmpty()) {
            return AppResult.Failure(
                DomainError.NotFound("Nenhuma faixa disponível encontrada nesta playlist.")
            )
        }
        return retryAttempt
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
            is AppResult.Failure -> return initResult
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
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Não foi possível buscar os comentários: ${e.message}",
                            cause = e
                        )
                    )
                } catch (e: Exception) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Erro inesperado ao buscar comentários: ${e.message}",
                            cause = e
                        )
                    )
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
            send(DownloadProgress.Failed(initResult.error.message))
            return@channelFlow
        }

        val outputDir = File(effectiveRequest.outputDirectoryPath)
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            send(
                DownloadProgress.Failed(
                    "Não foi possível criar diretório temporário de download: ${outputDir.absolutePath}"
                )
            )
            return@channelFlow
        }

        cancelledProcessIds.remove(effectiveRequest.processId)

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

            // Stage 0: Default yt-dlp clients.
            var outcome = executeDownloadAttempt(
                request = effectiveRequest,
                outputDir = outputDir,
                sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                sanitizedVideoId = sanitized?.videoId.orEmpty(),
                clientsOverride = null,
                onProgress = progressEmitter
            )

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
                        onProgress = progressEmitter
                    )
                }
            }

            // Stage B: Alternative clients without PO-Token requirement (1/2).
            if (outcome is AttemptOutcome.Failed &&
                isRecoverableYoutubeBlock(outcome.cause) &&
                effectiveRequest.processId !in cancelledProcessIds
            ) {
                cleanOutputDirectory(outputDir)
                trySend(
                    DownloadProgress.Progress(
                        percent = 0,
                        etaSeconds = null,
                        line = "Tentando cliente alternativo do YouTube (1/2)…"
                    )
                )
                outcome = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = FALLBACK_CLIENTS_PRIMARY,
                    onProgress = progressEmitter
                )
            }

            // Stage C: Secondary alternative clients (2/2).
            if (outcome is AttemptOutcome.Failed &&
                isRecoverableYoutubeBlock(outcome.cause) &&
                effectiveRequest.processId !in cancelledProcessIds
            ) {
                cleanOutputDirectory(outputDir)
                trySend(
                    DownloadProgress.Progress(
                        percent = 0,
                        etaSeconds = null,
                        line = "Tentando cliente alternativo do YouTube (2/2)…"
                    )
                )
                outcome = executeDownloadAttempt(
                    request = effectiveRequest,
                    outputDir = outputDir,
                    sanitizedCanonicalUrl = sanitized?.canonicalUrl ?: effectiveRequest.url,
                    sanitizedVideoId = sanitized?.videoId.orEmpty(),
                    clientsOverride = FALLBACK_CLIENTS_SECONDARY,
                    onProgress = progressEmitter
                )
            }

            when (val finalOutcome = outcome) {
                is AttemptOutcome.Completed -> send(DownloadProgress.Completed(finalOutcome.result))
                AttemptOutcome.Cancelled -> send(DownloadProgress.Cancelled)
                is AttemptOutcome.Failed -> {
                    if (effectiveRequest.processId in cancelledProcessIds) {
                        send(DownloadProgress.Cancelled)
                    } else {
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
                    val durationMs = extractDurationMs(downloadedFile)
                        .takeIf { it > 0L }
                        ?: videoInfo?.durationMs
                        ?: 0L

                    AttemptOutcome.Completed(
                        DownloadResult(
                            outputFilePath = downloadedFile.absolutePath,
                            fileName = downloadedFile.name,
                            mediaType = resolvedMediaType,
                            durationMs = durationMs,
                            fileSizeBytes = downloadedFile.length().coerceAtLeast(0L),
                            videoInfo = videoInfo
                        )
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
                            YtDlpRawUpdateStatus.DONE -> ExtractorUpdateStatus(
                                updated = true,
                                version = version,
                                message = if (version != null) {
                                    "yt-dlp atualizado para $version ($channelLabel)."
                                } else {
                                    "yt-dlp atualizado com sucesso ($channelLabel)."
                                }
                            )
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
                        AppResult.Failure(
                            DomainError.Network(
                                message = "Falha ao atualizar o motor yt-dlp: ${e.message}",
                                cause = e
                            )
                        )
                    } catch (e: Exception) {
                        AppResult.Failure(
                            DomainError.Network(
                                message = "Erro inesperado ao atualizar o motor yt-dlp: ${e.message}",
                                cause = e
                            )
                        )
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

    private fun extractDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private sealed interface AttemptOutcome {
        data class Completed(val result: DownloadResult) : AttemptOutcome
        data object Cancelled : AttemptOutcome
        data class Failed(val message: String, val cause: Throwable?) : AttemptOutcome
    }

    companion object {
        internal const val FALLBACK_CLIENTS_PRIMARY = "android_vr,web_safari,web_embedded"
        internal const val FALLBACK_CLIENTS_SECONDARY = "web_safari,mweb,tv"
        internal const val AUTO_UPDATE_COOLDOWN_MS = 15L * 60L * 1_000L

        private val IGNORED_SIDE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "json", "txt", "vtt", "srt")

        private val RECOVERABLE_MARKERS = listOf(
            "http error 403",
            "403: forbidden",
            "status code: 403",
            "unable to download video data",
            "requested format is not available",
            "sabr"
        )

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
