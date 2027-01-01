package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File
import java.util.zip.Deflater

@Composable
fun CreateEntryDialog(
    onDismiss: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFile: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var isFolder by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isFolder,
                        onClick = { isFolder = true },
                        label = { Text("Folder") },
                        leadingIcon = { Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = !isFolder,
                        onClick = { isFolder = false },
                        label = { Text("File") },
                        leadingIcon = { Icon(Icons.Rounded.Description, null, Modifier.size(16.dp)) }
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (isFolder) "Folder name" else "File name (e.g. notes.txt)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        if (isFolder) onCreateFolder(trimmed) else onCreateFile(trimmed)
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank()
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun RenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("New name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name.trim())
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank() && name.trim() != currentName
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun PathJumpDialog(
    currentPath: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var path by remember { mutableStateOf(currentPath) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to path") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                singleLine = true,
                label = { Text("Folder path") },
                modifier = Modifier.fillMaxWidth().testTag("path_jump_input").semantics {
                    contentDescription = "Folder path input"
                }
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (path.isNotBlank()) {
                        onApply(path.trim())
                        onDismiss()
                    }
                },
                enabled = path.isNotBlank(),
                modifier = Modifier.testTag("path_jump_apply")
            ) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ArchiveEntryMoveDialog(
    entry: FileEntry,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val currentPath = entry.archiveEntryPath.orEmpty()
    var path by remember { mutableStateOf(currentPath) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename / move archive entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Use a full internal path. Folder entries end with '/'. Editing an APK invalidates its signature.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    singleLine = true,
                    label = { Text("New internal path") },
                    modifier = Modifier.fillMaxWidth().testTag("archive_entry_path_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (path.isNotBlank()) {
                        onConfirm(path.trim())
                        onDismiss()
                    }
                },
                enabled = path.isNotBlank() && path.trim() != currentPath,
                modifier = Modifier.testTag("archive_entry_move_apply")
            ) { Text("Move") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ArchiveEntryDeleteDialog(
    entry: FileEntry,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete from archive?") },
        text = { Text("This permanently removes ${entry.name} from the ZIP/APK/JAR. The archive is rewritten atomically.") },
        confirmButton = {
            Button(
                onClick = { onConfirm(); onDismiss() },
                modifier = Modifier.testTag("archive_entry_delete_apply")
            ) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun BatchRenameDialog(
    entries: List<FileEntry>,
    onDismiss: () -> Unit,
    onApply: (List<Pair<String, String>>) -> Unit
) {
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var appendIndex by remember { mutableStateOf(false) }
    var caseMode by remember { mutableIntStateOf(0) } // 0=keep,1=lower,2=upper,3=title

    val previews = remember(entries, findText, replaceText, prefix, suffix, appendIndex, caseMode) {
        entries.mapIndexed { idx, e ->
            e.path to DevToolsEngine.previewBatchRename(
                e.name, idx, findText, replaceText, prefix, suffix, caseMode, appendIndex, 1
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batch Rename (${entries.size} items)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(findText, { findText = it }, label = { Text("Find") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(replaceText, { replaceText = it }, label = { Text("Replace") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(prefix, { prefix = it }, label = { Text("Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(suffix, { suffix = it }, label = { Text("Suffix") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(appendIndex, { appendIndex = !appendIndex }, label = { Text("#001") })
                    FilterChip(caseMode == 1, { caseMode = if (caseMode == 1) 0 else 1 }, label = { Text("low") })
                    FilterChip(caseMode == 2, { caseMode = if (caseMode == 2) 0 else 2 }, label = { Text("UP") })
                }
                HorizontalDivider()
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                LazyColumn(modifier = Modifier.heightIn(max = 150.dp)) {
                    itemsIndexed(previews) { i, (_, newName) ->
                        Text(
                            text = "${entries[i].name} → $newName",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(previews); onDismiss() }) { Text("Apply Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CompressDialog(
    defaultName: String,
    sourceCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var level by remember { mutableIntStateOf(Deflater.DEFAULT_COMPRESSION) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress $sourceCount item(s) to ZIP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Archive name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Compression Level", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(level == Deflater.NO_COMPRESSION, { level = Deflater.NO_COMPRESSION }, label = { Text("Store") })
                    FilterChip(level == Deflater.DEFAULT_COMPRESSION, { level = Deflater.DEFAULT_COMPRESSION }, label = { Text("Normal") })
                    FilterChip(level == Deflater.BEST_COMPRESSION, { level = Deflater.BEST_COMPRESSION }, label = { Text("Best") })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), level); onDismiss() },
                enabled = name.isNotBlank()
            ) { Text("Compress") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SortOptionsDialog(
    currentField: SortField,
    currentOrder: SortOrder,
    onDismiss: () -> Unit,
    onApply: (SortField, SortOrder) -> Unit
) {
    var field by remember { mutableStateOf(currentField) }
    var order by remember { mutableStateOf(currentOrder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort Items") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SortField.entries.forEach { sf ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { field = sf }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = field == sf, onClick = { field = sf })
                        Spacer(Modifier.width(8.dp))
                        Text(sf.name.lowercase().replaceFirstChar { it.uppercase() })
                    }
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = order == SortOrder.ASC,
                        onClick = { order = SortOrder.ASC },
                        label = { Text("Ascending") },
                        leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = order == SortOrder.DESC,
                        onClick = { order = SortOrder.DESC },
                        label = { Text("Descending") },
                        leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null, Modifier.size(16.dp)) }
                    )
                }
            }
        },
        confirmButton = { Button(onClick = { onApply(field, order); onDismiss() }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun FilterOptionsDialog(
    currentFilter: PanelFilter,
    currentQuery: String = "",
    onDismiss: () -> Unit,
    onApply: (PanelFilter, String) -> Unit
) {
    var selected by remember { mutableStateOf(currentFilter) }
    var query by remember { mutableStateOf(currentQuery) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filter Active Panel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PanelFilter.entries.forEach { pf ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { selected = pf }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == pf, onClick = { selected = pf })
                        Spacer(Modifier.width(8.dp))
                        Text(pf.label)
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Name filter") },
                    placeholder = { Text("text, !exclude, /regex") },
                    supportingText = { Text("Use / for regex and !/ for negated regex") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onApply(selected, query.trim()); onDismiss() }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SearchDialog(
    onDismiss: () -> Unit,
    onSearch: (query: String, contentSearch: Boolean, useRegex: Boolean, caseSensitive: Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var contentSearch by remember { mutableStateOf(false) }
    var useRegex by remember { mutableStateOf(false) }
    var caseSensitive by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search Active Panel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Query or Regex pattern") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = contentSearch,
                        onClick = { contentSearch = !contentSearch },
                        label = { Text("File Content (Grep)") }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = useRegex, onClick = { useRegex = !useRegex }, label = { Text("Regex") })
                    FilterChip(selected = caseSensitive, onClick = { caseSensitive = !caseSensitive }, label = { Text("Aa Match Case") })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSearch(query.trim(), contentSearch, useRegex, caseSensitive); onDismiss() },
                enabled = query.isNotBlank()
            ) { Text("Search") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConflictDialog(
    conflict: PendingConflict,
    onResolve: (ConflictAction?) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onResolve(null) },
        title = { Text("File Name Conflict") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${conflict.collidingNames.size} item(s) already exist in ${File(conflict.targetDir).name}:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    conflict.collidingNames.take(5).joinToString(", "),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onResolve(ConflictAction.SKIP) }) { Text("Skip") }
                TextButton(onClick = { onResolve(ConflictAction.KEEP_BOTH) }) { Text("Keep Both") }
                Button(onClick = { onResolve(ConflictAction.OVERWRITE) }) { Text("Overwrite") }
            }
        }
    )
}

@Composable
fun FilePropertiesDialog(
    entry: FileEntry,
    onDismiss: () -> Unit
) {
    val nova = LocalNovaColors.current
    var hashes by remember { mutableStateOf<Map<String, String>?>(null) }
    var computing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropRow("Name", entry.name)
                PropRow("Path", entry.path)
                PropRow(
                    "Type",
                    if (entry.isDirectory) {
                        entry.childCount?.let { "Directory ($it items)" } ?: "Directory"
                    } else entry.category.name
                )
                if (!entry.isDirectory) PropRow("Size", "${formatFileSize(entry.sizeBytes)} (${entry.sizeBytes} B)")
                PropRow("Permissions", entry.permissions)
                PropRow("Modified", formatTimestamp(entry.lastModifiedMs))
                entry.originalPathForTrash?.let { PropRow("Original Path", it) }

                if (!entry.isDirectory && !entry.isArchiveEntry) {
                    Spacer(Modifier.height(6.dp))
                    if (hashes == null) {
                        OutlinedButton(
                            onClick = {
                                computing = true
                                scope.launch {
                                    hashes = DevToolsEngine.computeFileHashes(entry.path).getOrNull()
                                    computing = false
                                }
                            },
                            enabled = !computing,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (computing) "Computing hashes..." else "Compute MD5 / SHA-1 / SHA-256 / CRC32")
                        }
                    } else {
                        HorizontalDivider()
                        hashes?.forEach { (algo, digest) ->
                            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                Text(algo, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    digest,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.5.sp,
                                    color = nova.docTint
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun PropRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(
            value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryContextMenuSheet(
    entry: FileEntry,
    oppositeLabel: String,
    isInRecycleBin: Boolean,
    onDismiss: () -> Unit,
    onOpenAsText: () -> Unit,
    onOpenAsHex: () -> Unit,
    onOpenAsSqlite: () -> Unit,
    onPlayMedia: () -> Unit,
    onInspectArchive: () -> Unit,
    onOpenApkLab: () -> Unit,
    onExtractArchive: () -> Unit,
    onCopyToOpposite: () -> Unit,
    onMoveToOpposite: () -> Unit,
    onRenameArchiveEntry: () -> Unit,
    onDeleteArchiveEntry: () -> Unit,
    onRename: () -> Unit,
    onCompress: () -> Unit,
    onHashCheck: () -> Unit,
    onProperties: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit
) {
    val nova = LocalNovaColors.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (icon, tint) = fileCategoryIconAndColor(entry.category)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${if (entry.isDirectory) entry.childCount?.let { "$it items" } ?: "Directory" else formatFileSize(entry.sizeBytes)} · ${entry.permissions}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = nova.mutedText
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = nova.divider)

            if (isInRecycleBin) {
                SheetMenuItem(Icons.Rounded.RestoreFromTrash, "Restore to Original Path", nova.success) { onDismiss(); onRestore() }
                SheetMenuItem(Icons.Rounded.DeleteForever, "Delete Permanently", nova.danger) { onDismiss(); onDelete() }
                SheetMenuItem(Icons.Rounded.Info, "Properties", MaterialTheme.colorScheme.onSurface) { onDismiss(); onProperties() }
            } else if (entry.isArchiveEntry) {
                if (!entry.isDirectory) {
                    SheetMenuItem(Icons.Rounded.Code, "Open as Text / Code", nova.codeTint) { onDismiss(); onOpenAsText() }
                    SheetMenuItem(Icons.Rounded.Memory, "Open in Hex Viewer", nova.warning) { onDismiss(); onOpenAsHex() }
                }
                SheetMenuItem(Icons.Rounded.DriveFileRenameOutline, "Rename / move entry", MaterialTheme.colorScheme.onSurface) { onDismiss(); onRenameArchiveEntry() }
                SheetMenuItem(Icons.Rounded.DeleteOutline, "Delete from archive", nova.danger) { onDismiss(); onDeleteArchiveEntry() }
                SheetMenuItem(Icons.Rounded.Unarchive, "Extract to $oppositeLabel Panel", nova.apkTint) { onDismiss(); onExtractArchive() }
            } else {
                if (!entry.isDirectory) {
                    SheetMenuItem(Icons.Rounded.Code, "Open in Code / Text Editor", nova.codeTint) { onDismiss(); onOpenAsText() }
                    SheetMenuItem(Icons.Rounded.Memory, "Open in Hex Viewer", nova.warning) { onDismiss(); onOpenAsHex() }
                    if (entry.category == FileCategory.DATABASE) {
                        SheetMenuItem(Icons.Rounded.Storage, "Open SQLite Browser", nova.dbTint) { onDismiss(); onOpenAsSqlite() }
                    }
                    if (entry.category == FileCategory.VIDEO || entry.category == FileCategory.AUDIO) {
                        SheetMenuItem(Icons.Rounded.PlayCircle, "Play Media (built-in player)", nova.mediaTint) { onDismiss(); onPlayMedia() }
                    }
                    if (entry.isBrowsableArchive || entry.extension == "dex") {
                        SheetMenuItem(Icons.Rounded.Science, "Open in APK Lab (AXML / DEX / ARSC / ZIP Test)", nova.warning) { onDismiss(); onOpenApkLab() }
                    }
                    if (entry.isBrowsableArchive) {
                        SheetMenuItem(Icons.Rounded.Android, "Inspect APK / Archive Details", nova.apkTint) { onDismiss(); onInspectArchive() }
                        SheetMenuItem(Icons.Rounded.Unarchive, "Extract All → $oppositeLabel Panel", nova.archiveTint) { onDismiss(); onExtractArchive() }
                    }
                    SheetMenuItem(Icons.Rounded.Fingerprint, "Checksum & Hash Verifier", nova.codeTint) { onDismiss(); onHashCheck() }
                }
                SheetMenuItem(Icons.Rounded.FileCopy, "Copy → $oppositeLabel Panel", MaterialTheme.colorScheme.primary) { onDismiss(); onCopyToOpposite() }
                SheetMenuItem(Icons.AutoMirrored.Rounded.DriveFileMove, "Move → $oppositeLabel Panel", nova.warning) { onDismiss(); onMoveToOpposite() }
                SheetMenuItem(Icons.Rounded.DriveFileRenameOutline, "Rename", MaterialTheme.colorScheme.onSurface) { onDismiss(); onRename() }
                SheetMenuItem(Icons.Rounded.FolderZip, "Compress to ZIP", nova.archiveTint) { onDismiss(); onCompress() }
                SheetMenuItem(Icons.Rounded.Info, "Properties & Hashes", MaterialTheme.colorScheme.onSurface) { onDismiss(); onProperties() }
                SheetMenuItem(Icons.Rounded.DeleteOutline, "Move to Recycle Bin", nova.danger) { onDismiss(); onDelete() }
            }
        }
    }
}

@Composable
private fun SheetMenuItem(
    icon: ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
