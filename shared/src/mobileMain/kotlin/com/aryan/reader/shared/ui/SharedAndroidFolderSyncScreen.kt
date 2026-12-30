/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.aryan.reader.shared.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aryan.reader.shared.FileType
import com.aryan.reader.shared.CloudFolderSyncSelection
import com.aryan.reader.shared.SyncedFolder

data class SharedAndroidFolderStats(
    val totalBooks: Int = 0,
    val countsByType: Map<FileType, Int> = emptyMap(),
)

data class SharedAndroidFolderSyncStrings(
    val addFolder: String,
    val addDescription: String,
    val scanning: String,
    val scanAll: String,
    val syncMetadata: String,
    val emptyTitle: String,
    val emptyMessage: String,
    val selectFolder: String,
    val localSyncDisabled: String,
    val optionsDescription: String,
    val editFilters: String,
    val disableLocalSync: String,
    val enableLocalSync: String,
    val removeFolder: String,
    val lastSync: String,
    val never: String,
    val booksCount: String,
    val filterCount: (FileType, Int) -> String,
    val filterFileTypes: String,
    val filterFileTypesDescription: String,
    val save: String,
    val cancel: String,
    val disableDialogTitle: String,
    val disableDialogDescription: String,
    val disableRemoveData: String,
    val disableKeepData: String,
    val cloudSettings: String = "Cloud settings",
    val cloudSyncOn: String = "Cloud backup on",
    val cloudSyncOff: String = "Cloud sync off",
    val cloudDeviceOnly: String = "Device only",
    val cloudDownloaded: String = "Downloaded from Drive",
    val cloudAvailable: String = "Available in Drive",
    val cloudChooseAction: String = "Choose download option",
)

/** Exact Android folder-sync screen; storage/scanning/date formatting remain platform adapters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedAndroidFolderSyncScreen(
    folders: List<SyncedFolder>,
    statsByFolderUri: Map<String, SharedAndroidFolderStats>,
    syncableFileTypes: List<FileType>,
    isLoading: Boolean,
    strings: SharedAndroidFolderSyncStrings,
    onAddFolder: () -> Unit,
    onRemoveFolder: (SyncedFolder) -> Unit,
    onLocalSyncChange: (SyncedFolder, enabled: Boolean, removeSyncData: Boolean) -> Unit,
    onFileTypesChange: (SyncedFolder, Set<FileType>) -> Unit,
    onScanAll: () -> Unit,
    onSyncMetadata: () -> Unit,
    formatLastScan: (Long) -> String,
    syncIcon: @Composable () -> Unit,
    cloudFolderSelection: CloudFolderSyncSelection? = null,
    cloudSyncEnabled: Boolean = false,
    isProUser: Boolean = false,
    onCloudFolderSettingsClick: (() -> Unit)? = null,
    onOpenIncomingCloudFolder: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Picture at the start of a folder card; the default is the letter tile. */
    folderPreview: @Composable (SyncedFolder) -> Unit = { SharedSiteTile(it.name) },
) {
    var editingFolder by remember { mutableStateOf<SyncedFolder?>(null) }
    var disablingFolder by remember { mutableStateOf<SyncedFolder?>(null) }
    val hasEnabledFolders = folders.any { it.localSyncEnabled && !it.isCloudPlaceholder }
    val canAddFolder = folders.count { !it.isAppManaged && !it.isCloudPlaceholder } < 10
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") {
                SharedEntrance(0) {
                    SharedFolderHero(
                        hasFolders = folders.isNotEmpty(),
                        bookCount = folders.sumOf { statsByFolderUri[it.uriString]?.totalBooks ?: 0 },
                        canAddFolder = canAddFolder,
                        isLoading = isLoading,
                        hasEnabledFolders = hasEnabledFolders,
                        strings = strings,
                        onAddFolder = onAddFolder,
                        onScanAll = onScanAll,
                        onSyncMetadata = onSyncMetadata,
                        syncIcon = syncIcon,
                        onCloudSettings = onCloudFolderSettingsClick.takeIf { isProUser },
                    )
                }
            }
            if (folders.isEmpty()) {
                item(key = "empty") {
                    SharedEntrance(1) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(strings.emptyTitle, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            Text(
                                strings.emptyMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            } else {
                item(key = "title") {
                    SharedListTitle(readerString("folders_saved", "Your folders (%1\$d)", folders.size))
                }
            }
            itemsIndexed(folders, key = { _, it -> it.uriString }) { index, folder ->
                Box(Modifier.animateItem()) {
                    SharedEntrance(index + 1) {
                        SharedAndroidFolderCard(
                            folder = folder,
                            stats = statsByFolderUri[folder.uriString] ?: SharedAndroidFolderStats(),
                            preview = folderPreview,
                            strings = strings,
                            lastScanText = if (folder.lastScanTime == 0L) strings.never else formatLastScan(folder.lastScanTime),
                            cloudStatus = cloudFolderStatus(
                                folder = folder,
                                selection = cloudFolderSelection,
                                cloudSyncEnabled = cloudSyncEnabled,
                                isProUser = isProUser,
                                strings = strings,
                            ),
                            onRemove = { onRemoveFolder(folder) },
                            onToggle = { if (folder.localSyncEnabled) disablingFolder = folder else onLocalSyncChange(folder, true, false) },
                            onEdit = { editingFolder = folder },
                            onOpenCloudSettings = onCloudFolderSettingsClick,
                            onOpenIncomingCloudFolder = onOpenIncomingCloudFolder,
                        )
                    }
                }
            }
        }
    }
    editingFolder?.let { folder ->
        SharedAndroidFolderFiltersDialog(
            initialTypes = folder.allowedFileTypes,
            availableTypes = syncableFileTypes,
            strings = strings,
            onConfirm = { onFileTypesChange(folder, it); editingFolder = null },
            onDismiss = { editingFolder = null },
        )
    }
    disablingFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { disablingFolder = null },
            title = { Text(strings.disableDialogTitle) },
            text = { Text(strings.disableDialogDescription) },
            confirmButton = {
                TextButton(onClick = { onLocalSyncChange(folder, false, true); disablingFolder = null }) {
                    Text(strings.disableRemoveData)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { disablingFolder = null }) { Text(strings.cancel) }
                    TextButton(onClick = { onLocalSyncChange(folder, false, false); disablingFolder = null }) {
                        Text(strings.disableKeepData)
                    }
                }
            },
        )
    }
}

