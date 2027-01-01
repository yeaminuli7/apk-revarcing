package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import com.example.viewmodel.NovaUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun DualPanelExplorerScreen(
    state: NovaUiState,
    rootPath: String,
    extPath: String?,
    deviceStoragePath: String?,
    recycleBinPath: String,
    onOpenDrawer: () -> Unit,
    onSelectPanel: (PanelSide) -> Unit,
    onRefresh: () -> Unit,
    onOpenSearch: (PanelSide) -> Unit,
    onOpenPathJump: (PanelSide) -> Unit,
    onSelectAll: (PanelSide) -> Unit,
    onClearSelection: (PanelSide) -> Unit,
    onInvertSelection: (PanelSide) -> Unit,
    onSelectSameType: (PanelSide) -> Unit,
    onToggleDualPanel: () -> Unit,
    onOpenFilter: (PanelSide) -> Unit,
    onOpenSort: (PanelSide) -> Unit,
    onToggleHidden: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenTargetAppProvider: () -> Unit,
    onSetAsHome: (String) -> Unit,
    onSwapPanels: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitApp: () -> Unit,
    onOpenImport: () -> Unit,
    onNavigateUp: (PanelSide) -> Unit,
    onHistoryBack: (PanelSide) -> Unit,
    onHistoryForward: (PanelSide) -> Unit,
    onSyncOpposite: () -> Unit,
    onOpenCreateDialog: () -> Unit,
    onEntryClick: (PanelSide, FileEntry) -> Unit,
    onEntryLongClick: (PanelSide, FileEntry) -> Unit,
    onToggleSelect: (PanelSide, FileEntry) -> Unit,
    onUpdateSplitRatio: (Float) -> Unit,
    onCopyToOpposite: () -> Unit,
    onMoveToOpposite: () -> Unit,
    onRenameSingle: (FileEntry) -> Unit,
    onBatchRename: () -> Unit,
    onCompressSelected: () -> Unit,
    onCompareSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onRestoreSelected: () -> Unit,
    onEmptyRecycleBin: () -> Unit,
    onExtractArchiveAll: (String) -> Unit,
    onInspectArchive: (String, String) -> Unit
) {
    val nova = LocalNovaColors.current
    val active = state.activePanel
    val isInRecycleBin = active.currentPath == recycleBinPath
    var menuExpanded by remember { mutableStateOf(false) }
    var rightMenuExpanded by remember { mutableStateOf(false) }

    val primaryDisk = state.storageStats.firstOrNull()
    val folderCount = remember(active.filteredEntries) { active.filteredEntries.count { it.isDirectory } }
    val fileCount = remember(active.filteredEntries) { active.filteredEntries.count { !it.isDirectory } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        // --- Clean Reference-Matched Top Bar (⋮ | Active Path + Stats | ≡) ---
        Surface(color = nova.toolbarBg) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Overflow 3-dot Menu on the LEFT
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("overflow_menu_button")
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = nova.menuSurface,
                        modifier = Modifier.width(228.dp)
                    ) {
                        OverflowMenuItem(Icons.Rounded.Refresh, "Refresh") {
                            menuExpanded = false; onRefresh()
                        }
                        OverflowMenuItem(Icons.Rounded.Search, "Search") {
                            menuExpanded = false; onOpenSearch(state.activeSide)
                        }
                        OverflowMenuItem(Icons.Rounded.FolderOpen, "Jump to path") {
                            menuExpanded = false; onOpenPathJump(state.activeSide)
                        }
                        OverflowMenuItem(Icons.Rounded.SelectAll, "Select visible items") {
                            menuExpanded = false; onSelectAll(state.activeSide)
                        }
                        OverflowMenuItem(Icons.Rounded.Close, "Invert selection") {
                            menuExpanded = false; onInvertSelection(state.activeSide)
                        }
                        OverflowMenuItem(Icons.Rounded.Check, "Select same type") {
                            menuExpanded = false; onSelectSameType(state.activeSide)
                        }
                        OverflowMenuItem(
                            Icons.Rounded.SwapHoriz,
                            if (state.splitMode == SplitLayoutMode.SINGLE) "Show both panels" else "Single panel"
                        ) {
                            menuExpanded = false; onToggleDualPanel()
                        }
                        OverflowMenuItem(
                            Icons.Rounded.FilterAlt,
                            if (active.filter == PanelFilter.ALL) "Filter" else "Filter (${active.filter.label})"
                        ) {
                            menuExpanded = false; onOpenFilter(state.activeSide)
                        }
                        OverflowMenuItem(Icons.Rounded.Sort, "Sort") {
                            menuExpanded = false; onOpenSort(state.activeSide)
                        }
                        OverflowMenuItem(
                            if (state.showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            if (state.showHidden) "Hidden files  ✓" else "Hidden files"
                        ) {
                            menuExpanded = false; onToggleHidden()
                        }
                        OverflowMenuItem(Icons.Rounded.UploadFile, "Import file") {
                            menuExpanded = false; onOpenImport()
                        }
                        OverflowMenuItem(Icons.Rounded.Bookmark, "Bookmarks") {
                            menuExpanded = false; onOpenBookmarks()
                        }
                        OverflowMenuItem(Icons.Rounded.BookmarkAdd, "Add bookmark") {
                            menuExpanded = false; onToggleBookmark(active.currentPath)
                        }
                        OverflowMenuItem(Icons.Rounded.Home, "Set as Home") {
                            menuExpanded = false; onSetAsHome(active.currentPath)
                        }
                        OverflowMenuItem(Icons.Rounded.SwapHoriz, "Swap windows") {
                            menuExpanded = false; onSwapPanels()
                        }
                        OverflowMenuItem(Icons.Rounded.Settings, "Preferences") {
                            menuExpanded = false; onOpenSettings()
                        }
                        OverflowMenuItem(Icons.AutoMirrored.Rounded.ExitToApp, "Exit") {
                            menuExpanded = false; onExitApp()
                        }
                    }
                }

                if (active.hasSelection) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "${active.selectedKeys.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (state.activeSide == PanelSide.LEFT) "Left window" else "Right window",
                            fontSize = 11.sp,
                            color = nova.mutedText
                        )
                    }
                    IconButton(onClick = { onSelectAll(state.activeSide) }) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select all")
                    }
                    IconButton(
                        onClick = { onClearSelection(state.activeSide) },
                        modifier = Modifier.testTag("clear_selection_button")
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear selection",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        val pathTitle = when {
                            active.searchQuery != null -> "Search: ${active.searchQuery}"
                            active.isInsideArchive -> "${File(active.archiveFilePath!!).name}/${active.archiveInternalPath}"
                            else -> formatDisplayPath(active.currentPath, rootPath, extPath) + "/"
                        }
                        Text(
                            text = pathTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val diskText = if (primaryDisk != null) {
                            "Disk: ${formatCompactDisk(primaryDisk.usedBytes)}/${formatCompactDisk(primaryDisk.totalBytes)}"
                        } else ""
                        val filterTag = buildString {
                            if (active.filter != PanelFilter.ALL) append(" · ${active.filter.label}")
                            if (active.textFilter.isNotEmpty()) append(" · ${active.textFilter}")
                        }
                        Text(
                            text = "Folders: $folderCount  Files: $fileCount  $diskText$filterTag",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = nova.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.splitMode == SplitLayoutMode.SINGLE) {
                        IconButton(
                            onClick = onToggleDualPanel,
                            modifier = Modifier.testTag("show_dual_panels_button")
                        ) {
                            Icon(
                                Icons.Rounded.SwapHoriz,
                                contentDescription = "Show both panels",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                // Right overflow remains available in selection and browse modes.
                Box {
                    IconButton(
                        onClick = { rightMenuExpanded = true },
                        modifier = Modifier.testTag("right_overflow_menu_button")
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = rightMenuExpanded,
                        onDismissRequest = { rightMenuExpanded = false },
                        containerColor = nova.menuSurface
                    ) {
                        OverflowMenuItem(Icons.Rounded.FolderOpen, "Target app storage") {
                            rightMenuExpanded = false
                            onOpenTargetAppProvider()
                        }
                        OverflowMenuItem(Icons.Rounded.Settings, "Storage preferences") {
                            rightMenuExpanded = false
                            onOpenSettings()
                        }
                    }
                }
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.testTag("drawer_menu_button")
                ) {
                    Icon(
                        Icons.Rounded.Menu,
                        contentDescription = "Open navigation drawer",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

        if (state.isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary
            )
        }

        // The saved layout preference controls the actual panel arrangement.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val totalW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val totalH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            @Composable
            fun panel(side: PanelSide, modifier: Modifier) {
                val panelState = if (side == PanelSide.LEFT) state.leftPanel else state.rightPanel
                FlushFilePane(
                    panel = panelState,
                    isActive = state.activeSide == side,
                    isRecycleBin = panelState.currentPath == recycleBinPath,
                    rootPath = rootPath,
                    extPath = extPath,
                    deviceStoragePath = deviceStoragePath,
                    modifier = modifier,
                    showPermissions = state.showPermissions,
                    compactDensity = state.compactDensity,
                    onActivate = { onSelectPanel(side) },
                    onNavigateUp = { onNavigateUp(side) },
                    onNavigatePath = { onSelectPanel(side) },
                    onEntryClick = { onEntryClick(side, it) },
                    onEntryLongClick = { onEntryLongClick(side, it) },
                    onToggleSelect = { onToggleSelect(side, it) },
                    onEmptyRecycleBin = onEmptyRecycleBin,
                    onExtractArchiveAll = onExtractArchiveAll,
                    onInspectArchive = onInspectArchive
                )
            }

            when (state.splitMode) {
                SplitLayoutMode.VERTICAL -> Row(modifier = Modifier.fillMaxSize()) {
                    panel(PanelSide.LEFT, Modifier.weight(state.splitRatio).fillMaxHeight())
                    PanelDivider(
                        horizontal = true,
                        totalSize = totalW,
                        ratio = state.splitRatio,
                        onRatioChange = onUpdateSplitRatio
                    )
                    panel(PanelSide.RIGHT, Modifier.weight(1f - state.splitRatio).fillMaxHeight())
                }
                SplitLayoutMode.HORIZONTAL -> Column(modifier = Modifier.fillMaxSize()) {
                    panel(PanelSide.LEFT, Modifier.weight(state.splitRatio).fillMaxWidth())
                    PanelDivider(
                        horizontal = false,
                        totalSize = totalH,
                        ratio = state.splitRatio,
                        onRatioChange = onUpdateSplitRatio
                    )
                    panel(PanelSide.RIGHT, Modifier.weight(1f - state.splitRatio).fillMaxWidth())
                }
                SplitLayoutMode.SINGLE -> panel(state.activeSide, Modifier.fillMaxSize())
            }
        }

        // --- Minimalist Reference-Matched Bottom Bar (<  >  +  ⇄  ↑) ---
        Surface(color = nova.toolbarBg) {
            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                HorizontalDivider(color = nova.divider, thickness = 0.75.dp)
                if (active.hasSelection) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        if (isInRecycleBin) {
                            ActionIconSlot(Icons.Rounded.RestoreFromTrash, "Restore", nova.success, "action_restore", onRestoreSelected)
                            ActionIconSlot(Icons.Rounded.DeleteForever, "Delete", nova.danger, "action_delete", onDeleteSelected)
                        } else if (active.isInsideArchive) {
                            ActionIconSlot(Icons.Rounded.Unarchive, "Extract", nova.warning, "action_extract", onCopyToOpposite)
                            ActionIconSlot(Icons.Rounded.CompareArrows, "Diff", MaterialTheme.colorScheme.primary, "action_compare", onCompareSelected)
                        } else {
                            ActionIconSlot(Icons.Rounded.FileCopy, "Copy", MaterialTheme.colorScheme.primary, "action_copy", onCopyToOpposite)
                            ActionIconSlot(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", nova.warning, "action_move", onMoveToOpposite)
                            ActionIconSlot(
                                Icons.Rounded.DriveFileRenameOutline,
                                if (active.selectedKeys.size > 1) "Batch" else "Rename",
                                MaterialTheme.colorScheme.onSurface,
                                "action_rename"
                            ) {
                                val sel = active.selectedEntries
                                if (sel.size == 1) onRenameSingle(sel.first()) else onBatchRename()
                            }
                            ActionIconSlot(Icons.Rounded.FolderZip, "Zip", nova.archiveTint, "action_zip", onCompressSelected)
                            ActionIconSlot(Icons.Rounded.Difference, "Diff", MaterialTheme.colorScheme.primary, "action_compare", onCompareSelected)
                            ActionIconSlot(Icons.Rounded.DeleteOutline, "Delete", nova.danger, "action_delete", onDeleteSelected)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IconButton(
                            onClick = { onHistoryBack(state.activeSide) },
                            enabled = active.canGoBack,
                            modifier = Modifier.testTag("nav_back_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "History back",
                                tint = if (active.canGoBack) MaterialTheme.colorScheme.onSurface else nova.mutedText.copy(alpha = 0.4f)
                            )
                        }
                        IconButton(
                            onClick = { onHistoryForward(state.activeSide) },
                            enabled = active.canGoForward,
                            modifier = Modifier.testTag("nav_forward_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "History forward",
                                tint = if (active.canGoForward) MaterialTheme.colorScheme.onSurface else nova.mutedText.copy(alpha = 0.4f)
                            )
                        }
                        IconButton(
                            onClick = onOpenCreateDialog,
                            modifier = Modifier.testTag("action_new")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "Create new",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onSyncOpposite,
                            modifier = Modifier.testTag("action_sync")
                        ) {
                            Icon(
                                Icons.Rounded.SyncAlt,
                                contentDescription = "Sync opposite window",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { onNavigateUp(state.activeSide) },
                            modifier = Modifier.testTag("action_parent")
                        ) {
                            Icon(
                                Icons.Rounded.ArrowUpward,
                                contentDescription = "Parent folder",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverflowMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        leadingIcon = {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp)
            )
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 2.dp)
    )
}

@Composable
private fun ActionIconSlot(
    icon: ImageVector,
    label: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .testTag(tag)
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
        Text(label, fontSize = 9.5.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

@Composable
private fun PanelDivider(
    horizontal: Boolean,
    totalSize: Float,
    ratio: Float,
    onRatioChange: (Float) -> Unit
) {
    val nova = LocalNovaColors.current
    val currentRatio by rememberUpdatedState(ratio)
    Box(
        modifier = if (horizontal) {
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .pointerInput(totalSize) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        onRatioChange(currentRatio + dragAmount / totalSize)
                    }
                }
        } else {
            Modifier
                .height(3.dp)
                .fillMaxWidth()
                .pointerInput(totalSize) {
                    detectVerticalDragGestures { _, dragAmount ->
                        onRatioChange(currentRatio + dragAmount / totalSize)
                    }
                }
        },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = if (horizontal) {
                Modifier.width(1.dp).fillMaxHeight().background(nova.divider)
            } else {
                Modifier.height(1.dp).fillMaxWidth().background(nova.divider)
            }
        )
    }
}

@Composable
private fun FlushFilePane(
    panel: PanelState,
    isActive: Boolean,
    isRecycleBin: Boolean,
    rootPath: String,
    extPath: String?,
    deviceStoragePath: String? = null,
    modifier: Modifier = Modifier,
    onActivate: () -> Unit,
    onNavigateUp: () -> Unit,
    onNavigatePath: () -> Unit,
    onEntryClick: (FileEntry) -> Unit,
    onEntryLongClick: (FileEntry) -> Unit,
    onToggleSelect: (FileEntry) -> Unit,
    onEmptyRecycleBin: () -> Unit,
    onExtractArchiveAll: (String) -> Unit,
    onInspectArchive: (String, String) -> Unit,
    showPermissions: Boolean = true,
    compactDensity: Boolean = true
) {
    val nova = LocalNovaColors.current
    val bgColor by animateColorAsState(
        if (isActive) nova.panelActiveBg else nova.panelInactiveBg,
        label = "paneBg"
    )
    val borderColor by animateColorAsState(
        if (isActive) nova.panelActiveBorder else nova.panelInactiveBorder,
        label = "paneBorderColor"
    )
    val borderWidth by animateDpAsState(
        if (isActive) 3.dp else 1.dp,
        label = "paneBorderWidth"
    )
    val displayed = panel.filteredEntries

    Column(
        modifier = modifier
            .background(bgColor)
            .border(borderWidth, borderColor, RoundedCornerShape(6.dp))
            // Keep the border visible around the whole pane instead of letting
            // the scrolling content paint over its outer edge.
            .padding(2.dp)
            .clickable(onClick = onActivate)
            .pointerInput(onActivate) {
                var wasPressed = false
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.any { it.pressed }
                        if (pressed && !wasPressed) onActivate()
                        wasPressed = pressed
                    }
                }
            }
    ) {
        val cue = panel.folderTransitionCue
        var cueVisible by remember(cue?.id) { mutableStateOf(cue != null) }
        LaunchedEffect(cue?.id) {
            cueVisible = cue != null
            if (cue != null) {
                delay(650)
                cueVisible = false
            }
        }
        // Subtle razor active indicator line at top of active window
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (isActive) MaterialTheme.colorScheme.primary else Color.Transparent)
        )

        if (cueVisible && cue != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (cue.entering) Icons.Rounded.FolderOpen else Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (cue.entering) {
                            "Entered ${File(cue.toPath).name.ifEmpty { cue.toPath }}"
                        } else {
                            "Left ${File(cue.fromPath).name.ifEmpty { cue.fromPath }}"
                        },
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Compact inline banner ONLY when inside an archive or Recycle Bin
        if (panel.isInsideArchive && panel.archiveFilePath != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ZIP: ${File(panel.archiveFilePath).name}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "INFO",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onInspectArchive(panel.archiveFilePath, File(panel.archiveFilePath).name) }
                    )
                    Text(
                        "EXT",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = nova.warning,
                        modifier = Modifier.clickable { onExtractArchiveAll(panel.archiveFilePath) }
                    )
                }
            }
        } else if (isRecycleBin && displayed.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(nova.dangerContainer.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recycle Bin", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = nova.danger)
                Text(
                    "EMPTY",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = nova.danger,
                    modifier = Modifier.clickable(onClick = onEmptyRecycleBin)
                )
            }
        }

        when {
            panel.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }

            panel.errorMessage != null -> {
                Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(panel.errorMessage, fontSize = 11.sp, color = nova.danger)
                        TextButton(onClick = onNavigatePath) { Text("Retry") }
                    }
                }
            }

            else -> {
                val canGoUp = panel.isInsideArchive || panel.searchQuery != null ||
                    (panel.currentPath != "/" &&
                        panel.currentPath != rootPath &&
                        panel.currentPath != extPath &&
                        (deviceStoragePath == null || panel.currentPath != deviceStoragePath))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    if (canGoUp) {
                        item(key = "__parent__") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { onActivate(); onNavigateUp() }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val parentFolderTint = if (isActive) nova.folderTint else nova.inactiveFolderTint
                                val parentFolderBg = if (isActive) nova.folderTileBg else nova.inactiveFolderTileBg
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(parentFolderBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = "Parent folder",
                                        tint = parentFolderTint,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                Spacer(Modifier.width(9.dp))
                                Text(
                                    text = if (panel.searchQuery != null) ".. (exit search)" else "..",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    if (displayed.isEmpty()) {
                        item(key = "__empty__") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 42.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isRecycleBin) "Empty Bin" else "Empty",
                                    fontSize = 12.sp,
                                    color = nova.mutedText
                                )
                            }
                        }
                    }

                    items(displayed, key = { it.uniqueKey }) { entry ->
                        CleanFileRow(
                            entry = entry,
                            isActivePane = isActive,
                            selected = entry.uniqueKey in panel.selectedKeys,
                            highlighted = entry.path == panel.highlightedEntryPath,
                            showPermissions = showPermissions,
                            compactDensity = compactDensity,
                            onClick = {
                                onActivate()
                                onEntryClick(entry)
                            },
                            onLongClick = {
                                onActivate()
                                onEntryLongClick(entry)
                            },
                            onToggleSelect = {
                                onActivate()
                                onToggleSelect(entry)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CleanFileRow(
    entry: FileEntry,
    isActivePane: Boolean,
    selected: Boolean,
    highlighted: Boolean = false,
    showPermissions: Boolean = true,
    compactDensity: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val nova = LocalNovaColors.current
    val visual = entryVisualStyle(entry, isActivePane = isActivePane)
    val tileBg = when {
        selected -> MaterialTheme.colorScheme.primary
        entry.isDirectory && isActivePane -> nova.folderTileBg
        entry.isDirectory -> nova.inactiveFolderTileBg
        else -> visual.tint.copy(alpha = 0.14f)
    }
    val tileBorderColor = when {
        selected -> Color.Transparent
        entry.isDirectory -> Color.Transparent
        else -> visual.tint.copy(alpha = 0.34f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                when {
                    selected -> nova.selectedRowBg
                    highlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }
            )
            .then(
                if (highlighted && !selected) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                } else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = if (compactDensity) 42.dp else 58.dp)
            .padding(horizontal = 8.dp, vertical = if (compactDensity) 3.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Option A crisp rounded-square tile with emerald/slate folder or bordered format badge
        Box(
            modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(if (compactDensity) 30.dp else 38.dp)
            .clip(RoundedCornerShape(8.dp))
                .background(tileBg)
                .then(
                    if (tileBorderColor != Color.Transparent) {
                        Modifier.border(0.75.dp, tileBorderColor, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onToggleSelect),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected ${entry.name}",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            } else if (visual.badgeText != null) {
                Text(
                    text = visual.badgeText,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = if (visual.badgeText.length >= 4) 8.sp else 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = visual.tint,
                    maxLines = 1
                )
            } else {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = entry.category.name,
                    tint = visual.tint,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        Spacer(Modifier.width(9.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = if (entry.isDirectory) FontWeight.Normal else FontWeight.Normal
                ),
                color = if (entry.isHidden) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.onSurface,
                maxLines = if (compactDensity) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            val details = if (entry.isDirectory) {
                formatTimestamp(entry.lastModifiedMs)
            } else {
                "${formatTimestamp(entry.lastModifiedMs)}  ${formatFileSize(entry.sizeBytes)}"
            }
            val meta = if (showPermissions) "${entry.permissions} · $details" else details
            Text(
                text = meta,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.2.sp,
                color = nova.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
    }
}

private fun formatCompactDisk(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) String.format(java.util.Locale.US, "%.2fG", gb)
    else formatFileSize(bytes)
}
