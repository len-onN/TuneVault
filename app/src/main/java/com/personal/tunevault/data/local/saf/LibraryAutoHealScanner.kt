package com.personal.tunevault.data.local.saf

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.ReconciliationReport
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.repository.MediaRepository
import com.personal.tunevault.domain.service.LibraryScannerGateway
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 4-step Auto-Healing SAF library reconciler implementing [LibraryScannerGateway] (ADR-02, RN-D04).
 *
 * 1. **Scan:** Recursively lists supported audio/video files across all `monitored_roots`.
 * 2. **Fast-Path Unchanged:** Existing DB items with matching `documentUri`, `fileSizeBytes`,
 *    and `isMissing == false` skip hashing entirely.
 * 3. **Missing / Moved Candidates:** Remaining DB records are indexed in memory by
 *    `(fileSizeBytes, partialHashHex)` for O(1) lookups.
 * 4. **Match & Heal vs. New Import:** Unknown scanned files compute their O(1) fast hash:
 *    - If a `(fileSizeBytes, partialHashHex)` match exists, updates `documentUri`, `relativePath`,
 *      `fileName`, and `isMissing = false` **preserving the original primary `mediaId`** (keeping
 *      all `playlist_entries` and `media_chapters` intact).
 *    - Otherwise, extracts local metadata and inserts a new [MediaItem] (or refreshes an in-place
 *      modified item at the same URI).
 *    - Unmatched candidates are marked `isMissing = true` without deleting playlist memberships.
 */