/** Top of the folder area, like the "From web browser" page: orb, main action, then the actions for all folders. */
@Composable
private fun SharedFolderHero(
    hasFolders: Boolean,
    bookCount: Int,
    canAddFolder: Boolean,
    isLoading: Boolean,
    hasEnabledFolders: Boolean,
    strings: SharedAndroidFolderSyncStrings,
    onAddFolder: () -> Unit,
    onScanAll: () -> Unit,
    onSyncMetadata: () -> Unit,
    syncIcon: @Composable () -> Unit,
    onCloudSettings: (() -> Unit)?,
) {
    val shownBooks by animateIntAsState(bookCount, tween(900), label = "folderBooks")
    SharedHeroCard {
        SharedFloatingOrb(Icons.Default.FolderOpen)
        if (hasFolders) {
            Text("${strings.booksCount}: $shownBooks", style = MaterialTheme.typography.titleMedium)
        }
        AnimatedVisibility(isLoading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        }
        if (canAddFolder) {
            Button(onClick = onAddFolder, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, strings.addDescription, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.addFolder, maxLines = 1)
            }
        }
        if (hasFolders) {
            FilledTonalButton(onClick = onScanAll, enabled = !isLoading && hasEnabledFolders, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isLoading) strings.scanning else strings.scanAll, maxLines = 1)
            }
            FilledTonalButton(onClick = onSyncMetadata, enabled = !isLoading && hasEnabledFolders, modifier = Modifier.fillMaxWidth()) {
                syncIcon()
                Spacer(Modifier.width(8.dp))
                Text(strings.syncMetadata, maxLines = 1)
            }
        }
        if (onCloudSettings != null) {
            TextButton(onClick = onCloudSettings) {
                Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.cloudSettings)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedAndroidFolderCard(
    folder: SyncedFolder,
    stats: SharedAndroidFolderStats,
    preview: @Composable (SyncedFolder) -> Unit,
    strings: SharedAndroidFolderSyncStrings,
    lastScanText: String,
    cloudStatus: String?,
    onRemove: () -> Unit,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onOpenCloudSettings: (() -> Unit)?,
    onOpenIncomingCloudFolder: ((String) -> Unit)?,
) {
    var showMenu by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    preview(folder)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (folder.isCloudPlaceholder) {
                            Text(
                                readerString("folder_cloud_choose_place", "Choose where to keep this folder"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (!folder.localSyncEnabled) {
                            Text(strings.localSyncDisabled, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                        cloudStatus?.let { status ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Default.Cloud,
                                    contentDescription = status,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                if (!folder.isAppManaged && !folder.isCloudPlaceholder) {
                    Box {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Default.MoreVert, strings.optionsDescription) }
                        SharedDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { Text(strings.editFilters) }, onClick = { showMenu = false; onEdit() })
                            DropdownMenuItem(
                                text = { Text(if (folder.localSyncEnabled) strings.disableLocalSync else strings.enableLocalSync) },
                                onClick = { showMenu = false; onToggle() },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.removeFolder) },
                                onClick = { showMenu = false; onRemove() },
                                colors = MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error),
                            )
                        }
                    }
                }
            }
            if (folder.isCloudPlaceholder) {
                Spacer(Modifier.height(8.dp))
                Text(
                    readerString("folder_cloud_in_drive_hint", "This folder is in Drive. Choose Keep in Vellum to add its books here."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val rootId = folder.cloudRootId?.trim().orEmpty()
                val openIncomingCloudFolder = onOpenIncomingCloudFolder
                val openCloudSettings = onOpenCloudSettings
                if (rootId.isNotBlank() && openIncomingCloudFolder != null) {
                    TextButton(onClick = { openIncomingCloudFolder(rootId) }) {
                        Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.cloudChooseAction)
                    }
                } else if (openCloudSettings != null) {
                    TextButton(onClick = openCloudSettings) {
                        Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.cloudSettings)
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Schedule, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${strings.lastSync}: $lastScanText · ${strings.booksCount}: ${stats.totalBooks}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (stats.countsByType.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        stats.countsByType.forEach { (type, count) ->
                            AssistChip(onClick = {}, label = { Text(strings.filterCount(type, count)) }, shape = CircleShape)
                        }
                    }
                }
            }
        }
    }
}

