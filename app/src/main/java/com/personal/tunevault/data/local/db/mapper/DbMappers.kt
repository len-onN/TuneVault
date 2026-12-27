package com.personal.tunevault.data.local.db.mapper

import com.personal.tunevault.data.local.db.dao.MediaItemWithChapterCount
import com.personal.tunevault.data.local.db.dao.PlaylistWithItemCount
import com.personal.tunevault.data.local.db.entity.DiagnosticLogEntity
import com.personal.tunevault.data.local.db.entity.DownloadTaskEntity
import com.personal.tunevault.data.local.db.entity.MediaChapterEntity
import com.personal.tunevault.data.local.db.entity.MediaItemEntity
import com.personal.tunevault.data.local.db.entity.MonitoredRootEntity
import com.personal.tunevault.data.local.db.entity.PlaylistEntity
import com.personal.tunevault.data.local.db.entity.SlicingDraftEntity
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SlicingDraft
import com.personal.tunevault.domain.util.AudioLanguageFormatter

fun MonitoredRootEntity.toDomain(): MonitoredRoot = MonitoredRoot(
    id = id,
    treeUri = treeUri,
    displayName = displayName,
    isPrimaryRoot = isPrimaryRoot,
    addedAtEpochMs = addedAtEpochMs
)

fun MonitoredRoot.toEntity(): MonitoredRootEntity = MonitoredRootEntity(
    id = id,
    treeUri = treeUri,
    displayName = displayName,
    isPrimaryRoot = isPrimaryRoot,
    addedAtEpochMs = addedAtEpochMs
)

fun MediaItemWithChapterCount.toDomain(): MediaItem = mediaItem.toDomain(chapterCount = chapterCount)

fun MediaItemEntity.toDomain(chapterCount: Int = 0): MediaItem = MediaItem(
    id = id,
    documentUri = documentUri,
    relativePath = normalizeRelativePath(relativePath),
    fileName = fileName,
    title = title,
    artist = artist,
    album = album,
    trackNumber = trackNumber,
    mediaType = enumValueOf<MediaType>(mediaType),
    durationMs = durationMs,
    fileSizeBytes = fileSizeBytes,
    partialHashHex = partialHashHex,
    thumbnailPath = thumbnailPath,
    sourceYoutubeId = sourceYoutubeId,
    rawDescription = rawDescription,
    lastPlayedPositionMs = lastPlayedPositionMs,
    chapterCount = chapterCount,
    isMissing = isMissing,
    createdAtEpochMs = createdAtEpochMs,
    audioCodec = audioCodec,
    audioBitrateKbps = audioBitrateKbps
)

fun MediaItem.toEntity(): MediaItemEntity = MediaItemEntity(
    id = id,
    documentUri = documentUri,
    relativePath = normalizeRelativePath(relativePath),
    fileName = fileName,
    title = title,
    artist = artist,
    album = album,
    trackNumber = trackNumber,
    mediaType = mediaType.name,
    durationMs = durationMs,
    fileSizeBytes = fileSizeBytes,
    partialHashHex = partialHashHex,
    thumbnailPath = thumbnailPath,
    sourceYoutubeId = sourceYoutubeId,
    rawDescription = rawDescription,
    lastPlayedPositionMs = lastPlayedPositionMs,
    isMissing = isMissing,
    createdAtEpochMs = createdAtEpochMs,
    audioCodec = audioCodec,
    audioBitrateKbps = audioBitrateKbps
)

fun MediaChapterEntity.toDomain(): MediaChapter = MediaChapter(
    id = id,
    mediaId = mediaId,
    title = title,
    startMs = startMs,
    endMs = endMs,
    source = enumValueOf<SegmentSource>(source),
    orderIndex = orderIndex
)

fun MediaChapter.toEntity(): MediaChapterEntity = MediaChapterEntity(
    id = id,
    mediaId = mediaId,
    title = title,
    startMs = startMs,
    endMs = endMs,
    source = source.name,
    orderIndex = orderIndex
)

fun PlaylistWithItemCount.toDomain(): Playlist = playlist.toDomain(itemCount = itemCount)

