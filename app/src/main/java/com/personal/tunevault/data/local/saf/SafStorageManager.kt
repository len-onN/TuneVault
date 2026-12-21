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
import com.personal.tunevault.domain.service.StorageGateway
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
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

        val actualFileName = createdDoc.name?.takeIf { it.isNotBlank() } ?: safeFileName
        val actualSize = createdDoc.length().takeIf { it > 0L } ?: localFile.length()
        val mediaType = SupportedMediaFormats.mediaTypeForFileName(actualFileName)
            ?: SupportedMediaFormats.mediaTypeForFileName(safeFileName)
            ?: if (resolvedMime.startsWith("video/", ignoreCase = true)) {
                MediaType.VIDEO
            } else {
                MediaType.AUDIO
            }

        AppResult.Success(
            SafFileEntry(
                documentUri = createdDoc.uri.toString(),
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

        val retriever = MediaMetadataRetriever()
        try {
            if (documentUri.contains("://")) {
                retriever.setDataSource(context, Uri.parse(documentUri))
            } else {
                val localFile = File(documentUri)
                if (!localFile.exists() || !localFile.isFile) {
                    return@runStorageCall AppResult.Failure(
                        DomainError.NotFound("Local media file does not exist: $documentUri")
                    )
                }
                retriever.setDataSource(documentUri)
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

            AppResult.Success(
                LocalMediaMetadata(
                    title = title,
                    artist = artist,
                    album = album,
                    trackNumber = trackNumber,
                    durationMs = durationMs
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

        private val CHILD_PROJECTION: Array<String> = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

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