private fun cloudFolderStatus(
    folder: SyncedFolder,
    selection: CloudFolderSyncSelection?,
    cloudSyncEnabled: Boolean,
    isProUser: Boolean,
    strings: SharedAndroidFolderSyncStrings,
): String? {
    if (!isProUser || selection == null) return null
    if (folder.isCloudPlaceholder) return strings.cloudAvailable
    if (folder.isAppManaged) return strings.cloudDownloaded
    if (!cloudSyncEnabled) return strings.cloudSyncOff
    val rootId = folder.cloudRootId?.trim().orEmpty()
    return if (rootId.isNotBlank() && selection.includes(rootId)) {
        strings.cloudSyncOn
    } else {
        strings.cloudDeviceOnly
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedAndroidFolderFiltersDialog(
    initialTypes: Set<FileType>,
    availableTypes: List<FileType>,
    strings: SharedAndroidFolderSyncStrings,
    onConfirm: (Set<FileType>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTypes by remember { mutableStateOf(initialTypes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(strings.filterFileTypes, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(strings.filterFileTypesDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(Modifier.padding(bottom = 16.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableTypes.forEach { type ->
                        val selected = type in selectedTypes
                        FilterChip(
                            selected = selected,
                            onClick = { selectedTypes = if (selected) selectedTypes - type else selectedTypes + type },
                            label = { Text(type.name, style = MaterialTheme.typography.labelLarge) },
                            leadingIcon = if (selected) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                            shape = MaterialTheme.shapes.medium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedTypes) }, enabled = selectedTypes.isNotEmpty(), shape = MaterialTheme.shapes.medium) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } },
    )
}
