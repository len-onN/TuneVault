package com.personal.tunevault.data.media.ffmpeg

import android.content.Context
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.data.local.saf.FastContentHasher
import com.personal.tunevault.data.local.saf.SupportedMediaFormats
import com.personal.tunevault.data.media.NativeBinaryEnvironment
import com.personal.tunevault.data.media.NativeBinaryInitializer
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzApiClient
import com.personal.tunevault.data.remote.musicbrainz.MusicBrainzHttpClient
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.SliceProgress
import com.personal.tunevault.domain.model.SliceRequest
import com.personal.tunevault.domain.model.SlicedTrackOutput
import com.personal.tunevault.domain.service.AudioSlicerGateway
import com.personal.tunevault.domain.service.DiagnosticLogger
import com.personal.tunevault.domain.service.NoOpDiagnosticLogger
import com.personal.tunevault.domain.service.StorageGateway
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Concrete [AudioSlicerGateway] executing the bundled `libffmpeg.so` binary directly on local
 * POSIX paths (`cacheDir/slices/`) before copying tagged tracks into public SAF storage (ADR-04).
 */
@Singleton
class FfmpegAudioSlicerAdapter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val nativeInitializer: NativeBinaryInitializer,
    private val commandBuilder: FfmpegCommandBuilder,
    private val storageGateway: StorageGateway,
    private val fastContentHasher: FastContentHasher,
    @param:MusicBrainzHttpClient private val httpClient: HttpClient,
    private val dispatchers: DispatcherProvider,
    private val diagnosticLogger: DiagnosticLogger = NoOpDiagnosticLogger
) : AudioSlicerGateway {

    private val activeProcesses = ConcurrentHashMap<String, Process>()
    private val cancelledProcessIds = ConcurrentHashMap.newKeySet<String>()

    internal var clock: () -> Long = { System.currentTimeMillis() }

    override suspend fun detectSilences(
        inputFilePath: String,
        noiseDb: Int,
        minDurationSec: Double
    ): AppResult<List<LongRange>, DomainError> = withContext(dispatchers.io) {
        val isSafUri = inputFilePath.startsWith("content://", ignoreCase = true)
        var tempSafCopy: File? = null

        try {
            val localInputFile = if (isSafUri) {
                val silenceDir = File(context.cacheDir, "silence_detect")
                silenceDir.mkdirs()
                val dest = File(silenceDir, "silence_${System.nanoTime()}.tmp")
                tempSafCopy = dest
                when (val copyResult = storageGateway.copySafFileToLocal(inputFilePath, dest.absolutePath)) {
                    is AppResult.Success -> File(copyResult.data)
                    is AppResult.Failure -> return@withContext copyResult
                }
            } else {
                File(inputFilePath)
            }

            if (!localInputFile.exists() || !localInputFile.isFile) {
                return@withContext AppResult.Failure(
                    DomainError.NotFound("Arquivo de áudio não encontrado para detecção de silêncios: $inputFilePath")
                )
            }

            val env = when (val initResult = nativeInitializer.ensureInitialized()) {
                is AppResult.Success -> initResult.data
                is AppResult.Failure -> return@withContext initResult
            }

            val args = commandBuilder.buildSilenceDetectArgs(
                inputFilePath = localInputFile.absolutePath,
                noiseDb = noiseDb,
                minDurationSec = minDurationSec
            )

            val result = runFfmpegProcess(
                processId = null,
                env = env,
                args = args
            )
            if (result.exitCode != 0) {
                val summary = "FFmpeg silencedetect falhou (código ${result.exitCode}): ${result.output.takeLast(MAX_ERROR_CHARS)}"
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.FFMPEG_PROCESSING,
                        operation = "detectSilences",
                        summaryMessage = summary,
                        technicalDetails = result.output.ifBlank { summary },
                        targetUrlOrPath = inputFilePath,
                        stageOrAttempt = "exitCode=${result.exitCode}, noiseDb=$noiseDb, minDurationSec=$minDurationSec"
                    )
                )
                return@withContext AppResult.Failure(
                    DomainError.MediaProcessing(
                        message = summary,
                        exitCode = result.exitCode
                    )
                )
            }

            AppResult.Success(SilenceDetectorParser.parse(result.output))
        } finally {
            tempSafCopy?.let { runCatching { it.delete() } }
        }
    }

    override fun sliceAlbum(request: SliceRequest): Flow<SliceProgress> = flow {
        if (request.segments.isEmpty()) {
            emit(SliceProgress.Failed("Nenhuma faixa definida para fatiamento."))
            return@flow
        }
        val sourceFile = File(request.sourceFilePath)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            emit(
                SliceProgress.Failed(
                    "Arquivo de origem não encontrado para fatiamento: ${request.sourceFilePath}"
                )
            )
            return@flow
        }
        if (request.targetTreeUri.isBlank()) {
            emit(SliceProgress.Failed("Pasta SAF de destino não configurada."))
            return@flow
        }

        val env = when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Success -> initResult.data
            is AppResult.Failure -> {
                emit(SliceProgress.Failed(initResult.error.message))
                return@flow
            }
        }

        val workDir = if (request.workDirectoryPath.isNotBlank()) {
            File(request.workDirectoryPath)
        } else {
            File(context.cacheDir, "slices/${request.processId}")
        }
        if (!workDir.exists() && !workDir.mkdirs()) {
            emit(
                SliceProgress.Failed(
                    "Não foi possível criar pasta temporária de fatiamento: ${workDir.absolutePath}"
                )
            )
            return@flow
        }

        cancelledProcessIds.remove(request.processId)
        val createdTempFiles = mutableListOf<File>()
        val outputs = mutableListOf<SlicedTrackOutput>()

        try {
            val localCoverFile = resolveCoverArtFile(
                coverArtPath = request.coverArtPath,
                workDir = workDir
            )
            if (localCoverFile != null && localCoverFile.parentFile?.absolutePath == workDir.absolutePath) {
                createdTempFiles += localCoverFile
            }

            val spec = commandBuilder.resolveOutputSpec(sourceFile.absolutePath, request.outputFormat)
            val totalTracks = request.segments.size

            for ((index, segment) in request.segments.withIndex()) {
                if (request.processId in cancelledProcessIds) {
                    emit(SliceProgress.Cancelled)
                    return@flow
                }

                emit(
                    SliceProgress.ProcessingTrack(
                        currentTrackIndex = index + 1,
                        totalTracks = totalTracks,
                        trackTitle = segment.title
                    )
                )

                val tempSliceFile = File(workDir, "slice_${index + 1}.${spec.extension}")
                createdTempFiles += tempSliceFile

                val sliceResult = executeSliceWithFallback(
                    processId = request.processId,
                    env = env,
                    sourceFilePath = sourceFile.absolutePath,
                    tempOutputFile = tempSliceFile,
                    segment = segment,
                    totalTracks = totalTracks,
                    albumTitle = request.albumTitle,
                    artistName = request.artistName,
                    coverArtPath = localCoverFile?.absolutePath,
                    requestedFormat = request.outputFormat,
                    canCopyInitially = spec.streamCopy
                )

                if (request.processId in cancelledProcessIds) {
                    emit(SliceProgress.Cancelled)
                    return@flow
                }

                if (sliceResult.exitCode != 0 || !tempSliceFile.exists() || tempSliceFile.length() == 0L) {
                    val failureMessage = "FFmpeg falhou ao fatiar '${segment.title}' (código ${sliceResult.exitCode}): " +
                        sliceResult.output.takeLast(MAX_ERROR_CHARS)
                    val fileState = "exists=${tempSliceFile.exists()}, bytes=${if (tempSliceFile.exists()) tempSliceFile.length() else 0L}"
                    diagnosticLogger.record(
                        DiagnosticLogEntry(
                            timestampEpochMs = clock(),
                            severity = DiagnosticSeverity.ERROR,
                            category = DiagnosticCategory.FFMPEG_PROCESSING,
                            operation = "sliceAlbum",
                            summaryMessage = failureMessage,
                            technicalDetails = "${sliceResult.output}\n\n[outputFile] $fileState".trim(),
                            targetUrlOrPath = request.targetRelativePath.ifBlank { request.sourceFilePath },
                            contextTitle = "${request.albumTitle} — ${segment.title}",
                            stageOrAttempt = "track=${index + 1}/$totalTracks, exitCode=${sliceResult.exitCode}"
                        )
                    )
                    emit(SliceProgress.Failed(failureMessage))
                    return@flow
                }

                val targetFileName = commandBuilder.buildTargetSafFileName(
                    trackNumber = segment.trackNumber,
                    totalTracks = totalTracks,
                    title = segment.title,
                    extension = spec.extension
                )
                val mimeType = SupportedMediaFormats.mimeTypeForFileName(
                    fileName = targetFileName,
                    fallback = "audio/mp4"
                )

                val safEntry = when (
                    val copyResult = storageGateway.copyLocalFileToSaf(
                        localFilePath = tempSliceFile.absolutePath,
                        treeUri = request.targetTreeUri,
                        relativePath = request.targetRelativePath,
                        targetFileName = targetFileName,
                        mimeType = mimeType
                    )
                ) {
                    is AppResult.Success -> copyResult.data
                    is AppResult.Failure -> {
                        diagnosticLogger.record(
                            DiagnosticLogEntry(
                                timestampEpochMs = clock(),
                                severity = DiagnosticSeverity.ERROR,
                                category = DiagnosticCategory.SAF_STORAGE,
                                operation = "sliceAlbum.copyLocalFileToSaf",
                                summaryMessage = copyResult.error.message,
                                technicalDetails = "targetRelativePath=${request.targetRelativePath}\ntargetFileName=$targetFileName\nmimeType=$mimeType\nerror=${copyResult.error.message}",
                                targetUrlOrPath = request.targetRelativePath.ifBlank { targetFileName },
                                contextTitle = "${request.albumTitle} — ${segment.title}",
                                stageOrAttempt = "track=${index + 1}/$totalTracks"
                            )
                        )
                        emit(SliceProgress.Failed(copyResult.error.message))
                        return@flow
                    }
                }

                val hashHex = when (
                    val hashResult = storageGateway.computeFastContentHash(
                        documentUri = safEntry.documentUri,
                        fileSizeBytes = safEntry.fileSizeBytes
                    )
                ) {
                    is AppResult.Success -> hashResult.data
                    is AppResult.Failure -> runCatching {
                        fastContentHasher.computeHash(tempSliceFile)
                    }.getOrDefault("")
                }

                runCatching { tempSliceFile.delete() }
                outputs += SlicedTrackOutput(
                    segment = segment,
                    safEntry = safEntry,
                    partialHashHex = hashHex
                )
            }

            emit(SliceProgress.Completed(outputs))
        } catch (e: CancellationException) {
            killProcess(request.processId)
            throw e
        } catch (e: Exception) {
            if (request.processId in cancelledProcessIds) {
                emit(SliceProgress.Cancelled)
            } else {
                val failureMessage = e.message?.takeIf { it.isNotBlank() }
                    ?: "Erro inesperado durante o fatiamento do álbum."
                diagnosticLogger.record(
                    DiagnosticLogEntry(
                        timestampEpochMs = clock(),
                        severity = DiagnosticSeverity.ERROR,
                        category = DiagnosticCategory.FFMPEG_PROCESSING,
                        operation = "sliceAlbum",
                        summaryMessage = failureMessage,
                        technicalDetails = e.stackTraceToString(),
                        targetUrlOrPath = request.targetRelativePath.ifBlank { request.sourceFilePath },
                        contextTitle = request.albumTitle,
                        stageOrAttempt = "unexpected_exception"
                    )
                )
                emit(
                    SliceProgress.Failed(
                        message = failureMessage,
                        cause = e
                    )
                )
            }
        } finally {
            createdTempFiles.forEach { file -> runCatching { file.delete() } }
            cancelledProcessIds.remove(request.processId)
            activeProcesses.remove(request.processId)
        }
    }.flowOn(dispatchers.io)

    override suspend fun applyAudioMetadataLossless(
        inputFilePath: String,
        title: String,
        artist: String?,
        album: String?,
        trackNumber: Int?,
        trackTotal: Int?
    ): AppResult<String, DomainError> = withContext(dispatchers.io) {
        val inputFile = File(inputFilePath)
        if (!inputFile.exists() || !inputFile.isFile) {
            return@withContext AppResult.Failure(
                DomainError.NotFound("Arquivo de áudio não encontrado para remux de tags: $inputFilePath")
            )
        }

        val env = when (val initResult = nativeInitializer.ensureInitialized()) {
            is AppResult.Success -> initResult.data
            is AppResult.Failure -> return@withContext initResult
        }

        val ext = inputFile.extension.lowercase().ifBlank { "m4a" }
        val stem = inputFile.nameWithoutExtension
        val tempOutput = File(inputFile.parentFile ?: context.cacheDir, "$stem.tagged.$ext")
        runCatching { if (tempOutput.exists()) tempOutput.delete() }

        val args = commandBuilder.buildMetadataRemuxArgs(
            inputFilePath = inputFile.absolutePath,
            tempOutputFilePath = tempOutput.absolutePath,
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            trackTotal = trackTotal
        )

        val result = runFfmpegProcess(
            processId = null,
            env = env,
            args = args
        )

        if (result.exitCode != 0 || !tempOutput.exists() || tempOutput.length() == 0L) {
            runCatching { tempOutput.delete() }
            val summary = "Remux lossless de metadados falhou (código ${result.exitCode}); mantido arquivo original."
            val technical = buildString {
                appendLine(result.output.trim())
                appendLine()
                append("fallback=original_file, input=")
                append(inputFile.absolutePath)
            }.trim()
            diagnosticLogger.record(
                DiagnosticLogEntry(
                    timestampEpochMs = clock(),
                    severity = DiagnosticSeverity.WARNING,
                    category = DiagnosticCategory.FFMPEG_PROCESSING,
                    operation = "applyAudioMetadataLossless",
                    summaryMessage = summary,
                    technicalDetails = technical,
                    targetUrlOrPath = inputFilePath,
                    contextTitle = title,
                    stageOrAttempt = "exitCode=${result.exitCode}, fallback=original_file"
                )
            )
            return@withContext AppResult.Failure(
                DomainError.MediaProcessing(
                    message = "FFmpeg remux de metadados falhou: ${result.output.takeLast(MAX_ERROR_CHARS)}",
                    exitCode = result.exitCode
                )
            )
        }

        val replaced = runCatching {
            if (tempOutput.renameTo(inputFile)) {
                true
            } else {
                tempOutput.copyTo(inputFile, overwrite = true)
                tempOutput.delete()
                true
            }
        }.getOrDefault(false)

        if (replaced && inputFile.exists() && inputFile.length() > 0L) {
            AppResult.Success(inputFile.absolutePath)
        } else {
            AppResult.Success(tempOutput.absolutePath)
        }
    }

    override suspend fun cancelProcess(processId: String) {
        if (processId.isBlank()) return
        cancelledProcessIds += processId
        killProcess(processId)
    }

    private suspend fun executeSliceWithFallback(
        processId: String,
        env: NativeBinaryEnvironment,
        sourceFilePath: String,
        tempOutputFile: File,
        segment: com.personal.tunevault.domain.model.SliceSegment,
        totalTracks: Int,
        albumTitle: String,
        artistName: String?,
        coverArtPath: String?,
        requestedFormat: com.personal.tunevault.domain.model.AudioFormat?,
        canCopyInitially: Boolean
    ): FfmpegProcessResult {
        val primaryArgs = commandBuilder.buildTrackSliceArgs(
            sourceFilePath = sourceFilePath,
            tempOutputFilePath = tempOutputFile.absolutePath,
            segment = segment,
            totalTracks = totalTracks,
            albumTitle = albumTitle,
            artistName = artistName,
            coverArtPath = coverArtPath,
            requestedFormat = requestedFormat,
            forceReencode = false
        )
        val primaryResult = runFfmpegProcess(processId, env, primaryArgs)
        if (primaryResult.exitCode == 0 && tempOutputFile.exists() && tempOutputFile.length() > 0L) {
            return primaryResult
        }
        if (processId in cancelledProcessIds) return primaryResult

        if (canCopyInitially) {
            runCatching { tempOutputFile.delete() }
            val reencodeArgs = commandBuilder.buildTrackSliceArgs(
                sourceFilePath = sourceFilePath,
                tempOutputFilePath = tempOutputFile.absolutePath,
                segment = segment,
                totalTracks = totalTracks,
                albumTitle = albumTitle,
                artistName = artistName,
                coverArtPath = coverArtPath,
                requestedFormat = requestedFormat,
                forceReencode = true
            )
            val reencodeResult = runFfmpegProcess(processId, env, reencodeArgs)
            if (reencodeResult.exitCode == 0 && tempOutputFile.exists() && tempOutputFile.length() > 0L) {
                return reencodeResult
            }
            if (processId in cancelledProcessIds) return reencodeResult
        }

        if (!coverArtPath.isNullOrBlank()) {
            runCatching { tempOutputFile.delete() }
            val noCoverArgs = commandBuilder.buildTrackSliceArgs(
                sourceFilePath = sourceFilePath,
                tempOutputFilePath = tempOutputFile.absolutePath,
                segment = segment,
                totalTracks = totalTracks,
                albumTitle = albumTitle,
                artistName = artistName,
                coverArtPath = null,
                requestedFormat = requestedFormat,
                forceReencode = true
            )
            return runFfmpegProcess(processId, env, noCoverArgs)
        }

        return primaryResult
    }

    private suspend fun resolveCoverArtFile(
        coverArtPath: String?,
        workDir: File
    ): File? {
        val raw = coverArtPath?.trim().orEmpty()
        if (raw.isEmpty()) return null

        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return try {
                val response = httpClient.get(raw) {
                    header(HttpHeaders.UserAgent, MusicBrainzApiClient.USER_AGENT)
                }
                if (!response.status.isSuccess()) return null
                val bytes = response.readRawBytes()
                if (bytes.isEmpty()) return null
                val target = File(workDir, "cover_download.jpg")
                target.writeBytes(bytes)
                target
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        val localFile = File(raw)
        return localFile.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    private suspend fun runFfmpegProcess(
        processId: String?,
        env: NativeBinaryEnvironment,
        args: List<String>
    ): FfmpegProcessResult = withContext(dispatchers.io) {
        val command = listOf(env.ffmpegExecutablePath) + args
        val processBuilder = ProcessBuilder(command)
            .redirectErrorStream(true)

        val processEnv = processBuilder.environment()
        processEnv["LD_LIBRARY_PATH"] = env.ldLibraryPath
        val existingPath = System.getenv("PATH").orEmpty()
        processEnv["PATH"] = if (existingPath.isBlank()) {
            env.nativeLibraryDir
        } else {
            "$existingPath:${env.nativeLibraryDir}"
        }
        processEnv["TMPDIR"] = env.tmpDirPath

        val process = try {
            processBuilder.start()
        } catch (e: Exception) {
            return@withContext FfmpegProcessResult(
                exitCode = -1,
                output = e.message ?: "Não foi possível iniciar o processo FFmpeg."
            )
        }

        if (processId != null) {
            activeProcesses[processId] = process
        }

        val outputBuilder = StringBuilder()
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (outputBuilder.length < MAX_CAPTURED_OUTPUT_CHARS) {
                        outputBuilder.appendLine(line)
                    } else {
                        // Keep reading so the pipe buffer never stalls FFmpeg, while capping memory.
                        val trimCount = outputBuilder.length / 2
                        outputBuilder.delete(0, trimCount)
                        outputBuilder.appendLine(line)
                    }
                }
            }
            val exitCode = process.waitFor()
            FfmpegProcessResult(exitCode = exitCode, output = outputBuilder.toString())
        } catch (e: CancellationException) {
            runCatching { process.destroy() }
            runCatching { process.destroyForcibly() }
            throw e
        } catch (e: InterruptedException) {
            runCatching { process.destroy() }
            FfmpegProcessResult(exitCode = -1, output = "Execução do FFmpeg interrompida.")
        } finally {
            if (processId != null) {
                activeProcesses.remove(processId, process)
            }
        }
    }

    private fun killProcess(processId: String) {
        val process = activeProcesses.remove(processId) ?: return
        runCatching { process.destroy() }
        runCatching {
            if (process.isAlive) {
                process.destroyForcibly()
            }
        }
    }

    private data class FfmpegProcessResult(
        val exitCode: Int,
        val output: String
    )

    companion object {
        private const val MAX_CAPTURED_OUTPUT_CHARS = 256_000
        private const val MAX_ERROR_CHARS = 400
    }
}
