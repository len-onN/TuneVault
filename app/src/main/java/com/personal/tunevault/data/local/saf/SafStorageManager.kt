package com.personal.tunevault.data.local.saf

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.service.StorageGateway
import com.personal.tunevault.domain.util.AudioQualityClassifier
import com.personal.tunevault.domain.util.FolderPathUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Concrete Android Storage Access Framework (SAF) gateway implementing [StorageGateway] (ADR-02).
 *
 * Uses `DocumentsContract` child cursor queries for fast recursive scans (avoiding N+1 IPC calls
 * from `DocumentFile.listFiles()`), `DocumentFile` for folder/file creation, `FastContentHasher`
 * for O(1) `FileChannel` hashing, and `MediaMetadataRetriever` for local tag extraction.
 */
@Singleton
class SafStorageManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fastContentHasher: FastContentHasher,
    private val dispatchers: DispatcherProvider
) : StorageGateway {

    override suspend fun persistTreePermission(
        treeUri: String
    ): AppResult<MonitoredRoot, DomainError> = runStorageCall("persist tree permission") {
        if (treeUri.isBlank()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("SAF tree URI cannot be blank")
            )
        }

        val uri = Uri.parse(treeUri)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)

        val rootDoc = DocumentFile.fromTreeUri(context, uri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.Storage("Unable to open SAF root directory for $treeUri")
            )

        if (!rootDoc.exists() || !rootDoc.isDirectory) {
            return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Selected SAF folder does not exist or is not a directory")
            )
        }

        val displayName = rootDoc.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: deriveDisplayNameFromTreeUri(treeUri)

        AppResult.Success(
            MonitoredRoot(
                treeUri = treeUri,
                displayName = displayName,
                isPrimaryRoot = false,
                addedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun listSubfolders(
        treeUri: String
    ): AppResult<List<String>, DomainError> = runStorageCall("list SAF subfolders") {
        val (rootUri, rootDoc) = resolveReadableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot read SAF root directory: $treeUri")
            )

        val folders = linkedSetOf<String>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(rootUri) }.getOrNull()

        if (rootDocId != null && traverseWithDocumentsContract(rootUri, rootDocId, folders, null)) {
            AppResult.Success(folders.sortedWith(String.CASE_INSENSITIVE_ORDER))
        } else {
            traverseWithDocumentFile(rootDoc, "", folders, null)
            AppResult.Success(folders.sortedWith(String.CASE_INSENSITIVE_ORDER))
        }
    }

    override suspend fun createSubfolder(
        treeUri: String,
        relativePath: String
    ): AppResult<String, DomainError> = runStorageCall("create SAF subfolder") {
        val (_, rootDoc) = resolveWritableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot write to SAF root directory: $treeUri")
            )

        val normalized = SupportedMediaFormats.normalizeRelativePath(relativePath)
        if (normalized.isEmpty()) {
            return@runStorageCall AppResult.Success("")
        }

        when (val resolved = resolveOrCreateDirectory(rootDoc, normalized)) {
            is AppResult.Success -> AppResult.Success(normalized)
            is AppResult.Failure -> resolved
        }
    }

    override suspend fun inspectSubfolder(
        treeUri: String,
        relativePath: String
    ): AppResult<SubfolderInspection, DomainError> = runStorageCall("inspect SAF subfolder") {
        val normalized = FolderPathUtils.normalizeRelativePath(relativePath)
        if (normalized.isEmpty()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser inspecionada para exclusão.")
            )
        }

        val (rootUri, rootDoc) = resolveReadableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot read SAF root directory: $treeUri")
            )

        val (_, targetDir) = findParentAndTarget(rootDoc, normalized)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Pasta não encontrada: $normalized")
            )

        val counts = countSubfolderContentsWithContract(rootUri, targetDir.uri)
            ?: countSubfolderContentsWithDocumentFile(targetDir)

        AppResult.Success(
            SubfolderInspection(
                relativePath = normalized,
                directFileCount = counts.directFiles,
                totalFileCount = counts.totalFiles,
                directSubfolderCount = counts.directSubfolders,
                totalSubfolderCount = counts.totalSubfolders
            )
        )
    }

    override suspend fun renameSubfolder(
        treeUri: String,
        oldRelativePath: String,
        newFolderName: String
    ): AppResult<String, DomainError> = runStorageCall("rename SAF subfolder") {
        val normalizedOld = FolderPathUtils.normalizeRelativePath(oldRelativePath)
        if (normalizedOld.isEmpty()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser renomeada.")
            )
        }

        val validatedName = when (val validation = FolderPathUtils.validateSingleFolderName(newFolderName)) {
            is AppResult.Success -> validation.data
            is AppResult.Failure -> return@runStorageCall validation
        }

        val (_, rootDoc) = resolveWritableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot write to SAF root directory: $treeUri")
            )

        val (parentDir, targetDir) = findParentAndTarget(rootDoc, normalizedOld)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Pasta não encontrada: $normalizedOld")
            )

        val conflict = parentDir.listFiles().any { sibling ->
            sibling.uri != targetDir.uri &&
                sibling.name?.equals(validatedName, ignoreCase = true) == true
        }
        if (conflict) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("Já existe um item com o nome \"$validatedName\" neste local.")
            )
        }

        val renamedByContract = runCatching {
            DocumentsContract.renameDocument(context.contentResolver, targetDir.uri, validatedName) != null
        }.getOrDefault(false)

        val renamed = renamedByContract || runCatching { targetDir.renameTo(validatedName) }.getOrDefault(false)
        if (!renamed) {
            return@runStorageCall AppResult.Failure(
                DomainError.Storage("Não foi possível renomear a pasta \"$normalizedOld\".")
            )
        }

        val parentPath = FolderPathUtils.parentPathOf(normalizedOld)
        AppResult.Success(FolderPathUtils.joinPath(parentPath, validatedName))
    }

    override suspend fun deleteSubfolder(
        treeUri: String,
        relativePath: String,
        moveContentsToParent: Boolean
    ): AppResult<Unit, DomainError> = runStorageCall("delete SAF subfolder") {
        val normalized = FolderPathUtils.normalizeRelativePath(relativePath)
        if (normalized.isEmpty()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("A Pasta Geral (raiz) não pode ser excluída.")
            )
        }

        val (_, rootDoc) = resolveWritableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot write to SAF root directory: $treeUri")
            )

        val (parentDir, targetDir) = findParentAndTarget(rootDoc, normalized)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Pasta não encontrada: $normalized")
            )

        if (moveContentsToParent) {
            when (val moveResult = moveDirectoryContentsToParent(targetDir, parentDir)) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> return@runStorageCall moveResult
            }
        }

        val deleted = deleteRecursively(targetDir)
        if (deleted) {
            AppResult.Success(Unit)
        } else {
            AppResult.Failure(
                DomainError.Storage("Não foi possível excluir a pasta \"$normalized\".")
            )
        }
    }

    override suspend fun listSupportedFiles(
        treeUri: String
    ): AppResult<List<SafFileEntry>, DomainError> = runStorageCall("list SAF supported files") {
        val (rootUri, rootDoc) = resolveReadableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot read SAF root directory: $treeUri")
            )

        val entries = mutableListOf<SafFileEntry>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(rootUri) }.getOrNull()

        if (rootDocId != null && traverseWithDocumentsContract(rootUri, rootDocId, null, entries)) {
            AppResult.Success(entries)
        } else {
            traverseWithDocumentFile(rootDoc, "", null, entries)
            AppResult.Success(entries)
        }
    }

    override suspend fun copyLocalFileToSaf(
        localFilePath: String,
        treeUri: String,
        relativePath: String,
        targetFileName: String,
        mimeType: String
    ): AppResult<SafFileEntry, DomainError> = runStorageCall("copy local file to SAF") {
        val localFile = File(localFilePath)
        if (!localFile.exists() || !localFile.isFile || !localFile.canRead()) {
            return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Source local file does not exist or is unreadable: $localFilePath")
            )
        }

        val safeFileName = SupportedMediaFormats.sanitizeSegmentName(targetFileName)
        if (safeFileName.isEmpty()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("Target SAF file name cannot be blank")
            )
        }

        val (_, rootDoc) = resolveWritableRoot(treeUri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.PermissionDenied("Cannot write to SAF root directory: $treeUri")
            )

        val normalizedPath = SupportedMediaFormats.normalizeRelativePath(relativePath)
        val targetDir = when (val dirResult = resolveOrCreateDirectory(rootDoc, normalizedPath)) {
            is AppResult.Success -> dirResult.data
            is AppResult.Failure -> return@runStorageCall dirResult
        }

        val resolvedMime = mimeType.trim().ifEmpty {
            SupportedMediaFormats.mimeTypeForFileName(safeFileName)
        }

        val createdDoc = targetDir.createFile(resolvedMime, safeFileName)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.Storage("Failed to create SAF document '$safeFileName' in '$normalizedPath'")
            )

        try {
            val outputStream = context.contentResolver.openOutputStream(createdDoc.uri, "w")
                ?: throw IOException("ContentResolver returned null OutputStream for ${createdDoc.uri}")

            BufferedInputStream(FileInputStream(localFile), COPY_BUFFER_SIZE_BYTES).use { input ->
                outputStream.use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        } catch (e: Throwable) {
            runCatching { createdDoc.delete() }
            if (e is CancellationException) throw e
            throw e
        }

        var actualDocUri = createdDoc.uri
        var actualFileName = createdDoc.name?.takeIf { it.isNotBlank() } ?: safeFileName
        if (needsDuplicateExtensionRename(expectedFileName = safeFileName, createdFileName = actualFileName)) {
            val renamedUri = runCatching {
                DocumentsContract.renameDocument(context.contentResolver, actualDocUri, safeFileName)
            }.getOrNull()
            if (renamedUri != null) {
                actualDocUri = renamedUri
                val refreshedName = runCatching {
                    DocumentFile.fromSingleUri(context, renamedUri)?.name
                }.getOrNull()?.takeIf { it.isNotBlank() }
                actualFileName = refreshedName ?: safeFileName
            }
        }
        val actualSize = runCatching {
            DocumentFile.fromSingleUri(context, actualDocUri)?.length()
        }.getOrNull()?.takeIf { it > 0L } ?: localFile.length()
        val mediaType = SupportedMediaFormats.mediaTypeForFileName(actualFileName)
            ?: SupportedMediaFormats.mediaTypeForFileName(safeFileName)
            ?: if (resolvedMime.startsWith("video/", ignoreCase = true)) {
                MediaType.VIDEO
            } else {
                MediaType.AUDIO
            }

        AppResult.Success(
            SafFileEntry(
                documentUri = actualDocUri.toString(),
                relativePath = normalizedPath,
                fileName = actualFileName,
                fileSizeBytes = actualSize,
                mediaType = mediaType
            )
        )
    }

    override suspend fun copySafFileToLocal(
        documentUri: String,
        localDestPath: String
    ): AppResult<String, DomainError> = runStorageCall("copy SAF file to local path") {
        if (documentUri.isBlank() || localDestPath.isBlank()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("documentUri and localDestPath must not be blank")
            )
        }

        val destFile = File(localDestPath)
        destFile.parentFile?.mkdirs()

        val uri = Uri.parse(documentUri)
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: return@runStorageCall AppResult.Failure(
                DomainError.NotFound("Unable to open InputStream for SAF document: $documentUri")
            )

        try {
            inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        } catch (e: Throwable) {
            runCatching { destFile.delete() }
            if (e is CancellationException) throw e
            throw e
        }

        AppResult.Success(destFile.absolutePath)
    }

    override suspend fun deleteDocument(
        documentUri: String
    ): AppResult<Unit, DomainError> = runStorageCall("delete SAF document") {
        if (documentUri.isBlank()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("documentUri cannot be blank")
            )
        }

        val uri = Uri.parse(documentUri)
        val deletedByContract = runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        }.getOrDefault(false)

        if (deletedByContract) {
            return@runStorageCall AppResult.Success(Unit)
        }

        val doc = DocumentFile.fromSingleUri(context, uri)
        if (doc != null && doc.delete()) {
            AppResult.Success(Unit)
        } else {
            AppResult.Failure(DomainError.Storage("Failed to delete SAF document: $documentUri"))
        }
    }

    override suspend fun computeFastContentHash(
        documentUri: String,
        fileSizeBytes: Long
    ): AppResult<String, DomainError> {
        if (documentUri.isBlank()) {
            return AppResult.Failure(DomainError.InvalidInput("documentUri cannot be blank"))
        }
        return fastContentHasher.computeHash(
            contentResolver = context.contentResolver,
            documentUri = Uri.parse(documentUri),
            expectedFileSizeBytes = fileSizeBytes.takeIf { it >= 0L }
        )
    }

    override suspend fun extractLocalMetadata(
        documentUri: String
    ): AppResult<LocalMediaMetadata, DomainError> = runStorageCall("extract local media metadata") {
        if (documentUri.isBlank()) {
            return@runStorageCall AppResult.Failure(
                DomainError.InvalidInput("documentUri cannot be blank")
            )
        }

        val isUri = documentUri.contains("://")
        val retriever = MediaMetadataRetriever()
        try {
            var fileNameHint: String? = null
            var fileSizeBytes = 0L

            if (isUri) {
                val parsedUri = Uri.parse(documentUri)
                retriever.setDataSource(context, parsedUri)
                val singleDoc = runCatching { DocumentFile.fromSingleUri(context, parsedUri) }.getOrNull()
                fileNameHint = singleDoc?.name ?: Uri.decode(documentUri).substringAfterLast('/')
                fileSizeBytes = singleDoc?.length()?.coerceAtLeast(0L) ?: 0L
            } else {
                val localFile = File(documentUri)
                if (!localFile.exists() || !localFile.isFile) {
                    return@runStorageCall AppResult.Failure(
                        DomainError.NotFound("Local media file does not exist: $documentUri")
                    )
                }
                retriever.setDataSource(documentUri)
                fileNameHint = localFile.name
                fileSizeBytes = localFile.length().coerceAtLeast(0L)
            }

            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val trackNumber = SupportedMediaFormats.parseTrackNumber(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            )
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            val mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                ?.equals("yes", ignoreCase = true) == true
            val rawBitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.trim()
                ?.toLongOrNull()
                ?.let { bitsPerSec -> (bitsPerSec / 1_000.0).roundToInt() }
                ?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }

            val (audioCodec, audioBitrateKbps) = resolveExtractedAudioQuality(
                fileName = fileNameHint,
                mimeType = mimeType,
                hasVideo = hasVideo,
                retrieverBitrateKbps = rawBitrateKbps,
                durationMs = durationMs,
                fileSizeBytes = fileSizeBytes
            )

            AppResult.Success(
                LocalMediaMetadata(
                    title = title,
                    artist = artist,
                    album = album,
                    trackNumber = trackNumber,
                    durationMs = durationMs,
                    audioCodec = audioCodec,
                    audioBitrateKbps = audioBitrateKbps
                )
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveReadableRoot(treeUri: String): Pair<Uri, DocumentFile>? {
        if (treeUri.isBlank()) return null
        val uri = Uri.parse(treeUri)
        val doc = DocumentFile.fromTreeUri(context, uri) ?: return null
        if (!doc.exists() || !doc.isDirectory || !doc.canRead()) return null
        return uri to doc
    }

    private fun resolveWritableRoot(treeUri: String): Pair<Uri, DocumentFile>? {
        val pair = resolveReadableRoot(treeUri) ?: return null
        if (!pair.second.canWrite()) return null
        return pair
    }

    private fun resolveOrCreateDirectory(
        rootDoc: DocumentFile,
        normalizedRelativePath: String
    ): AppResult<DocumentFile, DomainError> {
        if (normalizedRelativePath.isEmpty()) {
            return AppResult.Success(rootDoc)
        }

        var current = rootDoc
        val segments = normalizedRelativePath.split('/')
        for (rawSegment in segments) {
            val segment = SupportedMediaFormats.sanitizeSegmentName(rawSegment)
            if (segment.isEmpty()) continue

            val existing = current.findFile(segment)
            current = when {
                existing != null && existing.isDirectory -> existing
                existing != null -> {
                    return AppResult.Failure(
                        DomainError.Storage(
                            "Cannot create subfolder '$segment' because a file with the same name exists"
                        )
                    )
                }
                else -> {
                    current.createDirectory(segment)
                        ?: return AppResult.Failure(
                            DomainError.Storage("Failed to create subfolder '$segment'")
                        )
                }
            }
        }

        return AppResult.Success(current)
    }

    private fun findChildCaseInsensitive(
        parent: DocumentFile,
        segment: String
    ): DocumentFile? {
        parent.findFile(segment)?.let { return it }
        return parent.listFiles().firstOrNull { child ->
            child.name?.equals(segment, ignoreCase = true) == true
        }
    }

    private fun findParentAndTarget(
        rootDoc: DocumentFile,
        normalizedRelativePath: String
    ): Pair<DocumentFile, DocumentFile>? {
        val segments = normalizedRelativePath.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null

        var parent = rootDoc
        for (index in segments.indices) {
            val child = findChildCaseInsensitive(parent, segments[index]) ?: return null
            if (!child.isDirectory) return null
            if (index == segments.lastIndex) {
                return parent to child
            }
            parent = child
        }
        return null
    }

    private fun countSubfolderContentsWithContract(
        rootUri: Uri,
        targetUri: Uri
    ): FolderCounts? {
        val targetDocId = runCatching { DocumentsContract.getDocumentId(targetUri) }.getOrNull()
            ?: return null

        val queue = ArrayDeque<Pair<String, Int>>()
        val visited = hashSetOf(targetDocId)
        queue.addLast(targetDocId to 0)

        var directFiles = 0
        var totalFiles = 0
        var directSubfolders = 0
        var totalSubfolders = 0
        var isFirstQuery = true

        while (queue.isNotEmpty()) {
            val (parentDocId, depth) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, parentDocId)
            val cursor = context.contentResolver.query(
                childrenUri,
                CHILD_PROJECTION,
                null,
                null,
                null
            )

            if (cursor == null) {
                if (isFirstQuery) return null
                continue
            }
            isFirstQuery = false

            cursor.use { c ->
                val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                if (idCol < 0 || nameCol < 0 || mimeCol < 0) return null

                while (c.moveToNext()) {
                    val childDocId = c.getString(idCol) ?: continue
                    val displayName = c.getString(nameCol)?.trim().orEmpty()
                    if (displayName.isEmpty() || displayName.startsWith(".")) continue

                    val mimeType = c.getString(mimeCol).orEmpty()
                    if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                        totalSubfolders++
                        if (depth == 0) directSubfolders++
                        if (visited.add(childDocId)) {
                            queue.addLast(childDocId to (depth + 1))
                        }
                    } else {
                        totalFiles++
                        if (depth == 0) directFiles++
                    }
                }
            }
        }

        return FolderCounts(
            directFiles = directFiles,
            totalFiles = totalFiles,
            directSubfolders = directSubfolders,
            totalSubfolders = totalSubfolders
        )
    }

    private fun countSubfolderContentsWithDocumentFile(
        directory: DocumentFile
    ): FolderCounts {
        var directFiles = 0
        var totalFiles = 0
        var directSubfolders = 0
        var totalSubfolders = 0

        fun visit(dir: DocumentFile, depth: Int) {
            for (child in dir.listFiles()) {
                val name = child.name?.trim().orEmpty()
                if (name.isEmpty() || name.startsWith(".")) continue
                if (child.isDirectory) {
                    totalSubfolders++
                    if (depth == 0) directSubfolders++
                    visit(child, depth + 1)
                } else {
                    totalFiles++
                    if (depth == 0) directFiles++
                }
            }
        }

        visit(directory, 0)
        return FolderCounts(
            directFiles = directFiles,
            totalFiles = totalFiles,
            directSubfolders = directSubfolders,
            totalSubfolders = totalSubfolders
        )
    }

    private fun moveDirectoryContentsToParent(
        sourceDir: DocumentFile,
        targetParent: DocumentFile
    ): AppResult<Unit, DomainError> {
        val sourceName = sourceDir.name?.trim().orEmpty()
        val deferredRenames = mutableListOf<Pair<DocumentFile, String>>()

        for (child in sourceDir.listFiles()) {
            val childName = child.name?.trim().orEmpty()
            if (childName.isEmpty()) continue

            val collidesWithSourceDir = child.isDirectory &&
                sourceName.isNotEmpty() &&
                childName.equals(sourceName, ignoreCase = true)
            val existingSibling = findChildCaseInsensitive(targetParent, childName)
            val hasConflict = existingSibling != null

            if (!hasConflict && !collidesWithSourceDir) {
                val movedUri = runCatching {
                    DocumentsContract.moveDocument(
                        context.contentResolver,
                        child.uri,
                        sourceDir.uri,
                        targetParent.uri
                    )
                }.getOrNull()
                if (movedUri != null) {
                    continue
                }
            }

            if (child.isDirectory) {
                val destinationDir = when {
                    collidesWithSourceDir -> {
                        val tempName = "__tunevault_move_${System.nanoTime()}"
                        val tempDir = targetParent.createDirectory(tempName)
                            ?: return AppResult.Failure(
                                DomainError.Storage("Não foi possível mover a subpasta \"$childName\" para a pasta pai.")
                            )
                        deferredRenames += tempDir to childName
                        tempDir
                    }
                    existingSibling != null && existingSibling.isDirectory -> existingSibling
                    existingSibling != null -> {
                        val uniqueName = resolveUniqueFileName(targetParent, childName)
                        targetParent.createDirectory(uniqueName)
                            ?: return AppResult.Failure(
                                DomainError.Storage("Não foi possível criar subpasta destino \"$uniqueName\".")
                            )
                    }
                    else -> {
                        targetParent.createDirectory(childName)
                            ?: return AppResult.Failure(
                                DomainError.Storage("Não foi possível criar subpasta destino \"$childName\".")
                            )
                    }
                }

                when (val mergeResult = moveDirectoryContentsToParent(child, destinationDir)) {
                    is AppResult.Success -> Unit
                    is AppResult.Failure -> return mergeResult
                }

                if (!deleteRecursively(child)) {
                    return AppResult.Failure(
                        DomainError.Storage("Não foi possível remover a subpasta vazia \"$childName\" após mover os arquivos.")
                    )
                }
            } else {
                val copied = copyDocumentFileToDirectory(child, targetParent)
                if (!copied) {
                    return AppResult.Failure(
                        DomainError.Storage("Não foi possível mover o arquivo \"$childName\" para a pasta pai.")
                    )
                }
                val deletedSource = runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, child.uri)
                }.getOrDefault(false) || runCatching { child.delete() }.getOrDefault(false)
                if (!deletedSource) {
                    return AppResult.Failure(
                        DomainError.Storage("Arquivo \"$childName\" copiado, mas não foi possível remover a origem.")
                    )
                }
            }
        }

        if (deferredRenames.isNotEmpty()) {
            // Best-effort note: callers delete sourceDir right after this method succeeds, so if
            // we rename temp folders here they might still collide with sourceDir. Delete sourceDir
            // only if empty before renaming deferred temp folders.
            if (sourceDir.listFiles().isEmpty()) {
                deleteRecursively(sourceDir)
                for ((tempDir, desiredName) in deferredRenames) {
                    val renamedByContract = runCatching {
                        DocumentsContract.renameDocument(context.contentResolver, tempDir.uri, desiredName) != null
                    }.getOrDefault(false)
                    if (!renamedByContract) {
                        runCatching { tempDir.renameTo(desiredName) }
                    }
                }
            }
        }

        return AppResult.Success(Unit)
    }

    private fun copyDocumentFileToDirectory(
        sourceFile: DocumentFile,
        targetParent: DocumentFile
    ): Boolean {
        val originalName = sourceFile.name?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val targetName = resolveUniqueFileName(targetParent, originalName)
        val mimeType = sourceFile.type?.takeIf { it.isNotBlank() }
            ?: SupportedMediaFormats.mimeTypeForFileName(originalName)

        val destDoc = targetParent.createFile(mimeType, targetName) ?: return false
        return try {
            val input = context.contentResolver.openInputStream(sourceFile.uri)
                ?: throw IOException("Null InputStream for ${sourceFile.uri}")
            val output = context.contentResolver.openOutputStream(destDoc.uri, "w")
                ?: throw IOException("Null OutputStream for ${destDoc.uri}")

            input.use { inp ->
                output.use { out ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE_BYTES)
                    while (true) {
                        val read = inp.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }
            true
        } catch (e: Throwable) {
            runCatching { destDoc.delete() }
            if (e is CancellationException) throw e
            false
        }
    }

    private fun resolveUniqueFileName(
        parentDir: DocumentFile,
        originalName: String
    ): String {
        if (findChildCaseInsensitive(parentDir, originalName) == null) {
            return originalName
        }
        val dotIndex = originalName.lastIndexOf('.')
        val stem = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName
        val ext = if (dotIndex > 0) originalName.substring(dotIndex) else ""

        var counter = 2
        while (counter < 10_000) {
            val candidate = "$stem ($counter)$ext"
            if (findChildCaseInsensitive(parentDir, candidate) == null) {
                return candidate
            }
            counter++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }

    private fun deleteRecursively(doc: DocumentFile): Boolean {
        if (!doc.exists()) return true
        val deletedDirect = runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, doc.uri)
        }.getOrDefault(false)
        if (deletedDirect) return true

        if (doc.isDirectory) {
            for (child in doc.listFiles()) {
                if (!deleteRecursively(child)) return false
            }
        }
        return runCatching { doc.delete() }.getOrDefault(false)
    }

    private data class FolderCounts(
        val directFiles: Int,
        val totalFiles: Int,
        val directSubfolders: Int,
        val totalSubfolders: Int
    )

    /**
     * Iterative BFS traversal using `DocumentsContract` child queries to minimize SAF IPC overhead.
     * Returns `false` only if the root query itself returned `null`, allowing a `DocumentFile` fallback.
     */
    private fun traverseWithDocumentsContract(
        rootUri: Uri,
        rootDocId: String,
        foldersOut: MutableSet<String>?,
        filesOut: MutableList<SafFileEntry>?
    ): Boolean {
        val queue = ArrayDeque<Pair<String, String>>()
        val visited = hashSetOf(rootDocId)
        queue.addLast(rootDocId to "")

        var isFirstQuery = true

        while (queue.isNotEmpty()) {
            val (parentDocId, currentRelativePath) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, parentDocId)

            val cursor = context.contentResolver.query(
                childrenUri,
                CHILD_PROJECTION,
                null,
                null,
                null
            )

            if (cursor == null) {
                if (isFirstQuery) return false
                continue
            }
            isFirstQuery = false

            cursor.use { c ->
                val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                if (idCol < 0 || nameCol < 0 || mimeCol < 0) {
                    return false
                }

                while (c.moveToNext()) {
                    val childDocId = c.getString(idCol) ?: continue
                    val displayName = c.getString(nameCol)?.trim().orEmpty()
                    if (displayName.isEmpty() || displayName.startsWith(".")) continue

                    val mimeType = c.getString(mimeCol).orEmpty()
                    if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val childPath = if (currentRelativePath.isEmpty()) {
                            displayName
                        } else {
                            "$currentRelativePath/$displayName"
                        }
                        val normalizedChildPath = SupportedMediaFormats.normalizeRelativePath(childPath)
                        foldersOut?.add(normalizedChildPath)
                        if (visited.add(childDocId)) {
                            queue.addLast(childDocId to normalizedChildPath)
                        }
                    } else if (filesOut != null) {
                        val mediaType = SupportedMediaFormats.mediaTypeForFileName(displayName)
                            ?: continue
                        val sizeBytes = if (sizeCol >= 0 && !c.isNull(sizeCol)) {
                            c.getLong(sizeCol).coerceAtLeast(0L)
                        } else {
                            0L
                        }
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(
                            rootUri,
                            childDocId
                        ).toString()
                        filesOut += SafFileEntry(
                            documentUri = childUri,
                            relativePath = currentRelativePath,
                            fileName = displayName,
                            fileSizeBytes = sizeBytes,
                            mediaType = mediaType
                        )
                    }
                }
            }
        }

        return true
    }

    private fun traverseWithDocumentFile(
        directory: DocumentFile,
        currentRelativePath: String,
        foldersOut: MutableSet<String>?,
        filesOut: MutableList<SafFileEntry>?
    ) {
        val children = directory.listFiles()
        for (child in children) {
            val name = child.name?.trim().orEmpty()
            if (name.isEmpty() || name.startsWith(".")) continue

            if (child.isDirectory) {
                val childPath = if (currentRelativePath.isEmpty()) {
                    name
                } else {
                    "$currentRelativePath/$name"
                }
                val normalizedChildPath = SupportedMediaFormats.normalizeRelativePath(childPath)
                foldersOut?.add(normalizedChildPath)
                traverseWithDocumentFile(child, normalizedChildPath, foldersOut, filesOut)
            } else if (filesOut != null && child.isFile) {
                val mediaType = SupportedMediaFormats.mediaTypeForFileName(name) ?: continue
                filesOut += SafFileEntry(
                    documentUri = child.uri.toString(),
                    relativePath = currentRelativePath,
                    fileName = name,
                    fileSizeBytes = child.length().coerceAtLeast(0L),
                    mediaType = mediaType
                )
            }
        }
    }

    private suspend inline fun <T> runStorageCall(
        operationName: String,
        crossinline block: () -> AppResult<T, DomainError>
    ): AppResult<T, DomainError> = withContext(dispatchers.io) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            AppResult.Failure(
                DomainError.PermissionDenied("Permission denied while trying to $operationName: ${e.message}")
            )
        } catch (e: FileNotFoundException) {
            AppResult.Failure(
                DomainError.NotFound("File or folder not found while trying to $operationName: ${e.message}")
            )
        } catch (e: IllegalArgumentException) {
            AppResult.Failure(
                DomainError.InvalidInput("Invalid argument while trying to $operationName: ${e.message}")
            )
        } catch (e: IOException) {
            AppResult.Failure(
                DomainError.Storage("I/O error while trying to $operationName", e)
            )
        } catch (e: RuntimeException) {
            AppResult.Failure(
                DomainError.Storage("Unexpected storage failure while trying to $operationName: ${e.message}", e)
            )
        }
    }

    companion object {
        private const val COPY_BUFFER_SIZE_BYTES: Int = 65_536
        private const val MIN_VALID_BITRATE_KBPS: Int = 16
        private const val MAX_VALID_BITRATE_KBPS: Int = 5_000
        private val COVERLESS_AUDIO_EXTENSIONS = setOf("opus", "ogg", "wav", "aac")

        private val CHILD_PROJECTION: Array<String> = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        /**
         * Detects OEM SAF provider double-extension mangling such as `"01 - Track.opus.ogg"`
         * when creating `"01 - Track.opus"` (ADR-07 Part B.4), without matching collision suffixes
         * like `"01 - Track (1).opus"`.
         */
        internal fun needsDuplicateExtensionRename(
            expectedFileName: String,
            createdFileName: String
        ): Boolean {
            val expected = expectedFileName.trim()
            val created = createdFileName.trim()
            if (expected.isEmpty() || created.isEmpty()) return false
            if (created.equals(expected, ignoreCase = true)) return false
            return created.startsWith("$expected.", ignoreCase = true)
        }

        /**
         * Resolves `(audioCodec, audioBitrateKbps)` from `MediaMetadataRetriever` output while
         * preventing video total bitrate (`METADATA_KEY_BITRATE` on `.mp4`) or embedded cover art
         * on `.m4a`/`.mp3` from being reported as audio bitrate (ADR-07 Part C.3).
         */
        internal fun resolveExtractedAudioQuality(
            fileName: String?,
            mimeType: String?,
            hasVideo: Boolean,
            retrieverBitrateKbps: Int?,
            durationMs: Long,
            fileSizeBytes: Long
        ): Pair<String?, Int?> {
            val ext = fileName?.let(SupportedMediaFormats::extractExtension)
            val isVideo = hasVideo ||
                mimeType?.startsWith("video/", ignoreCase = true) == true ||
                (fileName != null && SupportedMediaFormats.mediaTypeForFileName(fileName) == MediaType.VIDEO)

            if (isVideo) {
                val derivedVideoAudioCodec = when (ext) {
                    "mp4" -> "AAC"
                    "webm" -> "OPUS"
                    else -> null
                }
                return derivedVideoAudioCodec to null
            }

            val extCodec = AudioQualityClassifier.codecFromExtension(ext)
            val mimeCodec = mimeType
                ?.takeUnless { it.startsWith("video/", ignoreCase = true) }
                ?.let(AudioQualityClassifier::normalizeCodec)
            val audioCodec = if (mimeCodec == "HE-AAC") "HE-AAC" else extCodec ?: mimeCodec

            val safeRetrieverBitrate = retrieverBitrateKbps
                ?.takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            val fallbackMathBitrate = if (
                safeRetrieverBitrate == null &&
                ext in COVERLESS_AUDIO_EXTENSIONS &&
                durationMs >= 1_000L &&
                fileSizeBytes > 0L
            ) {
                ((fileSizeBytes * 8L) / durationMs)
                    .toInt()
                    .takeIf { it in MIN_VALID_BITRATE_KBPS..MAX_VALID_BITRATE_KBPS }
            } else {
                null
            }

            return audioCodec to (safeRetrieverBitrate ?: fallbackMathBitrate)
        }

        internal fun deriveDisplayNameFromTreeUri(treeUri: String): String {
            val decoded = Uri.decode(treeUri)
            val tail = decoded
                .substringAfterLast('/')
                .substringAfterLast(':')
                .trim()
            return tail.ifEmpty { "TuneVault" }
        }
    }
}