fun PlaylistEntity.toDomain(itemCount: Int = 0): Playlist = Playlist(
    id = id,
    name = name,
    description = description,
    itemCount = itemCount,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun Playlist.toEntity(): PlaylistEntity = PlaylistEntity(
    id = id,
    name = name,
    description = description,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs
)

fun DownloadTaskEntity.toDomain(): DownloadTask = DownloadTask(
    id = id,
    youtubeUrl = youtubeUrl,
    title = title,
    mode = enumValueOf<DownloadMode>(mode),
    targetRelativePath = normalizeRelativePath(targetRelativePath),
    targetPlaylistId = targetPlaylistId,
    trimStartMs = trimStartMs,
    trimEndMs = trimEndMs,
    status = enumValueOf<DownloadStatus>(status),
    progressPercent = progressPercent,
    rawTempFilePath = rawTempFilePath,
    errorMessage = errorMessage,
    requestedQuality = requestedQuality,
    createdAtEpochMs = createdAtEpochMs,
    batchId = batchId,
    batchTitle = batchTitle,
    sourcePlaylistUrl = sourcePlaylistUrl,
    albumOverride = albumOverride,
    artistOverride = artistOverride,
    trackNumber = trackNumber,
    trackTotal = trackTotal,
    requestedAudioTracks = AudioLanguageFormatter.decodeTrackKeysCsv(requestedAudioTracks)
)

fun DownloadTask.toEntity(): DownloadTaskEntity = DownloadTaskEntity(
    id = id,
    youtubeUrl = youtubeUrl,
    title = title,
    mode = mode.name,
    targetRelativePath = normalizeRelativePath(targetRelativePath),
    targetPlaylistId = targetPlaylistId,
    trimStartMs = trimStartMs,
    trimEndMs = trimEndMs,
    status = status.name,
    progressPercent = progressPercent,
    rawTempFilePath = rawTempFilePath,
    errorMessage = errorMessage,
    requestedQuality = requestedQuality,
    createdAtEpochMs = createdAtEpochMs,
    batchId = batchId,
    batchTitle = batchTitle,
    sourcePlaylistUrl = sourcePlaylistUrl,
    albumOverride = albumOverride,
    artistOverride = artistOverride,
    trackNumber = trackNumber,
    trackTotal = trackTotal,
    requestedAudioTracks = AudioLanguageFormatter.encodeTrackKeysCsv(requestedAudioTracks)
)

fun SlicingDraftEntity.toDomain(serializer: SliceSegmentsSerializer): SlicingDraft = SlicingDraft(
    id = id,
    sourceFilePath = sourceFilePath,
    sourceYoutubeUrl = sourceYoutubeUrl,
    albumTitle = albumTitle,
    artistName = artistName,
    coverArtPath = coverArtPath,
    targetRelativePath = normalizeRelativePath(targetRelativePath),
    createPlaylist = createPlaylist,
    segments = serializer.decode(segmentsJson),
    updatedAtEpochMs = updatedAtEpochMs
)

fun SlicingDraft.toEntity(serializer: SliceSegmentsSerializer): SlicingDraftEntity = SlicingDraftEntity(
    id = id,
    sourceFilePath = sourceFilePath,
    sourceYoutubeUrl = sourceYoutubeUrl,
    albumTitle = albumTitle,
    artistName = artistName,
    coverArtPath = coverArtPath,
    targetRelativePath = normalizeRelativePath(targetRelativePath),
    createPlaylist = createPlaylist,
    segmentsJson = serializer.encode(segments),
    updatedAtEpochMs = updatedAtEpochMs
)

fun DiagnosticLogEntity.toDomain(): DiagnosticLogEntry = DiagnosticLogEntry(
    id = id,
    timestampEpochMs = timestampEpochMs,
    severity = enumValueOf<DiagnosticSeverity>(severity),
    category = enumValueOf<DiagnosticCategory>(category),
    operation = operation,
    summaryMessage = summaryMessage,
    technicalDetails = technicalDetails,
    targetUrlOrPath = targetUrlOrPath,
    contextTitle = contextTitle,
    taskId = taskId,
    batchId = batchId,
    stageOrAttempt = stageOrAttempt,
    extractorVersion = extractorVersion,
    appVersion = appVersion
)

fun DiagnosticLogEntry.toEntity(): DiagnosticLogEntity = DiagnosticLogEntity(
    id = id,
    timestampEpochMs = timestampEpochMs,
    severity = severity.name,
    category = category.name,
    operation = operation,
    summaryMessage = summaryMessage,
    technicalDetails = technicalDetails,
    targetUrlOrPath = targetUrlOrPath,
    contextTitle = contextTitle,
    taskId = taskId,
    batchId = batchId,
    stageOrAttempt = stageOrAttempt,
    extractorVersion = extractorVersion,
    appVersion = appVersion
)

/**
 * Normalizes a SAF relative folder path so `""`, `"/"`, and `"/Ambient/Open Session/"` share one canonical form.
 */
fun normalizeRelativePath(rawPath: String): String =
    rawPath
        .replace('\\', '/')
        .split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(separator = "/")

/**
 * Escapes SQLite `LIKE` wildcard characters (`\`, `%`, `_`) for use with `ESCAPE '\'`.
 */
fun escapeSqlLike(rawValue: String): String =
    buildString(rawValue.length) {
        for (ch in rawValue) {
            when (ch) {
                '\\', '%', '_' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }
