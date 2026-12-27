package com.personal.tunevault.presentation.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.core.designsystem.BannerTone
import com.personal.tunevault.core.designsystem.TuneVaultSpacing
import com.personal.tunevault.core.designsystem.TuneVaultStatusBanner
import com.personal.tunevault.domain.model.SubfolderInspection
import com.personal.tunevault.domain.util.FolderPathUtils

private const val GENERAL_FOLDER_LABEL = "Pasta Geral"

/**
 * Pure helpers for in-memory ("staged" / lazy) subfolder staging used during Download and
 * Slicing Studio export configuration before files are physically written via SAF (ADR-02 item 4).
 */
internal fun validateRelativeFolderPath(
    rawPath: String
): AppResult<String, DomainError.InvalidInput> {
    val trimmed = rawPath.replace('\\', '/').trim()
    val segments = trimmed.split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (segments.isEmpty()) {
        return AppResult.Failure(
            DomainError.InvalidInput("Informe um nome válido para a subpasta.")
        )
    }
    val validated = mutableListOf<String>()
    for (segment in segments) {
        when (val result = FolderPathUtils.validateSingleFolderName(segment)) {
            is AppResult.Success -> validated += result.data
            is AppResult.Failure -> return result
        }
    }
    return AppResult.Success(validated.joinToString(separator = "/"))
}

internal fun computeVirtualOnlyFolders(
    physicalFolders: Collection<String>,
    stagedFolders: Collection<String>
): Set<String> {
    val normalizedPhysical = physicalFolders
        .map(FolderPathUtils::normalizeRelativePath)
        .filter { it.isNotEmpty() }
        .toSet()
    return stagedFolders
        .map(FolderPathUtils::normalizeRelativePath)
        .filter { candidate ->
            candidate.isNotEmpty() && normalizedPhysical.none { physical ->
                physical.equals(candidate, ignoreCase = true)
            }
        }
        .toSet()
}

internal fun isVirtualOnlyFolder(
    path: String,
    physicalFolders: Collection<String>,
    stagedFolders: Collection<String>
): Boolean {
    val target = FolderPathUtils.normalizeRelativePath(path)
    if (target.isEmpty()) return false
    val existsPhysically = physicalFolders.any { physical ->
        physical.isNotBlank() && FolderPathUtils.isSameOrDescendant(physical, target)
    }
    if (existsPhysically) return false
    return stagedFolders.any { staged ->
        staged.isNotBlank() && FolderPathUtils.isSameOrDescendant(staged, target)
    }
}

internal fun hasSiblingFolderConflict(
    targetPath: String,
    newFolderName: String,
    allFolders: Collection<String>
): Boolean {
    val normalizedTarget = FolderPathUtils.normalizeRelativePath(targetPath)
    if (normalizedTarget.isEmpty()) return false
    val parent = FolderPathUtils.parentPathOf(normalizedTarget)
    val expectedNewPath = FolderPathUtils.joinPath(parent, newFolderName)
    return allFolders.any { candidate ->
        val norm = FolderPathUtils.normalizeRelativePath(candidate)
        if (norm.isEmpty()) return@any false
        if (FolderPathUtils.isSameOrDescendant(norm, normalizedTarget)) return@any false
        val parts = norm.split('/')
        var acc = ""
        for (part in parts) {
            acc = if (acc.isEmpty()) part else "$acc/$part"
            if (acc.equals(expectedNewPath, ignoreCase = true)) return@any true
        }
        false
    }
}

internal fun inspectVirtualSubfolder(
    targetPath: String,
    stagedFolders: Collection<String>
): SubfolderInspection {
    val normalizedTarget = FolderPathUtils.normalizeRelativePath(targetPath)
    val allDescendants = linkedSetOf<String>()
    val directChildren = linkedSetOf<String>()

    for (raw in stagedFolders) {
        val normalized = FolderPathUtils.normalizeRelativePath(raw)
        if (normalized.isEmpty()) continue
        if (!FolderPathUtils.isSameOrDescendant(normalized, normalizedTarget)) continue
        if (normalized.equals(normalizedTarget, ignoreCase = true)) continue

        val suffix = normalized.substring(normalizedTarget.length + 1)
        val parts = suffix.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) continue
        directChildren += parts.first().lowercase()
        var acc = normalizedTarget
        for (part in parts) {
            acc = "$acc/$part"
            allDescendants += acc.lowercase()
        }
    }

    return SubfolderInspection(
        relativePath = normalizedTarget,
        directFileCount = 0,
        totalFileCount = 0,
        directSubfolderCount = directChildren.size,
        totalSubfolderCount = allDescendants.size
    )
}

internal fun rewriteVirtualFolderSet(
    folders: Set<String>,
    oldPath: String,
    newPath: String
): Set<String> = folders.map { folder ->
    FolderPathUtils.rewritePathPrefix(folder, oldPath, newPath) ?: folder
}.filter { it.isNotEmpty() }.toSet()

internal fun deleteVirtualFolderSet(
    folders: Set<String>,
    targetPath: String,
    moveContentsToParent: Boolean
): Set<String> {
    val parentPath = FolderPathUtils.parentPathOf(targetPath)
    return folders.mapNotNull { folder ->
        when {
            !FolderPathUtils.isSameOrDescendant(folder, targetPath) -> folder
            moveContentsToParent -> FolderPathUtils.rewritePathPrefix(folder, targetPath, parentPath)
                ?.takeIf { it.isNotEmpty() }
            else -> null
        }
    }.toSet()
}

/**
 * Tracks the two-step delete inspection/confirmation flow for a SAF subfolder (RN-D02).
 */
sealed interface FolderDeletePromptState {
    data object Idle : FolderDeletePromptState
    data class Inspecting(val relativePath: String) : FolderDeletePromptState
    data class Ready(
        val inspection: SubfolderInspection,
        val isDeleting: Boolean = false
    ) : FolderDeletePromptState
}

/**
 * Shared UI state for create/rename/delete folder operations across Download, Studio, and Library.
 */
data class FolderManagementUiState(
    val isCreatingFolder: Boolean = false,
    val isRenamingFolder: Boolean = false,
    val isDeletingFolder: Boolean = false,
    val deletePrompt: FolderDeletePromptState = FolderDeletePromptState.Idle,
    val errorMessage: String? = null
) {
    val isBusy: Boolean
        get() = isCreatingFolder ||
            isRenamingFolder ||
            isDeletingFolder ||
            deletePrompt is FolderDeletePromptState.Inspecting ||
            (deletePrompt is FolderDeletePromptState.Ready && deletePrompt.isDeleting)
}

/**
 * Formats a normalized relative folder path into a human-friendly breadcrumb trail.
 */
fun formatFolderBreadcrumb(relativePath: String): String {
    val normalized = FolderPathUtils.normalizeRelativePath(relativePath)
    return if (normalized.isEmpty()) {
        GENERAL_FOLDER_LABEL
    } else {
        "$GENERAL_FOLDER_LABEL › ${normalized.replace("/", " › ")}"
    }
}

/**
 * Clickable breadcrumb strip (`Pasta Geral › Banda › Álbum`).
 */