@Singleton
class LibraryAutoHealScanner internal constructor(
    private val storageGateway: StorageGateway,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
    private val clock: () -> Long
) : LibraryScannerGateway {

    @Inject
    constructor(
        storageGateway: StorageGateway,
        mediaRepository: MediaRepository,
        dispatchers: DispatcherProvider
    ) : this(
        storageGateway = storageGateway,
        mediaRepository = mediaRepository,
        dispatchers = dispatchers,
        clock = { System.currentTimeMillis() }
    )

    private val scanMutex = Mutex()

    override suspend fun scanAndReconcile(): AppResult<ReconciliationReport, DomainError> =
        scanMutex.withLock {
            withContext(dispatchers.io) {
                executeReconciliation()
            }
        }

    private suspend fun executeReconciliation(): AppResult<ReconciliationReport, DomainError> {
        val startedAtMs = clock()
        val roots = mediaRepository.getMonitoredRootsSnapshot()

        if (roots.isEmpty()) {
            return AppResult.Success(
                ReconciliationReport(
                    scannedFilesCount = 0,
                    unchangedCount = 0,
                    newlyImportedCount = 0,
                    healedCount = 0,
                    missingCount = 0,
                    durationMs = (clock() - startedAtMs).coerceAtLeast(0L),
                    missingMediaIds = emptyList()
                )
            )
        }

        // Step 1: Recursive scan across all monitored SAF roots (deduplicated by documentUri).
        val scannedByUri = LinkedHashMap<String, SafFileEntry>()
        for (root in roots) {
            when (val listResult = storageGateway.listSupportedFiles(root.treeUri)) {
                is AppResult.Success -> {
                    for (entry in listResult.data) {
                        scannedByUri.putIfAbsent(entry.documentUri, entry)
                    }
                }
                is AppResult.Failure -> {
                    // Abort safely rather than falsely marking the user's library as missing.
                    return listResult
                }
            }
        }

        val scannedEntries = scannedByUri.values.toList()
        val existingItems = mediaRepository.getAllMediaSnapshot(includeMissing = true)
        val existingByUri = existingItems.associateBy { it.documentUri }

        // Step 2: Fast-path unchanged files (zero hashing required).
        var unchangedCount = 0
        var healedCount = 0
        var newlyImportedCount = 0

        val resolvedExistingIds = HashSet<Long>()
        val unknownEntries = ArrayList<SafFileEntry>()

        for (entry in scannedEntries) {
            val normalizedPath = SupportedMediaFormats.normalizeRelativePath(entry.relativePath)
            val existing = existingByUri[entry.documentUri]

            if (existing != null && existing.fileSizeBytes == entry.fileSizeBytes && !existing.isMissing) {
                resolvedExistingIds += existing.id
                val existingNormalizedPath = SupportedMediaFormats.normalizeRelativePath(existing.relativePath)
                if (existingNormalizedPath == normalizedPath && existing.fileName == entry.fileName) {
                    unchangedCount++
                } else {
                    mediaRepository.updateMediaLocation(
                        mediaId = existing.id,
                        documentUri = entry.documentUri,
                        relativePath = normalizedPath,
                        fileName = entry.fileName,
                        isMissing = false
                    )
                    healedCount++
                }
            } else {
                unknownEntries += entry
            }
        }

        // Step 3: Index unmatched DB records by (fileSizeBytes, partialHashHex) for O(1) lookup.
        // Active records come before previously-missing ones, ordered deterministically by id.
        val missingCandidatesByKey = LinkedHashMap<ContentFingerprint, ArrayDeque<MediaItem>>()
        val remainingCandidatesById = LinkedHashMap<Long, MediaItem>()
        val activeUriOwnerByUri = HashMap<String, Long>()

        existingItems
            .asSequence()
            .filter { it.id !in resolvedExistingIds }
            .sortedWith(compareBy<MediaItem> { it.isMissing }.thenBy { it.id })
            .forEach { item ->
                val key = ContentFingerprint(item.fileSizeBytes, item.partialHashHex)
                missingCandidatesByKey.getOrPut(key) { ArrayDeque() }.addLast(item)
                remainingCandidatesById[item.id] = item
                activeUriOwnerByUri[item.documentUri] = item.id
            }

        // Step 4: Match & Heal vs. New Import.
        for (entry in unknownEntries) {
            val normalizedPath = SupportedMediaFormats.normalizeRelativePath(entry.relativePath)
            val hashResult = storageGateway.computeFastContentHash(
                documentUri = entry.documentUri,
                fileSizeBytes = entry.fileSizeBytes
            )

            val partialHashHex = when (hashResult) {
                is AppResult.Success -> hashResult.data
                is AppResult.Failure -> {
                    if (hashResult.error is DomainError.PermissionDenied) {
                        return hashResult
                    }
                    // Skip transiently disappeared/unreadable individual file without aborting scan.
                    continue
                }
            }

            val key = ContentFingerprint(entry.fileSizeBytes, partialHashHex)
            val candidateQueue = missingCandidatesByKey[key]
            val candidate = pollNextActiveCandidate(candidateQueue, remainingCandidatesById)

            if (candidate != null) {
                // Prevent UNIQUE(documentUri) conflict if two files swapped names/URIs externally.
                val currentUriOwnerId = activeUriOwnerByUri[entry.documentUri]
                if (currentUriOwnerId != null && currentUriOwnerId != candidate.id) {
                    val occupant = remainingCandidatesById[currentUriOwnerId]
                    if (occupant != null) {
                        val stagingUri = "$STAGING_URI_PREFIX${occupant.id}/${entry.documentUri}"
                        mediaRepository.updateMediaLocation(
                            mediaId = occupant.id,
                            documentUri = stagingUri,
                            relativePath = occupant.relativePath,
                            fileName = occupant.fileName,
                            isMissing = occupant.isMissing
                        )
                        activeUriOwnerByUri.remove(entry.documentUri)
                        activeUriOwnerByUri[stagingUri] = occupant.id
                        remainingCandidatesById[occupant.id] = occupant.copy(documentUri = stagingUri)
                    }
                }

                activeUriOwnerByUri.remove(candidate.documentUri)
                mediaRepository.updateMediaLocation(
                    mediaId = candidate.id,
                    documentUri = entry.documentUri,
                    relativePath = normalizedPath,
                    fileName = entry.fileName,
                    isMissing = false
                )
                activeUriOwnerByUri[entry.documentUri] = candidate.id
                resolvedExistingIds += candidate.id
                healedCount++
            } else {
                // No fingerprint match: either an in-place content update at the same URI, or a brand-new file.
                val metadata = when (val metaResult = storageGateway.extractLocalMetadata(entry.documentUri)) {
                    is AppResult.Success -> metaResult.data
                    is AppResult.Failure -> null
                }

                val existingAtUri = existingByUri[entry.documentUri]
                if (existingAtUri != null && remainingCandidatesById.remove(existingAtUri.id) != null) {
                    val refreshed = existingAtUri.copy(
                        documentUri = entry.documentUri,
                        relativePath = normalizedPath,
                        fileName = entry.fileName,
                        title = metadata?.title?.takeIf { it.isNotBlank() }
                            ?: existingAtUri.title.ifBlank {
                                SupportedMediaFormats.defaultTitleFromFileName(entry.fileName)
                            },
                        artist = metadata?.artist ?: existingAtUri.artist,
                        album = metadata?.album ?: existingAtUri.album,
                        trackNumber = metadata?.trackNumber ?: existingAtUri.trackNumber,
                        mediaType = entry.mediaType,
                        durationMs = metadata?.durationMs?.takeIf { it > 0L } ?: existingAtUri.durationMs,
                        fileSizeBytes = entry.fileSizeBytes,
                        partialHashHex = partialHashHex,
                        isMissing = false,
                        audioCodec = AudioQualityClassifier.normalizeCodec(metadata?.audioCodec)
                            ?: existingAtUri.audioCodec,
                        audioBitrateKbps = metadata?.audioBitrateKbps?.takeIf { it > 0 }
                            ?: existingAtUri.audioBitrateKbps
                    )
                    mediaRepository.upsertMedia(refreshed)
                    resolvedExistingIds += existingAtUri.id
                    healedCount++
                } else {
                    val newItem = MediaItem(
                        id = 0L,
                        documentUri = entry.documentUri,
                        relativePath = normalizedPath,
                        fileName = entry.fileName,
                        title = metadata?.title?.takeIf { it.isNotBlank() }
                            ?: SupportedMediaFormats.defaultTitleFromFileName(entry.fileName),
                        artist = metadata?.artist,
                        album = metadata?.album,
                        trackNumber = metadata?.trackNumber,
                        mediaType = entry.mediaType,
                        durationMs = metadata?.durationMs ?: 0L,
                        fileSizeBytes = entry.fileSizeBytes,
                        partialHashHex = partialHashHex,
                        isMissing = false,
                        createdAtEpochMs = clock(),
                        audioCodec = AudioQualityClassifier.normalizeCodec(metadata?.audioCodec),
                        audioBitrateKbps = metadata?.audioBitrateKbps?.takeIf { it > 0 }
                    )
                    mediaRepository.upsertMedia(newItem)
                    newlyImportedCount++
                }
            }
        }

        // Remaining unmatched candidates are marked missing (preserving playlists and chapters).
        val remainingMissing = remainingCandidatesById.values.toList()
        val newlyMissingIds = remainingMissing
            .filter { !it.isMissing }
            .map { it.id }

        if (newlyMissingIds.isNotEmpty()) {
            mediaRepository.markMissing(newlyMissingIds, isMissing = true)
        }

        val allMissingIds = remainingMissing.map { it.id }
        val durationMs = (clock() - startedAtMs).coerceAtLeast(0L)

        return AppResult.Success(
            ReconciliationReport(
                scannedFilesCount = scannedEntries.size,
                unchangedCount = unchangedCount,
                newlyImportedCount = newlyImportedCount,
                healedCount = healedCount,
                missingCount = allMissingIds.size,
                durationMs = durationMs,
                missingMediaIds = allMissingIds
            )
        )
    }

    private fun pollNextActiveCandidate(
        queue: ArrayDeque<MediaItem>?,
        remainingCandidatesById: MutableMap<Long, MediaItem>
    ): MediaItem? {
        if (queue == null) return null
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            val live = remainingCandidatesById.remove(next.id)
            if (live != null) {
                return live
            }
        }
        return null
    }

    private data class ContentFingerprint(
        val fileSizeBytes: Long,
        val partialHashHex: String
    )

    companion object {
        private const val STAGING_URI_PREFIX = "tunevault-reconcile-staging://"
    }
}
