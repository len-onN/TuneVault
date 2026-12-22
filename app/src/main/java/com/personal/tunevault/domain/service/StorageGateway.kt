package com.personal.tunevault.domain.service

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.LocalMediaMetadata
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.SafFileEntry
import com.personal.tunevault.domain.model.SubfolderInspection

/**
 * Gateway isolating Android SAF (`DocumentFile`, `ContentResolver`, `FileChannel`) operations (ADR-02).
 */
interface StorageGateway {
    suspend fun persistTreePermission(treeUri: String): AppResult<MonitoredRoot, DomainError>

    suspend fun listSubfolders(treeUri: String): AppResult<List<String>, DomainError>

    suspend fun createSubfolder(
        treeUri: String,
        relativePath: String
    ): AppResult<String, DomainError>

    suspend fun inspectSubfolder(
        treeUri: String,
        relativePath: String
    ): AppResult<SubfolderInspection, DomainError>

    suspend fun renameSubfolder(
        treeUri: String,
        oldRelativePath: String,
        newFolderName: String
    ): AppResult<String, DomainError>

    suspend fun deleteSubfolder(
        treeUri: String,
        relativePath: String,
        moveContentsToParent: Boolean
    ): AppResult<Unit, DomainError>

    suspend fun listSupportedFiles(treeUri: String): AppResult<List<SafFileEntry>, DomainError>

    suspend fun copyLocalFileToSaf(
        localFilePath: String,
        treeUri: String,
        relativePath: String,
        targetFileName: String,
        mimeType: String
    ): AppResult<SafFileEntry, DomainError>

    suspend fun copySafFileToLocal(
        documentUri: String,
        localDestPath: String
    ): AppResult<String, DomainError>

    suspend fun deleteDocument(documentUri: String): AppResult<Unit, DomainError>

    suspend fun computeFastContentHash(
        documentUri: String,
        fileSizeBytes: Long
    ): AppResult<String, DomainError>

    suspend fun extractLocalMetadata(documentUri: String): AppResult<LocalMediaMetadata, DomainError>
}
