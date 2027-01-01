package com.example

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.NovaPaneTheme
import com.example.ui.tools.*
import com.example.ui.viewers.*
import com.example.viewmodel.NovaViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: NovaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            NovaPaneTheme(darkTheme = state.darkTheme) {
                NovaPaneApp(
                    viewModel = viewModel,
                    onExitApp = { finishAffinity() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Returning from the all-files-access settings screen must refresh the
        // drawer and the pending storage destination.
        viewModel.refreshStorageAccess()
    }
}

@Composable
private fun NovaPaneApp(
    viewModel: NovaViewModel,
    onExitApp: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val rootPath = viewModel.repository.rootDir.absolutePath
    val extPath = viewModel.repository.externalAppDir?.absolutePath
    val recycleBinPath = viewModel.repository.recycleBinDir.absolutePath
    val deviceStoragePath = viewModel.repository.deviceStorageDir?.absolutePath

    // Modal UI states
    var showCreateDialog by remember { mutableStateOf(false) }
    var showFilterForSide by remember { mutableStateOf<PanelSide?>(null) }
    var showSortForSide by remember { mutableStateOf<PanelSide?>(null) }
    var showSearchForSide by remember { mutableStateOf<PanelSide?>(null) }
    var showPathJumpForSide by remember { mutableStateOf<PanelSide?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var archiveRenameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var archiveDeleteTarget by remember { mutableStateOf<FileEntry?>(null) }
    var showBatchRename by remember { mutableStateOf(false) }
    var compressTargets by remember { mutableStateOf<List<FileEntry>?>(null) }
    var propertiesTarget by remember { mutableStateOf<FileEntry?>(null) }
    var contextMenuTarget by remember { mutableStateOf<Pair<PanelSide, FileEntry>?>(null) }
    var pendingPrivilegedMode by remember { mutableStateOf<PrivilegedMode?>(null) }
    var showTargetProviderConfirm by remember { mutableStateOf(false) }
    var pendingTargetPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTargetLabel by rememberSaveable { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importUri(uri)
    }

    val localStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.addDocumentStorage(uri)
        else viewModel.toastExternal("No local storage selected")
    }

    val targetProviderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val targetPackage = pendingTargetPackage
        val targetLabel = pendingTargetLabel
        pendingTargetPackage = null
        pendingTargetLabel = null
        if (uri != null && targetPackage != null) {
            viewModel.addTargetDocumentStorage(uri, targetPackage, targetLabel)
        } else {
            viewModel.toastExternal("No target-app provider folder selected")
        }
    }

    val context = LocalContext.current
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                viewModel.refreshStorageAccess()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_CHECKING)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    var pendingStoragePath by remember { mutableStateOf<String?>(null) }
    var startupPermissionFlow by rememberSaveable { mutableStateOf(!viewModel.repository.hasStorageAccess()) }
    var startupRequestInFlight by rememberSaveable { mutableStateOf(false) }
    var startupRootPending by rememberSaveable { mutableStateOf(true) }

    fun handleStoragePermissionResult() {
        // Denying all-files access no longer closes the app (MT-like): the
        // user can continue in limited mode (private workspace + SAF grants)
        // and grant access later from the drawer at any time.
        startupRequestInFlight = false
        viewModel.refreshStorageAccess()
        if (viewModel.repository.hasStorageAccess()) {
            startupPermissionFlow = false
        }
    }

    val storageSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        handleStoragePermissionResult()
    }
    val legacyStoragePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        handleStoragePermissionResult()
    }

    fun requestStorageAccess(startup: Boolean = false) {
        startupRequestInFlight = startup
        if (viewModel.repository.hasStorageAccess()) {
            startupRequestInFlight = false
            startupPermissionFlow = false
            viewModel.refreshStorageAccess()
            return
        }
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                if (Environment.isExternalStorageManager()) {
                    startupRequestInFlight = false
                    startupPermissionFlow = false
                    viewModel.refreshStorageAccess()
                    return
                }
                val packageUri = Uri.parse("package:${viewModel.repository.packageName}")
                val intents = listOf(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri),
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                )
                for (intent in intents) {
                    try {
                        storageSettingsLauncher.launch(intent)
                        return
                    } catch (_: ActivityNotFoundException) {
                        // Try the generic system-settings action on devices with
                        // a different settings implementation.
                    }
                }
                startupRequestInFlight = false
                viewModel.toastExternal("Unable to open storage access settings")
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                legacyStoragePermissionsLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
            }
            else -> {
                startupRequestInFlight = false
                viewModel.refreshStorageAccess()
            }
        }
    }

    fun navigateToPlace(path: String) {
        if (!viewModel.repository.canAccessPath(path)) {
            pendingStoragePath = path
            requestStorageAccess()
            return
        }
        viewModel.switchRootScreen(AppScreen.Explorer, refresh = false)
        viewModel.navigatePanel(state.activeSide, path)
    }

    LaunchedEffect(state.storageAccessGranted, state.isInitializing) {
        if (state.storageAccessGranted && !state.isInitializing) {
            startupPermissionFlow = false
            val pendingPath = pendingStoragePath
            if (pendingPath != null) {
                pendingStoragePath = null
                startupRootPending = false
                viewModel.switchRootScreen(AppScreen.Explorer, refresh = false)
                viewModel.navigatePanel(state.activeSide, pendingPath)
            } else if (startupRootPending) {
                // MT Manager opens the primary shared-storage root after access
                // is granted. Keep this as the cold-start destination, while
                // rememberSaveable prevents rotation from forcing it again.
                startupRootPending = false
                val target = deviceStoragePath ?: rootPath
                viewModel.switchRootScreen(AppScreen.Explorer, refresh = false)
                viewModel.navigatePanel(state.activeSide, target)
            }
        }
    }

    LaunchedEffect(Unit) {
        // Do not auto-open system settings on cold start. The first-run gate
        // below explains access and offers "continue without access"; the
        // drawer can request access later at any time.
        if (viewModel.repository.hasStorageAccess()) {
            startupPermissionFlow = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    BackHandler(
        enabled = (startupPermissionFlow && !state.storageAccessGranted) ||
            drawerState.isOpen ||
            state.currentScreen != AppScreen.Explorer ||
            state.activePanel.hasSelection ||
            state.activePanel.isInsideArchive ||
            state.activePanel.searchQuery != null ||
            (state.activePanel.currentPath != rootPath &&
                state.activePanel.currentPath != extPath &&
                (deviceStoragePath == null || state.activePanel.currentPath != deviceStoragePath))
    ) {
        if (startupPermissionFlow && !state.storageAccessGranted) {
            onExitApp()
        } else if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            viewModel.navigateBack()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = state.currentScreen == AppScreen.Explorer,
                drawerContent = {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        NavDrawerContent(
                            recycleBinPath = recycleBinPath,
                            storageStats = state.storageStats,
                            documentStorages = state.documentStorages,
                            storageAccessGranted = state.storageAccessGranted,
                            quickFolders = viewModel.repository.publicStorageDirectories,
                            privilegedEnabled = state.rootBackendEnabled,
                            androidDataPath = deviceStoragePath?.let { "$it/Android/data" },
                            darkTheme = state.darkTheme,
                            onNavigatePlace = ::navigateToPlace,
                            onOpenDocumentStorage = viewModel::openDocumentStorage,
                            onAddLocalStorage = { localStorageLauncher.launch(null) },
                            onRemoveDocumentStorage = viewModel::removeDocumentStorage,
                            onRequestStorageAccess = { requestStorageAccess() },
                            onRefreshStorage = viewModel::refreshStorageAccess,
                            onOpenScreen = viewModel::openScreen,
                            onToggleTheme = viewModel::toggleDarkTheme,
                            onCloseDrawer = { scope.launch { drawerState.close() } }
                        )
                    }
                }
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    when (val screen = state.currentScreen) {
                is AppScreen.Explorer -> {
                    DualPanelExplorerScreen(
                        state = state,
                        rootPath = rootPath,
                        extPath = extPath,
                        deviceStoragePath = deviceStoragePath,
                        recycleBinPath = recycleBinPath,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onSelectPanel = viewModel::setActivePanel,
                        onRefresh = viewModel::refreshBothPanels,
                        onOpenSearch = { side -> showSearchForSide = side },
                        onOpenPathJump = { side -> showPathJumpForSide = side },
                        onSelectAll = viewModel::selectAll,
                        onClearSelection = viewModel::clearSelection,
                        onInvertSelection = viewModel::invertSelection,
                        onSelectSameType = viewModel::selectSameType,
                        onToggleDualPanel = {
                            viewModel.setSplitMode(
                                if (state.splitMode == SplitLayoutMode.SINGLE) SplitLayoutMode.VERTICAL else SplitLayoutMode.SINGLE
                            )
                        },
                        onOpenFilter = { side -> showFilterForSide = side },
                        onOpenSort = { side -> showSortForSide = side },
                        onToggleHidden = viewModel::toggleShowHidden,
                        onToggleBookmark = viewModel::toggleBookmark,
                        onOpenBookmarks = { viewModel.openScreen(AppScreen.Bookmarks) },
                        onOpenTargetAppProvider = {
                            viewModel.openScreen(AppScreen.TargetAppProvider)
                        },
                        onSetAsHome = viewModel::setAsHome,
                        onSwapPanels = viewModel::swapPanels,
                        onOpenSettings = { viewModel.openScreen(AppScreen.Settings) },
                        onExitApp = onExitApp,
                        onOpenImport = { importLauncher.launch(arrayOf("*/*")) },
                        onNavigateUp = { side -> viewModel.navigateUp(side) },
                        onHistoryBack = viewModel::navigateHistoryBack,
                        onHistoryForward = viewModel::navigateHistoryForward,
                        onSyncOpposite = viewModel::syncOppositeToActive,
                        onOpenCreateDialog = { showCreateDialog = true },
                        onEntryClick = viewModel::onEntryClick,
                        onEntryLongClick = { side, entry ->
                            viewModel.setActivePanel(side)
                            contextMenuTarget = side to entry
                        },
                        onToggleSelect = viewModel::toggleSelection,
                        onUpdateSplitRatio = viewModel::updateSplitRatio,
                        onCopyToOpposite = { viewModel.initiateCopyOrMoveToOpposite(isMove = false) },
                        onMoveToOpposite = { viewModel.initiateCopyOrMoveToOpposite(isMove = true) },
                        onRenameSingle = { entry -> renameTarget = entry },
                        onBatchRename = { showBatchRename = true },
                        onCompressSelected = {
                            val sel = state.activePanel.selectedEntries
                            if (sel.isNotEmpty()) compressTargets = sel
                        },
                        onCompareSelected = viewModel::compareSelectedOrPanels,
                        onDeleteSelected = { viewModel.deleteSelected() },
                        onRestoreSelected = { viewModel.restoreFromTrash(state.activePanel.selectedEntries) },
                        onEmptyRecycleBin = viewModel::emptyRecycleBin,
                        onExtractArchiveAll = viewModel::extractAllArchiveToOpposite,
                        onInspectArchive = { path, name ->
                            viewModel.openScreen(AppScreen.ArchiveInspector(path, name))
                        }
                    )
                }

                is AppScreen.AppManager -> {
                    AppManagerScreen(
                        showBack = true,
                        onBack = { viewModel.navigateBack() },
                        onExtractApk = viewModel::extractInstalledApp,
                        onInspectInApkLab = { apkPath ->
                            viewModel.openScreen(AppScreen.ApkLab(apkPath))
                        },
                        onBrowseApkEntries = { apkPath ->
                            viewModel.switchRootScreen(AppScreen.Explorer, refresh = false)
                            viewModel.openArchiveInPanel(state.activeSide, apkPath, "")
                        }
                    )
                }

                is AppScreen.ApkLab -> {
                    ApkLabScreen(
                        prefillPath = screen.prefillPath,
                        workspaceDir = rootPath,
                        activePanelDir = state.activePanel.currentPath,
                        onBack = { viewModel.navigateBack() },
                        onOpenInEditor = { path, name ->
                            viewModel.openScreen(AppScreen.TextEditor(path, displayName = name))
                        },
                        onOpenAppManager = { viewModel.openScreen(AppScreen.AppManager) },
                        onOpenSmaliRef = { viewModel.openScreen(AppScreen.SmaliRef) },
                        onRecordLog = { act, det, bytes -> viewModel.recordLog(act, det, bytes) },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.ToolsHub -> {
                    ToolsHubScreen(onOpenScreen = viewModel::openScreen)
                }

                is AppScreen.SmaliRef -> {
                    SmaliRefScreen(onBack = { viewModel.navigateBack() })
                }

                is AppScreen.SvgVectorTool -> {
                    SvgVectorToolScreen(
                        onBack = { viewModel.navigateBack() },
                        onSaveXml = viewModel::saveTextContentToActivePanel,
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.PdfTool -> {
                    PdfToolScreen(
                        prefillPath = screen.prefillPath,
                        workspaceDir = rootPath,
                        activePanelDir = state.activePanel.currentPath,
                        onBack = { viewModel.navigateBack() },
                        onRecordLog = { act, det, bytes -> viewModel.recordLog(act, det, bytes) },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.TextEditor -> {
                    TextEditorScreen(
                        filePath = screen.filePath,
                        archiveFilePath = screen.archiveFilePath,
                        archiveEntryPath = screen.archiveEntryPath,
                        displayName = screen.displayName,
                        repository = viewModel.repository,
                        onBack = { viewModel.navigateBack() },
                        onOpenHex = {
                            viewModel.openScreen(
                                AppScreen.HexViewer(
                                    screen.filePath,
                                    screen.archiveFilePath,
                                    screen.archiveEntryPath,
                                    screen.displayName
                                )
                            )
                        },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.HexViewer -> {
                    HexViewerScreen(
                        filePath = screen.filePath,
                        archiveFilePath = screen.archiveFilePath,
                        archiveEntryPath = screen.archiveEntryPath,
                        displayName = screen.displayName,
                        repository = viewModel.repository,
                        onBack = { viewModel.navigateBack() },
                        onOpenAsText = {
                            viewModel.openScreen(
                                AppScreen.TextEditor(
                                    screen.filePath,
                                    screen.archiveFilePath,
                                    screen.archiveEntryPath,
                                    screen.displayName
                                )
                            )
                        }
                    )
                }

                is AppScreen.SqliteViewer -> {
                    SqliteViewerScreen(
                        filePath = screen.filePath,
                        displayName = screen.displayName,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.ImageViewer -> {
                    ImageViewerScreen(
                        filePath = screen.filePath,
                        displayName = screen.displayName,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.AudioPlayer -> {
                    AudioPlayerScreen(
                        filePath = screen.filePath,
                        displayName = screen.displayName,
                        playlistPaths = screen.playlistPaths,
                        playlistNames = screen.playlistNames,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.VideoPlayer -> {
                    VideoPlayerScreen(
                        filePath = screen.filePath,
                        displayName = screen.displayName,
                        playlistPaths = screen.playlistPaths,
                        playlistNames = screen.playlistNames,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.ArchiveInspector -> {
                    ArchiveInspectorScreen(
                        filePath = screen.filePath,
                        displayName = screen.displayName,
                        onBack = { viewModel.navigateBack() },
                        onExtractAll = viewModel::extractAllArchiveToOpposite,
                        onBrowseEntries = { path ->
                            viewModel.switchRootScreen(AppScreen.Explorer, refresh = false)
                            viewModel.openArchiveInPanel(state.activeSide, path, "")
                        }
                    )
                }

                is AppScreen.DiffViewer -> {
                    DiffViewerScreen(
                        initialLeftPath = screen.leftPath,
                        initialRightPath = screen.rightPath,
                        repository = viewModel.repository,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.Toolbox -> {
                    ToolboxScreen(
                        initialTab = screen.initialTab,
                        prefillFilePath = screen.prefillFilePath,
                        onBack = { viewModel.navigateBack() },
                        onSaveJsonToPanel = viewModel::saveTextContentToActivePanel,
                        onOpenHttpTester = { viewModel.openScreen(AppScreen.HttpTester) },
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.HttpTester -> {
                    HttpTesterScreen(
                        onBack = { viewModel.navigateBack() },
                        onSaveResponse = viewModel::saveTextContentToActivePanel,
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }

                is AppScreen.FolderCompare -> {
                    FolderCompareScreen(
                        leftPath = state.leftPanel.currentPath,
                        rightPath = state.rightPanel.currentPath,
                        onBack = { viewModel.navigateBack() },
                        onOpenDiff = { l, r -> viewModel.openScreen(AppScreen.DiffViewer(l, r)) }
                    )
                }

                is AppScreen.Bookmarks -> {
                    BookmarksScreen(
                        bookmarks = state.bookmarks,
                        onBack = { viewModel.navigateBack() },
                        onOpenBookmark = viewModel::openBookmark,
                        onRemoveBookmark = viewModel::removeBookmark
                    )
                }

                is AppScreen.TargetAppProvider -> {
                    TargetAppProviderScreen(
                        documentStorages = state.documentStorages,
                        onBack = { viewModel.navigateBack() },
                        onOpenStorage = viewModel::openDocumentStorage,
                        onOpenApp = { packageName ->
                            runCatching {
                                val intent = context.packageManager.getLaunchIntentForPackage(packageName)
                                    ?: throw ActivityNotFoundException("No launch intent")
                                context.startActivity(intent)
                            }.onFailure {
                                viewModel.toastExternal("Cannot open $packageName; install or enable its provider first")
                            }
                        },
                        onChooseProvider = { packageName, label ->
                            pendingTargetPackage = packageName
                            pendingTargetLabel = label
                            showTargetProviderConfirm = true
                        }
                    )
                }

                is AppScreen.DocumentStorage -> {
                    DocumentStorageScreen(
                        storage = DocumentStorageEntry(
                            label = screen.title,
                            uri = screen.rootUri,
                            targetPackage = screen.targetPackage,
                            providerAuthority = screen.providerAuthority
                        ),
                        onBack = { viewModel.navigateBack() },
                        onMessage = { message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        },
                        onPlayMedia = { uri, name, isVideo ->
                            viewModel.openScreen(
                                if (isVideo) AppScreen.VideoPlayer(uri, name)
                                else AppScreen.AudioPlayer(uri, name)
                            )
                        }
                    )
                }

                is AppScreen.TaskLog -> {
                    TaskLogScreen(
                        logs = state.logs,
                        onBack = { viewModel.navigateBack() },
                        onClear = viewModel::clearLogs
                    )
                }

                is AppScreen.DeviceInfo -> {
                    DeviceInfoScreen(
                        storageStats = state.storageStats,
                        onBack = { viewModel.navigateBack() }
                    )
                }

                is AppScreen.Settings -> {
                    SettingsScreen(
                        darkTheme = state.darkTheme,
                        showHidden = state.showHidden,
                        showPermissions = state.showPermissions,
                        compactDensity = state.compactDensity,
                        splitMode = state.splitMode,
                        privilegedMode = state.privilegedMode,
                        privilegedChecking = state.rootBackendChecking,
                        onToggleDark = viewModel::toggleDarkTheme,
                        onToggleHidden = viewModel::toggleShowHidden,
                        onTogglePermissions = viewModel::toggleShowPermissions,
                        onToggleCompact = viewModel::toggleCompactDensity,
                        onSelectSplitMode = viewModel::setSplitMode,
                        onSelectPrivilegedMode = { mode ->
                            if (mode == PrivilegedMode.NONE) viewModel.disableRootBackend()
                            else pendingPrivilegedMode = mode
                        },
                        onBack = { viewModel.navigateBack() }
                    )
                }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp, start = 16.dp, end = 16.dp)
        )

        if (startupPermissionFlow && !state.storageAccessGranted) {
            StoragePermissionGate(
                onAllow = { requestStorageAccess(startup = true) },
                onExit = { startupPermissionFlow = false }
            )
        } else if (state.isInitializing) {
            StartupLoadingScreen()
        }
    }

    // --- Dialogs & Bottom Sheets ---
    if (showTargetProviderConfirm) {
        AlertDialog(
            onDismissRequest = {
                showTargetProviderConfirm = false
                pendingTargetPackage = null
                pendingTargetLabel = null
            },
            title = { Text("Grant target-app provider access?") },
            text = {
                Text(
                    "Choose a folder exposed by ${pendingTargetLabel ?: "the target app"} " +
                        "(${pendingTargetPackage ?: "unknown package"}). Android must show and grant its DocumentsProvider. " +
                        "NovaPane will verify the provider owner before saving it; this does not bypass private-app permissions."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showTargetProviderConfirm = false
                    if (pendingTargetPackage != null) targetProviderLauncher.launch(null)
                }) { Text("Choose provider folder") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showTargetProviderConfirm = false
                    pendingTargetPackage = null
                    pendingTargetLabel = null
                }) { Text("Cancel") }
            }
        )
    }

    pendingPrivilegedMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { pendingPrivilegedMode = null },
            title = { Text("Enable privileged backend?") },
            text = {
                Text(
                    when (mode) {
                        PrivilegedMode.ROOT ->
                            "This requests su access for protected directories such as Android/data, /data and /system. " +
                                "The backend stays disabled unless su verification succeeds. Other apps' private /data/user/0 still requires root or a target-app DocumentsProvider."
                        PrivilegedMode.SHIZUKU ->
                            "This uses the Shizuku app's shell identity (UID 2000) — no root needed — for protected directories such as Android/data. " +
                                "Make sure Shizuku is already running (started via wireless debugging or root), then NovaPane will ask Shizuku to authorise it. " +
                                "The backend stays disabled unless verification succeeds."
                        PrivilegedMode.NONE -> "Privileged access will be turned off."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPrivilegedMode = null
                    viewModel.enablePrivilegedBackend(mode)
                }) { Text("Verify and enable") }
            },
            dismissButton = {
                TextButton(onClick = { pendingPrivilegedMode = null }) { Text("Cancel") }
            }
        )
    }

    if (showCreateDialog) {
        CreateEntryDialog(
            onDismiss = { showCreateDialog = false },
            onCreateFolder = viewModel::createFolder,
            onCreateFile = viewModel::createFile
        )
    }

    showFilterForSide?.let { side ->
        val p = if (side == PanelSide.LEFT) state.leftPanel else state.rightPanel
        FilterOptionsDialog(
            currentFilter = p.filter,
            currentQuery = p.textFilter,
            onDismiss = { showFilterForSide = null },
            onApply = { filter, query -> viewModel.setFilter(side, filter, query) }
        )
    }

    showSortForSide?.let { side ->
        val p = if (side == PanelSide.LEFT) state.leftPanel else state.rightPanel
        SortOptionsDialog(
            currentField = p.sortField,
            currentOrder = p.sortOrder,
            onDismiss = { showSortForSide = null },
            onApply = { f, o -> viewModel.setSort(side, f, o) }
        )
    }

    showSearchForSide?.let { side ->
        SearchDialog(
            onDismiss = { showSearchForSide = null },
            onSearch = { q, c, r, cs -> viewModel.runSearch(side, q, c, r, cs) }
        )
    }

    showPathJumpForSide?.let { side ->
        val panel = if (side == PanelSide.LEFT) state.leftPanel else state.rightPanel
        PathJumpDialog(
            currentPath = if (panel.isInsideArchive) panel.archiveFilePath.orEmpty() else panel.currentPath,
            onDismiss = { showPathJumpForSide = null },
            onApply = { path ->
                viewModel.setActivePanel(side)
                navigateToPlace(path)
            }
        )
    }

    archiveRenameTarget?.let { entry ->
        ArchiveEntryMoveDialog(
            entry = entry,
            onDismiss = { archiveRenameTarget = null },
            onConfirm = { target -> viewModel.moveArchiveEntry(entry, target) }
        )
    }

    archiveDeleteTarget?.let { entry ->
        ArchiveEntryDeleteDialog(
            entry = entry,
            onDismiss = { archiveDeleteTarget = null },
            onConfirm = { viewModel.deleteArchiveEntry(entry) }
        )
    }

    renameTarget?.let { entry ->
        RenameDialog(
            currentName = entry.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName -> viewModel.renameEntry(entry.path, newName) }
        )
    }

    if (showBatchRename) {
        val entries = state.activePanel.selectedEntries
        if (entries.isNotEmpty()) {
            BatchRenameDialog(
                entries = entries,
                onDismiss = { showBatchRename = false },
                onApply = viewModel::executeBatchRename
            )
        } else {
            showBatchRename = false
        }
    }

    compressTargets?.let { targets ->
        val defaultName = if (targets.size == 1) "${targets.first().name.substringBeforeLast('.')}.zip" else "archive.zip"
        CompressDialog(
            defaultName = defaultName,
            sourceCount = targets.size,
            onDismiss = { compressTargets = null },
            onConfirm = { name, level -> viewModel.compressSelected(name, level, targets) }
        )
    }

    propertiesTarget?.let { entry ->
        FilePropertiesDialog(entry = entry, onDismiss = { propertiesTarget = null })
    }

    state.pendingConflict?.let { conflict ->
        ConflictDialog(conflict = conflict, onResolve = viewModel::resolveConflict)
    }

    contextMenuTarget?.let { (side, entry) ->
        val oppositeLabel = if (side == PanelSide.LEFT) "Right" else "Left"
        val isTrash = (if (side == PanelSide.LEFT) state.leftPanel else state.rightPanel).currentPath == recycleBinPath
        EntryContextMenuSheet(
            entry = entry,
            oppositeLabel = oppositeLabel,
            isInRecycleBin = isTrash,
            onDismiss = { contextMenuTarget = null },
            onOpenAsText = {
                viewModel.openScreen(AppScreen.TextEditor(entry.path, entry.archiveFilePath, entry.archiveEntryPath, entry.name))
            },
            onOpenAsHex = {
                viewModel.openScreen(AppScreen.HexViewer(entry.path, entry.archiveFilePath, entry.archiveEntryPath, entry.name))
            },
            onOpenAsSqlite = { viewModel.openScreen(AppScreen.SqliteViewer(entry.path, entry.name)) },
            onPlayMedia = {
                viewModel.openScreen(
                    if (entry.category == FileCategory.VIDEO) AppScreen.VideoPlayer(entry.path, entry.name)
                    else AppScreen.AudioPlayer(entry.path, entry.name)
                )
            },
            onInspectArchive = { viewModel.openScreen(AppScreen.ArchiveInspector(entry.path, entry.name)) },
            onOpenApkLab = { viewModel.openScreen(AppScreen.ApkLab(entry.path)) },
            onExtractArchive = {
                if (entry.isArchiveEntry) viewModel.initiateCopyOrMoveToOpposite(false, listOf(entry))
                else viewModel.extractAllArchiveToOpposite(entry.path)
            },
            onCopyToOpposite = { viewModel.initiateCopyOrMoveToOpposite(false, listOf(entry)) },
            onMoveToOpposite = { viewModel.initiateCopyOrMoveToOpposite(true, listOf(entry)) },
            onRenameArchiveEntry = { archiveRenameTarget = entry },
            onDeleteArchiveEntry = { archiveDeleteTarget = entry },
            onRename = { renameTarget = entry },
            onCompress = { compressTargets = listOf(entry) },
            onHashCheck = { viewModel.openScreen(AppScreen.Toolbox(ToolboxTab.HASH_FILE, entry.path)) },
            onProperties = { propertiesTarget = entry },
            onDelete = { viewModel.deleteSelected(explicitEntries = listOf(entry)) },
            onRestore = { viewModel.restoreFromTrash(listOf(entry)) }
        )
    }
}