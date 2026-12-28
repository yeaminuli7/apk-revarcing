package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.zip.Deflater

data class NovaUiState(
    val leftPanel: PanelState,
    val rightPanel: PanelState,
    val activeSide: PanelSide = PanelSide.LEFT,
    val splitMode: SplitLayoutMode = SplitLayoutMode.VERTICAL,
    val splitRatio: Float = 0.5f,
    val darkTheme: Boolean = true,
    val showHidden: Boolean = true,
    val showPermissions: Boolean = true,
    val compactDensity: Boolean = true,
    val bookmarks: List<BookmarkEntry> = emptyList(),
    val logs: List<OperationLogEntry> = emptyList(),
    val storageStats: List<StorageStats> = emptyList(),
    val storageAccessGranted: Boolean = true,
    val isInitializing: Boolean = true,
    val currentScreen: AppScreen = AppScreen.Explorer,
    val screenStack: List<AppScreen> = emptyList(),
    val pendingConflict: PendingConflict? = null,
    val isBusy: Boolean = false
) {
    val activePanel: PanelState get() = if (activeSide == PanelSide.LEFT) leftPanel else rightPanel
    val oppositePanel: PanelState get() = if (activeSide == PanelSide.LEFT) rightPanel else leftPanel
}

class NovaViewModel(application: Application) : AndroidViewModel(application) {

    val repository = WorkspaceRepository(application.applicationContext)

    private val defaultHome = repository.getStringPref("home_dir", "")
        .takeIf { it.isNotEmpty() && File(it).isDirectory }
        ?: repository.rootDir.absolutePath
    private val initialLeftPath = defaultHome
    private val initialRightPath = File(repository.rootDir, "Projects/sample_app").takeIf { it.exists() }?.absolutePath
        ?: repository.rootDir.absolutePath