@Composable
fun FolderBreadcrumbBar(
    currentPath: String,
    onNavigateTo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val normalized = FolderPathUtils.normalizeRelativePath(currentPath)
    val segments = remember(normalized) {
        if (normalized.isEmpty()) emptyList() else normalized.split('/')
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isRootSelected = segments.isEmpty()
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (isRootSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
            },
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = !isRootSelected) { onNavigateTo("") }
        ) {
            Text(
                text = GENERAL_FOLDER_LABEL,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (isRootSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (isRootSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        var accumulated = ""
        segments.forEachIndexed { index, segment ->
            accumulated = if (accumulated.isEmpty()) segment else "$accumulated/$segment"
            val targetPath = accumulated
            val isLast = index == segments.lastIndex

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .size(18.dp)
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isLast) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !isLast) { onNavigateTo(targetPath) }
            ) {
                Text(
                    text = segment,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isLast) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * Compact selector field opening [FolderBrowserDialog], with an optional 1-tap
 * `✨ Sugerir: Artista / Álbum` chip (RN-A03).
 */
@Composable
fun FolderSelectionField(
    selectedRelativePath: String,
    label: String = "Pasta de destino",
    enabled: Boolean = true,
    suggestedPath: String? = null,
    isApplyingSuggestion: Boolean = false,
    onOpenBrowser: () -> Unit,
    onApplySuggestedPath: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val normalizedSelected = FolderPathUtils.normalizeRelativePath(selectedRelativePath)
    val normalizedSuggestion = suggestedPath
        ?.let(FolderPathUtils::normalizeRelativePath)
        ?.takeIf { it.isNotEmpty() && !it.equals(normalizedSelected, ignoreCase = true) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 1.dp,
            border = androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 0.7f else 0.35f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onOpenBrowser)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TuneVaultSpacing.Medium, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatFolderBreadcrumb(normalizedSelected),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Abrir navegador de pastas",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (normalizedSuggestion != null && onApplySuggestedPath != null) {
            AssistChip(
                onClick = { onApplySuggestedPath(normalizedSuggestion) },
                enabled = enabled && !isApplyingSuggestion,
                leadingIcon = {
                    if (isApplyingSuggestion) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                },
                label = {
                    Text(
                        text = "Sugerir: ${normalizedSuggestion.replace("/", " / ")}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

private data class DirectChildFolder(
    val fullPath: String,
    val name: String,
    val childSubfolderCount: Int
)

private fun computeDirectChildren(
    allFolders: List<String>,
    parentPath: String
): List<DirectChildFolder> {
    val normalizedParent = FolderPathUtils.normalizeRelativePath(parentPath)
    val allNormalized = linkedSetOf<String>()

    allFolders.forEach { raw ->
        val norm = FolderPathUtils.normalizeRelativePath(raw)
        if (norm.isEmpty()) return@forEach
        val parts = norm.split('/')
        var acc = ""
        for (part in parts) {
            acc = if (acc.isEmpty()) part else "$acc/$part"
            allNormalized += acc
        }
    }

    val directChildren = linkedMapOf<String, String>()
    for (path in allNormalized) {
        val candidateParent = FolderPathUtils.parentPathOf(path)
        if (candidateParent.equals(normalizedParent, ignoreCase = true)) {
            directChildren[path] = FolderPathUtils.leafNameOf(path)
        }
    }

    return directChildren.entries
        .map { (fullPath, name) ->
            val prefix = "$fullPath/"
            val nestedCount = allNormalized.count { candidate ->
                candidate.startsWith(prefix, ignoreCase = true)
            }
            DirectChildFolder(
                fullPath = fullPath,
                name = name,
                childSubfolderCount = nestedCount
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

/**
 * Reusable hierarchical folder browser dialog with breadcrumbs, `[+ Nova Pasta aqui]`, optional
 * `✨ Sugerir: Artista / Álbum` chip, `[✓ Selecionar esta pasta]`, and per-folder `⋮` menu
 * (`+ Criar subpasta aqui`, `Renomear`, `Excluir`) (RN-A03, RN-D02).
 */
@Composable
fun FolderBrowserDialog(
    initialSelectedPath: String,
    availableFolders: List<String>,
    managementState: FolderManagementUiState,
    stagedFolders: Set<String> = emptySet(),
    suggestedPath: String? = null,
    canManageFolders: Boolean = true,
    onCreateSubfolder: (fullRelativePath: String) -> Unit,
    onRenameFolder: (oldRelativePath: String, newFolderName: String) -> Unit,
    onRequestDeleteFolder: (relativePath: String) -> Unit,
    onConfirmDeleteFolder: (relativePath: String, moveContentsToParent: Boolean) -> Unit,
    onDismissDeleteFolderPrompt: () -> Unit,
    onClearError: () -> Unit,
    onApplySuggestedPath: ((String) -> Unit)? = null,
    onConfirmSelection: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var currentPath by remember {
        mutableStateOf(FolderPathUtils.normalizeRelativePath(initialSelectedPath))
    }
    var createParentPath by remember { mutableStateOf<String?>(null) }
    var renameTargetPath by remember { mutableStateOf<String?>(null) }
    val physicalFolders = remember(availableFolders, stagedFolders) {
        val stagedNormalized = stagedFolders.map(FolderPathUtils::normalizeRelativePath).toSet()
        availableFolders.filterNot { candidate ->
            val norm = FolderPathUtils.normalizeRelativePath(candidate)
            norm.isNotEmpty() && stagedNormalized.any { it.equals(norm, ignoreCase = true) }
        }
    }

    // Keep currentPath valid if the currently opened folder was externally renamed or deleted.
    LaunchedEffect(initialSelectedPath) {
        val normalizedInitial = FolderPathUtils.normalizeRelativePath(initialSelectedPath)
        if (currentPath.isNotEmpty() && availableFolders.none {
                FolderPathUtils.isSameOrDescendant(it, currentPath)
            }
        ) {
            currentPath = normalizedInitial
        }
    }

    val directChildren = remember(availableFolders, currentPath) {
        computeDirectChildren(availableFolders, currentPath)
    }

    val normalizedSuggestion = suggestedPath
        ?.let(FolderPathUtils::normalizeRelativePath)
        ?.takeIf { it.isNotEmpty() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TuneVaultSpacing.Large),
                verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Escolher Pasta",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                    }
                }

                if (managementState.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                FolderBreadcrumbBar(
                    currentPath = currentPath,
                    onNavigateTo = { currentPath = it }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { createParentPath = currentPath },
                        enabled = canManageFolders && !managementState.isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Nova Pasta aqui")
                    }

                    if (normalizedSuggestion != null && onApplySuggestedPath != null) {
                        AssistChip(
                            onClick = {
                                onApplySuggestedPath(normalizedSuggestion)
                                currentPath = normalizedSuggestion
                            },
                            enabled = canManageFolders && !managementState.isBusy,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "Sugerir: ${normalizedSuggestion.replace("/", " / ")}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                managementState.errorMessage?.let { err ->
                    TuneVaultStatusBanner(
                        message = err,
                        tone = BannerTone.ERROR,
                        onDismiss = onClearError
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                if (directChildren.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = TuneVaultSpacing.Large),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.ExtraSmall)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Nenhuma subpasta neste nível",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Toque em \"Nova Pasta aqui\" para criar ou confirme esta pasta abaixo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(directChildren, key = { it.fullPath }) { child ->
                            val isVirtual = isVirtualOnlyFolder(
                                path = child.fullPath,
                                physicalFolders = physicalFolders,
                                stagedFolders = stagedFolders
                            )
                            FolderBrowserChildRow(
                                folder = child,
                                isVirtual = isVirtual,
                                canManage = canManageFolders && !managementState.isBusy,
                                onOpen = { currentPath = child.fullPath },
                                onCreateSubfolderHere = { createParentPath = child.fullPath },
                                onRename = { renameTargetPath = child.fullPath },
                                onDelete = { onRequestDeleteFolder(child.fullPath) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.38f)
                    ) {
                        Text("Cancelar")
                    }
                    Button(
                        onClick = { onConfirmSelection(currentPath) },
                        enabled = !managementState.isBusy,
                        modifier = Modifier.weight(0.62f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Selecionar esta pasta",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    createParentPath?.let { parentPath ->
        CreateSubfolderInParentDialog(
            parentPath = parentPath,
            onDismiss = { createParentPath = null },
            onConfirm = { fullPath ->
                createParentPath = null
                onCreateSubfolder(fullPath)
                currentPath = fullPath
            }
        )
    }

    renameTargetPath?.let { targetPath ->
        RenameFolderDialog(
            currentRelativePath = targetPath,
            onDismiss = { renameTargetPath = null },
            onConfirm = { newName ->
                val parent = FolderPathUtils.parentPathOf(targetPath)
                val expectedNewPath = FolderPathUtils.joinPath(parent, newName)
                renameTargetPath = null
                onRenameFolder(targetPath, newName)
                if (FolderPathUtils.isSameOrDescendant(currentPath, targetPath)) {
                    currentPath = FolderPathUtils.rewritePathPrefix(currentPath, targetPath, expectedNewPath)
                        ?: expectedNewPath
                }
            }
        )
    }

    if (managementState.deletePrompt != FolderDeletePromptState.Idle) {
        val deletingPath = when (val prompt = managementState.deletePrompt) {
            is FolderDeletePromptState.Inspecting -> prompt.relativePath
            is FolderDeletePromptState.Ready -> prompt.inspection.relativePath
            FolderDeletePromptState.Idle -> ""
        }
        DeleteFolderDialog(
            promptState = managementState.deletePrompt,
            onDismiss = onDismissDeleteFolderPrompt,
            onConfirmDelete = { moveToParent ->
                onConfirmDeleteFolder(deletingPath, moveToParent)
                if (deletingPath.isNotEmpty() && FolderPathUtils.isSameOrDescendant(currentPath, deletingPath)) {
                    currentPath = FolderPathUtils.parentPathOf(deletingPath)
                }
            }
        )
    }
}

@Composable
private fun FolderBrowserChildRow(
    folder: DirectChildFolder,
    isVirtual: Boolean,
    canManage: Boolean,
    onOpen: () -> Unit,
    onCreateSubfolderHere: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = TuneVaultSpacing.Medium, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)
        ) {
            Icon(
                imageVector = if (folder.childSubfolderCount > 0) {
                    Icons.Outlined.FolderOpen
                } else {
                    Icons.Outlined.Folder
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildList {
                    if (folder.childSubfolderCount > 0) {
                        add(
                            if (folder.childSubfolderCount == 1) {
                                "1 subpasta"
                            } else {
                                "${folder.childSubfolderCount} subpastas"
                            }
                        )
                    }
                    if (isVirtual) {
                        add("Criada ao salvar")
                    }
                }.joinToString(" • ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isVirtual) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = canManage
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Opções da pasta ${folder.name}"
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Criar subpasta aqui") },
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCreateSubfolderHere()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Renomear") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Excluir",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Reusable dialog to create a subfolder directly inside [parentPath] (supports nested `Band/Album`).
 */
@Composable
fun CreateSubfolderInParentDialog(
    parentPath: String,
    onDismiss: () -> Unit,
    onConfirm: (fullRelativePath: String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val normalizedParent = FolderPathUtils.normalizeRelativePath(parentPath)
    val joinedPreview = remember(normalizedParent, input) {
        FolderPathUtils.joinPath(normalizedParent, input)
    }
    val hasValidInput = FolderPathUtils.normalizeRelativePath(input).isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
        title = { Text("Nova Subpasta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                Text(
                    text = "Criar em: ${formatFolderBreadcrumb(normalizedParent)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Digite o nome da pasta (também aceita subníveis como Banda/Álbum).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Nome da pasta") },
                    placeholder = {
                        Text(if (normalizedParent.isEmpty()) "Ex: Ambient/Open Session" else "Ex: Open Session")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasValidInput) {
                    Text(
                        text = "Destino: ${formatFolderBreadcrumb(joinedPreview)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(joinedPreview) },
                enabled = hasValidInput
            ) {
                Text("Criar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Reusable dialog to rename an existing SAF subfolder with live validation against illegal chars.
 */
@Composable
fun RenameFolderDialog(
    currentRelativePath: String,
    onDismiss: () -> Unit,
    onConfirm: (newFolderName: String) -> Unit
) {
    val currentLeaf = remember(currentRelativePath) {
        FolderPathUtils.leafNameOf(currentRelativePath)
    }
    var newName by remember(currentRelativePath) { mutableStateOf(currentLeaf) }

    val validationError = remember(newName, currentLeaf) {
        when (val result = FolderPathUtils.validateSingleFolderName(newName)) {
            is AppResult.Failure -> result.error.message
            is AppResult.Success -> if (result.data == currentLeaf) {
                "Informe um nome diferente do atual."
            } else {
                null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        title = { Text("Renomear Pasta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                Text(
                    text = formatFolderBreadcrumb(currentRelativePath),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Novo nome") },
                    singleLine = true,
                    isError = newName != currentLeaf && validationError != null,
                    supportingText = if (newName != currentLeaf && validationError != null) {
                        { Text(validationError) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Playlists e capítulos serão preservados automaticamente via Auto-Healing.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(newName.trim()) },
                enabled = validationError == null
            ) {
                Text("Renomear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Reusable safe delete confirmation dialog handling empty vs. non-empty subfolders (RN-D02).
 */
@Composable
fun DeleteFolderDialog(
    promptState: FolderDeletePromptState,
    onDismiss: () -> Unit,
    onConfirmDelete: (moveContentsToParent: Boolean) -> Unit
) {
    when (promptState) {
        FolderDeletePromptState.Idle -> Unit

        is FolderDeletePromptState.Inspecting -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                title = { Text("Verificando pasta...") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Medium)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Contando arquivos e subpastas em \"${FolderPathUtils.leafNameOf(promptState.relativePath)}\"...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                }
            )
        }

        is FolderDeletePromptState.Ready -> {
            val inspection = promptState.inspection
            val folderName = FolderPathUtils.leafNameOf(inspection.relativePath)
            val parentLabel = formatFolderBreadcrumb(FolderPathUtils.parentPathOf(inspection.relativePath))

            if (inspection.isEmpty) {
                AlertDialog(
                    onDismissRequest = { if (!promptState.isDeleting) onDismiss() },
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = { Text("Excluir pasta vazia?") },
                    text = {
                        Text(
                            text = "A pasta \"$folderName\" está vazia e será removida do armazenamento.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = { onConfirmDelete(false) },
                            enabled = !promptState.isDeleting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            if (promptState.isDeleting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onError
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("Excluir")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !promptState.isDeleting
                        ) {
                            Text("Cancelar")
                        }
                    }
                )
            } else {
                val filesText = if (inspection.totalFileCount == 1) {
                    "1 arquivo"
                } else {
                    "${inspection.totalFileCount} arquivos"
                }
                val subfoldersText = if (inspection.totalSubfolderCount == 1) {
                    "1 subpasta"
                } else {
                    "${inspection.totalSubfolderCount} subpastas"
                }
                val contentsSummary = buildList {
                    if (inspection.totalFileCount > 0) add(filesText)
                    if (inspection.totalSubfolderCount > 0) add(subfoldersText)
                }.joinToString(" e ")

                AlertDialog(
                    onDismissRequest = { if (!promptState.isDeleting) onDismiss() },
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = { Text("Pasta não está vazia") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(TuneVaultSpacing.Small)) {
                            Text(
                                text = "A pasta \"$folderName\" contém $contentsSummary.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                            )
                            Text(
                                text = "Escolha se deseja mover o conteúdo para \"$parentLabel\" (preservando mídias, playlists e capítulos) ou excluir tudo permanentemente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (promptState.isDeleting) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(Modifier.height(4.dp))
                            FilledTonalButton(
                                onClick = { onConfirmDelete(true) },
                                enabled = !promptState.isDeleting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(TuneVaultSpacing.Small))
                                Text("Mover conteúdo para a pasta pai e excluir pasta")
                            }
                            Button(
                                onClick = { onConfirmDelete(false) },
                                enabled = !promptState.isDeleting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(TuneVaultSpacing.Small))
                                Text("Excluir pasta e todo o conteúdo")
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !promptState.isDeleting
                        ) {
                            Text("Cancelar")
                        }
                    }
                )
            }
        }
    }
}