    private val _uiState = MutableStateFlow(
        NovaUiState(
            leftPanel = PanelState(PanelSide.LEFT, initialLeftPath),
            rightPanel = PanelState(PanelSide.RIGHT, initialRightPath),
            darkTheme = repository.getBooleanPref("dark_theme", true),
            showHidden = repository.getBooleanPref("show_hidden", true),
            showPermissions = repository.getBooleanPref("show_perms", true),
            compactDensity = repository.getBooleanPref("compact_density", true),
            splitMode = runCatching {
                SplitLayoutMode.valueOf(repository.getStringPref("split_mode", SplitLayoutMode.VERTICAL.name))
            }.getOrDefault(SplitLayoutMode.VERTICAL),
            // Meta data is loaded asynchronously after the first frame; avoid
            // preference and StatFs reads in the Activity creation path.
            bookmarks = emptyList(),
            logs = emptyList(),
            storageStats = emptyList(),
            storageAccessGranted = repository.hasStorageAccess(),
            isInitializing = true
        )
    )
    val uiState: StateFlow<NovaUiState> = _uiState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>()
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                repository.ensureWorkspaceInitialized()
                val bookmarks = repository.getBookmarks()
                val logs = repository.getLogs()
                val stats = repository.getStorageStats()
                val accessGranted = repository.hasStorageAccess()
                _uiState.update {
                    it.copy(
                        bookmarks = bookmarks,
                        logs = logs,
                        storageStats = stats,
                        storageAccessGranted = accessGranted
                    )
                }
            }.onFailure { error ->
                android.util.Log.w("NovaViewModel", "Initial metadata load failed", error)
            }
            // Do not expose a drawer whose rows change as metadata arrives.
            _uiState.update { it.copy(isInitializing = false) }
            refreshBothPanels()
        }
    }

    private fun toast(msg: String) {
        viewModelScope.launch { _snackbarEvents.emit(msg) }
    }

    private fun refreshMeta() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.ensureWorkspaceInitialized()
            val bookmarks = repository.getBookmarks()
            val logs = repository.getLogs()
            val stats = repository.getStorageStats()
            val accessGranted = repository.hasStorageAccess()
            _uiState.update {
                it.copy(
                    bookmarks = bookmarks,
                    logs = logs,
                    storageStats = stats,
                    storageAccessGranted = accessGranted
                )
            }
        }
    }

    fun refreshStorageAccess() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.ensureWorkspaceInitialized()
            val accessGranted = repository.hasStorageAccess()
            val stats = repository.getStorageStats()
            _uiState.update {
                it.copy(
                    storageAccessGranted = accessGranted,
                    storageStats = stats
                )
            }
        }
    }

    fun setActivePanel(side: PanelSide) {
        if (_uiState.value.activeSide != side) {
            _uiState.update { it.copy(activeSide = side) }
        }
    }

    fun cycleSplitMode() {
        val next = when (_uiState.value.splitMode) {
            SplitLayoutMode.VERTICAL -> SplitLayoutMode.HORIZONTAL
            SplitLayoutMode.HORIZONTAL -> SplitLayoutMode.SINGLE
            SplitLayoutMode.SINGLE -> SplitLayoutMode.VERTICAL
        }
        repository.setStringPref("split_mode", next.name)
        _uiState.update { it.copy(splitMode = next) }
        val label = when (next) {
            SplitLayoutMode.VERTICAL -> "Side-by-Side Dual Panel"
            SplitLayoutMode.HORIZONTAL -> "Stacked Top/Bottom Panel"
            SplitLayoutMode.SINGLE -> "Single Focus Panel"
        }
        toast(label)
    }

    fun setSplitMode(mode: SplitLayoutMode) {
        repository.setStringPref("split_mode", mode.name)
        _uiState.update { it.copy(splitMode = mode) }
    }

    fun updateSplitRatio(ratio: Float) {
        _uiState.update { it.copy(splitRatio = ratio.coerceIn(0.25f, 0.75f)) }
    }

    fun swapPanels() {
        _uiState.update { s ->
            s.copy(
                leftPanel = s.rightPanel.copy(side = PanelSide.LEFT),
                rightPanel = s.leftPanel.copy(side = PanelSide.RIGHT),
                activeSide = if (s.activeSide == PanelSide.LEFT) PanelSide.RIGHT else PanelSide.LEFT
            )
        }
        toast("Swapped left & right panels")
    }

    fun syncOppositeToActive() {
        val active = _uiState.value.activePanel
        val oppositeSide = if (active.side == PanelSide.LEFT) PanelSide.RIGHT else PanelSide.LEFT
        if (active.isInsideArchive) {
            openArchiveInPanel(oppositeSide, active.archiveFilePath!!, active.archiveInternalPath)
        } else {
            navigatePanel(oppositeSide, active.currentPath)
        }
        toast("Synced opposite panel to ${File(active.currentPath).name}")
    }

    fun toggleDarkTheme() {
        val next = !_uiState.value.darkTheme
        repository.setBooleanPref("dark_theme", next)
        _uiState.update { it.copy(darkTheme = next) }
    }

    fun toggleShowHidden() {
        val next = !_uiState.value.showHidden
        repository.setBooleanPref("show_hidden", next)
        _uiState.update { it.copy(showHidden = next) }
        refreshBothPanels()
    }

    fun toggleShowPermissions() {
        val next = !_uiState.value.showPermissions
        repository.setBooleanPref("show_perms", next)
        _uiState.update { it.copy(showPermissions = next) }
    }

    fun toggleCompactDensity() {
        val next = !_uiState.value.compactDensity
        repository.setBooleanPref("compact_density", next)
        _uiState.update { it.copy(compactDensity = next) }
    }

    fun refreshBothPanels() {
        refreshPanel(PanelSide.LEFT)
        refreshPanel(PanelSide.RIGHT)
        refreshMeta()
    }

    fun refreshPanel(side: PanelSide) {
        val panel = if (side == PanelSide.LEFT) _uiState.value.leftPanel else _uiState.value.rightPanel
        if (panel.isInsideArchive && panel.archiveFilePath != null) {
            openArchiveInPanel(side, panel.archiveFilePath, panel.archiveInternalPath)
        } else {
            navigatePanel(side, panel.currentPath, keepSelection = false)
        }
    }

    fun navigatePanel(side: PanelSide, path: String, keepSelection: Boolean = false, recordHistory: Boolean = true) {
        if (!repository.canAccessPath(path)) {
            updatePanel(side) {
                it.copy(isLoading = false, errorMessage = "Device storage access is required for this folder")
            }
            toast("Allow device storage access in system settings")
            return
        }
        updatePanel(side) { it.copy(isLoading = true, errorMessage = null, searchQuery = null, isContentSearch = false) }
        val panel = getPanel(side)
        val showHidden = _uiState.value.showHidden
        viewModelScope.launch {
            val result = repository.listDirectory(path, showHidden, panel.sortField, panel.sortOrder)
            result.onSuccess { list ->
                updatePanel(side) { p ->
                    val shouldPush = recordHistory && path != p.currentPath && !p.isInsideArchive
                    val newHistory = if (shouldPush) p.history.take(p.historyIndex + 1) + path else p.history
                    val newIdx = if (shouldPush) newHistory.lastIndex else p.historyIndex
                    p.copy(
                        currentPath = path,
                        archiveFilePath = null,
                        archiveInternalPath = "",
                        entries = list,
                        selectedKeys = if (keepSelection) p.selectedKeys else emptySet(),
                        history = newHistory,
                        historyIndex = newIdx,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                updatePanel(side) {
                    it.copy(isLoading = false, errorMessage = err.message ?: "Unable to read directory")
                }
            }
        }
    }

    fun navigateHistoryBack(side: PanelSide) {
        val p = getPanel(side)
        if (p.canGoBack) {
            val targetIdx = p.historyIndex - 1
            val targetPath = p.history[targetIdx]
            updatePanel(side) { it.copy(historyIndex = targetIdx) }
            navigatePanel(side, targetPath, recordHistory = false)
        }
    }

    fun navigateHistoryForward(side: PanelSide) {
        val p = getPanel(side)
        if (p.canGoForward) {
            val targetIdx = p.historyIndex + 1
            val targetPath = p.history[targetIdx]
            updatePanel(side) { it.copy(historyIndex = targetIdx) }
            navigatePanel(side, targetPath, recordHistory = false)
        }
    }

    fun setFilter(side: PanelSide, filter: PanelFilter, textFilter: String? = null) {
        val query = (textFilter ?: getPanel(side).textFilter).trim()
        val validation = runCatching { NameFilter.validate(query) }
        if (validation.isFailure) {
            toast(validation.exceptionOrNull()?.message ?: "Invalid name filter")
            return
        }
        updatePanel(side) { it.copy(filter = filter, textFilter = query) }
        val categoryLabel = if (filter == PanelFilter.ALL) "All types" else filter.label
        toast(if (query.isEmpty()) categoryLabel else "$categoryLabel · $query")
    }

    fun setAsHome(path: String) {
        repository.setStringPref("home_dir", path)
        toast("Home set to ${File(path).name.ifEmpty { path }}")
    }

    fun openArchiveInPanel(side: PanelSide, archivePath: String, internalPath: String = "") {
        updatePanel(side) { it.copy(isLoading = true, errorMessage = null, searchQuery = null) }
        val panel = getPanel(side)
        viewModelScope.launch {
            val result = repository.listArchiveEntries(archivePath, internalPath, panel.sortField, panel.sortOrder)
            result.onSuccess { list ->
                updatePanel(side) {
                    it.copy(
                        archiveFilePath = archivePath,
                        archiveInternalPath = internalPath,
                        entries = list,
                        selectedKeys = emptySet(),
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                updatePanel(side) {
                    it.copy(isLoading = false, errorMessage = err.message ?: "Invalid archive")
                }
                toast("Cannot open archive: ${err.message}")
            }
        }
    }

    fun navigateUp(side: PanelSide): Boolean {
        val panel = getPanel(side)
        if (panel.searchQuery != null) {
            refreshPanel(side)
            return true
        }
        if (panel.isInsideArchive) {
            val trimmed = panel.archiveInternalPath.trim('/')
            return if (trimmed.isEmpty()) {
                navigatePanel(side, panel.currentPath)
                true
            } else {
                val parentInternal = if (trimmed.contains('/')) trimmed.substringBeforeLast('/') else ""
                openArchiveInPanel(side, panel.archiveFilePath!!, parentInternal)
                true
            }
        }
        val curr = File(panel.currentPath)
        if (repository.isNavigationRoot(curr.absolutePath)) return false
        val parent = curr.parentFile
        return if (parent != null && repository.canAccessPath(parent.absolutePath)) {
            navigatePanel(side, parent.absolutePath)
            true
        } else {
            false
        }
    }

    fun setSort(side: PanelSide, field: SortField, order: SortOrder) {
        updatePanel(side) { it.copy(sortField = field, sortOrder = order) }
        refreshPanel(side)
    }

    fun toggleSelection(side: PanelSide, entry: FileEntry) {
        setActivePanel(side)
        updatePanel(side) { p ->
            val set = p.selectedKeys.toMutableSet()
            if (entry.uniqueKey in set) set.remove(entry.uniqueKey) else set.add(entry.uniqueKey)
            p.copy(selectedKeys = set)
        }
    }

    fun selectAll(side: PanelSide) {
        updatePanel(side) { p -> p.copy(selectedKeys = p.filteredEntries.map { it.uniqueKey }.toSet()) }
    }

    fun clearSelection(side: PanelSide) {
        updatePanel(side) { p -> p.copy(selectedKeys = emptySet()) }
    }

    fun invertSelection(side: PanelSide) {
        updatePanel(side) { p ->
            val all = p.filteredEntries.map { it.uniqueKey }.toSet()
            p.copy(selectedKeys = all - p.selectedKeys)
        }
    }

    fun selectSameType(side: PanelSide) {
        val panel = getPanel(side)
        val selected = panel.selectedEntries
        if (selected.isEmpty()) {
            toast("Select an item first")
            return
        }
        val category = selected.first().category
        val matching = panel.filteredEntries.filter { it.category == category }
        updatePanel(side) { p ->
            p.copy(selectedKeys = matching.map { it.uniqueKey }.toSet())
        }
        toast("Selected ${matching.size} ${category.name.lowercase()} item(s)")
    }

    fun onEntryClick(side: PanelSide, entry: FileEntry) {
        setActivePanel(side)
        val panel = getPanel(side)
        if (panel.hasSelection) {
            toggleSelection(side, entry)
            return
        }
        when {
            entry.isArchiveEntry && entry.isDirectory -> {
                openArchiveInPanel(side, entry.archiveFilePath!!, entry.archiveEntryPath!!)
            }
            entry.isArchiveEntry && !entry.isDirectory -> {
                if (entry.category == FileCategory.BINARY) {
                    openScreen(
                        AppScreen.HexViewer(
                            filePath = entry.path,
                            archiveFilePath = entry.archiveFilePath,
                            archiveEntryPath = entry.archiveEntryPath,
                            displayName = entry.name
                        )
                    )
                } else {
                    openScreen(
                        AppScreen.TextEditor(
                            filePath = entry.path,
                            archiveFilePath = entry.archiveFilePath,
                            archiveEntryPath = entry.archiveEntryPath,
                            displayName = entry.name
                        )
                    )
                }
            }
            entry.isDirectory -> navigatePanel(side, entry.path)
            entry.isBrowsableArchive -> openArchiveInPanel(side, entry.path, "")
            entry.category == FileCategory.DATABASE -> openScreen(AppScreen.SqliteViewer(entry.path, entry.name))
            entry.category == FileCategory.IMAGE -> openScreen(AppScreen.ImageViewer(entry.path, entry.name))
            entry.category == FileCategory.BINARY -> openScreen(AppScreen.HexViewer(entry.path, displayName = entry.name))
            else -> openScreen(AppScreen.TextEditor(entry.path, displayName = entry.name))
        }
    }

    fun runSearch(side: PanelSide, query: String, contentSearch: Boolean, useRegex: Boolean, caseSensitive: Boolean) {
        val panel = getPanel(side)
        if (query.isBlank()) {
            refreshPanel(side)
            return
        }
        updatePanel(side) { it.copy(isLoading = true, searchQuery = query, isContentSearch = contentSearch) }
        viewModelScope.launch {
            repository.searchFiles(panel.currentPath, query, contentSearch, useRegex, caseSensitive)
                .onSuccess { list ->
                    updatePanel(side) {
                        it.copy(entries = list, selectedKeys = emptySet(), isLoading = false, errorMessage = null)
                    }
                    toast("Found ${list.size} match(es)")
                }
                .onFailure { e ->
                    updatePanel(side) { it.copy(isLoading = false, errorMessage = e.message) }
                }
        }
    }

    // --- File Operations ---
    fun createFolder(name: String) {
        val panel = _uiState.value.activePanel
        if (panel.isInsideArchive) {
            toast("Exit archive to create folders")
            return
        }
        viewModelScope.launch {
            repository.createFolder(panel.currentPath, name)
                .onSuccess {
                    toast("Created folder ${it.name}")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Create failed") }
        }
    }

    fun createFile(name: String) {
        val panel = _uiState.value.activePanel
        if (panel.isInsideArchive) {
            toast("Exit archive to create files")
            return
        }
        viewModelScope.launch {
            repository.createFile(panel.currentPath, name)
                .onSuccess { f ->
                    toast("Created ${f.name}")
                    refreshBothPanels()
                    openScreen(AppScreen.TextEditor(f.absolutePath, displayName = f.name))
                }
                .onFailure { toast(it.message ?: "Create failed") }
        }
    }

    fun renameEntry(path: String, newName: String) {
        viewModelScope.launch {
            repository.rename(path, newName)
                .onSuccess {
                    toast("Renamed to ${it.name}")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Rename failed") }
        }
    }

    fun moveArchiveEntry(entry: FileEntry, targetEntry: String) {
        val archivePath = entry.archiveFilePath ?: return
        val sourceEntry = entry.archiveEntryPath ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                repository.moveArchiveEntry(archivePath, sourceEntry, targetEntry)
                    .onSuccess {
                        toast("Moved archive entry to $targetEntry")
                        clearSelection(_uiState.value.activeSide)
                        refreshBothPanels()
                    }
                    .onFailure { toast(it.message ?: "Archive move failed") }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun deleteArchiveEntry(entry: FileEntry) {
        val archivePath = entry.archiveFilePath ?: return
        val sourceEntry = entry.archiveEntryPath ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                repository.deleteArchiveEntry(archivePath, sourceEntry)
                    .onSuccess {
                        toast("Deleted ${entry.name} from ${File(archivePath).name}")
                        clearSelection(_uiState.value.activeSide)
                        refreshBothPanels()
                    }
                    .onFailure { toast(it.message ?: "Archive delete failed") }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun executeBatchRename(pairs: List<Pair<String, String>>) {
        viewModelScope.launch {
            var renamed = 0
            pairs.forEach { (oldPath, newName) ->
                if (File(oldPath).name != newName) {
                    if (repository.rename(oldPath, newName).isSuccess) renamed++
                }
            }
            toast("Batch renamed $renamed file(s)")
            clearSelection(_uiState.value.activeSide)
            refreshBothPanels()
        }
    }

    fun initiateCopyOrMoveToOpposite(isMove: Boolean, explicitSourceEntries: List<FileEntry>? = null) {
        val active = _uiState.value.activePanel
        val opposite = _uiState.value.oppositePanel
        val selected = explicitSourceEntries ?: active.selectedEntries
        if (selected.isEmpty()) {
            toast("Select at least one item")
            return
        }
        if (selected.any { it.isArchiveEntry }) {
            if (selected.any { !it.isArchiveEntry }) {
                toast("Extract archive items separately from local files")
                return
            }
            if (opposite.isInsideArchive) {
                toast("Choose a local folder as the extraction destination")
                return
            }
            val archiveGroups = selected.groupBy { it.archiveFilePath }
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true) }
                try {
                    var total = 0
                    archiveGroups.forEach { (archivePath, entries) ->
                        repository.extractFromArchive(
                            archivePath!!,
                            entries.mapNotNull { it.archiveEntryPath },
                            opposite.currentPath
                        ).onSuccess { count -> total += count }
                            .onFailure { throw it }
                    }
                    toast("Extracted $total file(s) → ${File(opposite.currentPath).name}")
                    clearSelection(active.side)
                    refreshBothPanels()
                } catch (error: Exception) {
                    toast(error.message ?: "Extract failed")
                } finally {
                    _uiState.update { it.copy(isBusy = false) }
                }
            }
            return
        }

        if (opposite.isInsideArchive) {
            if (selected.any { it.isDirectory }) {
                toast("Select local files to add; folder trees are not supported in this phase")
                return
            }
            val archivePath = opposite.archiveFilePath ?: return
            val sourcePaths = selected.map { it.path }
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true) }
                try {
                    repository.addFilesToArchive(archivePath, opposite.archiveInternalPath, sourcePaths)
                        .onSuccess { count ->
                            var removed = 0
                            if (isMove) {
                                repository.deleteOrTrash(sourcePaths, permanent = true)
                                    .onSuccess { removed = it }
                                    .onFailure { toast("Added $count file(s), but local cleanup failed: ${it.message}") }
                            }
                            toast(
                                if (isMove && removed == count) "Added and moved $count file(s) into ${File(archivePath).name}"
                                else "Added $count file(s) to ${File(archivePath).name}"
                            )
                            clearSelection(active.side)
                            refreshBothPanels()
                        }
                        .onFailure { toast(it.message ?: "Could not add files to archive") }
                } finally {
                    _uiState.update { it.copy(isBusy = false) }
                }
            }
            return
        }

        val paths = selected.map { it.path }
        viewModelScope.launch {
            val collisions = try {
                repository.findCollisions(paths, opposite.currentPath)
            } catch (error: Exception) {
                toast(error.message ?: "Cannot access the selected folders")
                return@launch
            }
            if (collisions.isNotEmpty()) {
                _uiState.update {
                    it.copy(pendingConflict = PendingConflict(paths, opposite.currentPath, isMove, collisions))
                }
            } else {
                performCopyOrMove(paths, opposite.currentPath, isMove, ConflictAction.KEEP_BOTH)
            }
        }
    }

    fun resolveConflict(action: ConflictAction?) {
        val pending = _uiState.value.pendingConflict ?: return
        _uiState.update { it.copy(pendingConflict = null) }
        if (action != null) {
            performCopyOrMove(pending.sourcePaths, pending.targetDir, pending.isMove, action)
        }
    }

    private fun performCopyOrMove(paths: List<String>, targetDir: String, isMove: Boolean, action: ConflictAction) {
        val sourceSide = _uiState.value.activeSide
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                repository.copyOrMove(paths, targetDir, isMove, action)
                    .onSuccess { count ->
                        val verb = if (isMove) "Moved" else "Copied"
                        toast("$verb $count item(s) → ${File(targetDir).name}")
                        clearSelection(sourceSide)
                        refreshBothPanels()
                    }
                    .onFailure { toast(it.message ?: "Operation failed") }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun deleteSelected(permanent: Boolean = false, explicitEntries: List<FileEntry>? = null) {
        val active = _uiState.value.activePanel
        val targets = explicitEntries ?: active.selectedEntries
        if (targets.isEmpty() || targets.any { it.isArchiveEntry }) return
        viewModelScope.launch {
            repository.deleteOrTrash(targets.map { it.path }, permanent)
                .onSuccess { count ->
                    val isTrashFolder = active.currentPath == repository.recycleBinDir.absolutePath
                    toast(if (permanent || isTrashFolder) "Permanently deleted $count item(s)" else "Moved $count item(s) to Recycle Bin")
                    clearSelection(active.side)
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Delete failed") }
        }
    }

    fun restoreFromTrash(entries: List<FileEntry>) {
        viewModelScope.launch {
            repository.restoreFromTrash(entries.map { it.path })
                .onSuccess { count ->
                    toast("Restored $count item(s)")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Restore failed") }
        }
    }

    fun emptyRecycleBin() {
        viewModelScope.launch {
            repository.emptyRecycleBin()
                .onSuccess {
                    toast("Recycle Bin emptied ($it items)")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Failed") }
        }
    }

    fun compressSelected(zipName: String, level: Int = Deflater.DEFAULT_COMPRESSION, explicitEntries: List<FileEntry>? = null) {
        val active = _uiState.value.activePanel
        val targets = explicitEntries ?: active.selectedEntries
        if (targets.isEmpty() || active.isInsideArchive) return
        val safeName = runCatching {
            val withExtension = if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip"
            WorkspaceRepository.requireSafeFileName(withExtension)
        }.getOrElse {
            toast(it.message ?: "Invalid ZIP file name")
            return
        }
        val outPath = File(active.currentPath, safeName).absolutePath
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.compressToZip(targets.map { it.path }, outPath, level)
                .onSuccess { f ->
                    toast("Created ${f.name}")
                    clearSelection(active.side)
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Compression failed") }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun extractAllArchiveToOpposite(archivePath: String) {
        val opposite = _uiState.value.oppositePanel
        if (opposite.isInsideArchive) {
            toast("Choose a local folder as the extraction destination")
            return
        }
        val target = opposite.currentPath
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                repository.extractFromArchive(archivePath, null, target)
                    .onSuccess { count ->
                        toast("Extracted $count file(s) → ${File(target).name}")
                        refreshBothPanels()
                    }
                    .onFailure { toast(it.message ?: "Extract failed") }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun compareSelectedOrPanels() {
        val leftSel = _uiState.value.leftPanel.selectedEntries.filter { !it.isDirectory && !it.isArchiveEntry }
        val rightSel = _uiState.value.rightPanel.selectedEntries.filter { !it.isDirectory && !it.isArchiveEntry }
        val activeSel = _uiState.value.activePanel.selectedEntries.filter { !it.isDirectory && !it.isArchiveEntry }
        when {
            activeSel.size == 2 -> openScreen(AppScreen.DiffViewer(activeSel[0].path, activeSel[1].path))
            leftSel.size == 1 && rightSel.size == 1 -> openScreen(AppScreen.DiffViewer(leftSel[0].path, rightSel[0].path))
            else -> openScreen(AppScreen.FolderCompare)
        }
    }

    fun importUri(uri: Uri) {
        val active = _uiState.value.activePanel
        if (active.isInsideArchive) {
            toast("Exit the archive before importing files")
            return
        }
        val targetDir = active.currentPath
        viewModelScope.launch {
            repository.importContentUri(getApplication<Application>().contentResolver, uri, targetDir)
                .onSuccess { f ->
                    toast("Imported ${f.name}")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Import failed") }
        }
    }

    fun saveTextContentToActivePanel(fileName: String, content: String) {
        val active = _uiState.value.activePanel
        if (active.isInsideArchive) {
            toast("Exit the archive before saving files")
            return
        }
        val dir = active.currentPath
        val safeName = runCatching { WorkspaceRepository.requireSafeFileName(fileName) }
            .getOrElse {
                toast(it.message ?: "Invalid file name")
                return
            }
        val path = File(dir, safeName).absolutePath
        viewModelScope.launch {
            repository.writeTextFile(path, content)
                .onSuccess {
                    toast("Saved $safeName")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "Save failed") }
        }
    }

    // --- Bookmarks ---
    fun toggleBookmark(path: String) {
        val list = repository.getBookmarks().toMutableList()
        val existing = list.find { it.path == path }
        if (existing != null) {
            list.remove(existing)
            toast("Removed bookmark")
        } else {
            val label = File(path).name.ifEmpty { "Root" }
            list.add(BookmarkEntry(UUID.randomUUID().toString(), label, path))
            toast("Bookmarked $label")
        }
        repository.saveBookmarks(list)
        refreshMeta()
    }

    fun removeBookmark(id: String) {
        val list = repository.getBookmarks().filterNot { it.id == id }
        repository.saveBookmarks(list)
        refreshMeta()
    }

    fun clearLogs() {
        repository.clearLogs()
        refreshMeta()
        toast("Operation log cleared")
    }

    // --- Screen Navigation ---
    fun openScreen(screen: AppScreen) {
        _uiState.update { s ->
            s.copy(
                screenStack = s.screenStack + s.currentScreen,
                currentScreen = screen
            )
        }
    }

    fun navigateBack(): Boolean {
        val state = _uiState.value
        if (state.screenStack.isNotEmpty()) {
            val prev = state.screenStack.last()
            _uiState.update {
                it.copy(
                    currentScreen = prev,
                    screenStack = it.screenStack.dropLast(1)
                )
            }
            if (prev is AppScreen.Explorer) refreshBothPanels()
            return true
        }
        if (state.currentScreen != AppScreen.Explorer) {
            _uiState.update { it.copy(currentScreen = AppScreen.Explorer) }
            refreshBothPanels()
            return true
        }
        if (state.activePanel.hasSelection) {
            clearSelection(state.activeSide)
            return true
        }
        return navigateUp(state.activeSide)
    }

    fun switchRootScreen(screen: AppScreen) {
        _uiState.update { it.copy(currentScreen = screen, screenStack = emptyList()) }
        if (screen is AppScreen.Explorer) refreshBothPanels()
    }

    fun extractInstalledApp(app: InstalledAppInfo) {
        val targetDir = File(_uiState.value.activePanel.currentPath)
        if (!repository.canAccessPath(targetDir.absolutePath)) {
            toast("Allow device storage access before extracting to this folder")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            ApkReverseEngine.extractInstalledApk(app, targetDir)
                .onSuccess { out ->
                    repository.appendLog(
                        OperationLogEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), "EXT_APK", "${app.label} → ${out.name}", out.length(), true)
                    )
                    toast("Extracted ${out.name}")
                    refreshBothPanels()
                }
                .onFailure { toast(it.message ?: "APK extract failed") }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun recordLog(action: String, details: String, bytes: Long = 0L, success: Boolean = true) {
        repository.appendLog(OperationLogEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), action, details, bytes, success))
        refreshMeta()
    }

    fun toastExternal(msg: String) = toast(msg)

    private fun getPanel(side: PanelSide): PanelState =
        if (side == PanelSide.LEFT) _uiState.value.leftPanel else _uiState.value.rightPanel

    private fun updatePanel(side: PanelSide, transform: (PanelState) -> PanelState) {
        _uiState.update { s ->
            if (side == PanelSide.LEFT) s.copy(leftPanel = transform(s.leftPanel))
            else s.copy(rightPanel = transform(s.rightPanel))
        }
    }
}
