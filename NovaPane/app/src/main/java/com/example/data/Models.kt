package com.example.data

enum class PanelSide { LEFT, RIGHT }

enum class SplitLayoutMode { VERTICAL, HORIZONTAL, SINGLE }

enum class SortField { NAME, SIZE, DATE, EXTENSION }

enum class SortOrder { ASC, DESC }

enum class FileCategory {
    FOLDER,
    APK,
    ARCHIVE,
    CODE,
    DATABASE,
    IMAGE,
    AUDIO,
    VIDEO,
    PDF,
    TEXT,
    BINARY
}

data class FileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val permissions: String,
    val childCount: Int? = null,
    val isHidden: Boolean = name.startsWith("."),
    val isArchiveEntry: Boolean = false,
    val archiveFilePath: String? = null,
    val archiveEntryPath: String? = null,
    val compressedSize: Long = -1L,
    val originalPathForTrash: String? = null
) {
    val extension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()

    val category: FileCategory
        get() = when {
            isDirectory -> FileCategory.FOLDER
            extension in setOf("apk", "apks", "xapk", "aab") -> FileCategory.APK
            extension in setOf("zip", "jar", "rar", "7z", "tar", "gz", "bz2", "xz") -> FileCategory.ARCHIVE
            extension in setOf(
                "kt", "java", "xml", "json", "smali", "py", "js", "ts", "html", "css",
                "c", "cpp", "h", "sh", "gradle", "kts", "sql", "yaml", "yml", "properties", "toml"
            ) -> FileCategory.CODE
            extension in setOf("db", "sqlite", "sqlite3") -> FileCategory.DATABASE
            extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "ico") -> FileCategory.IMAGE
            extension in setOf("mp3", "wav", "ogg", "m4a", "flac", "aac") -> FileCategory.AUDIO
            extension in setOf("mp4", "mkv", "avi", "mov", "webm") -> FileCategory.VIDEO
            extension == "pdf" -> FileCategory.PDF
            extension in setOf("txt", "md", "log", "csv", "ini", "conf", "cfg", "bak", "env") -> FileCategory.TEXT
            extension in setOf("dex", "so", "bin", "arsc", "dat", "class", "o") -> FileCategory.BINARY
            else -> FileCategory.TEXT
        }

    val isBrowsableArchive: Boolean
        get() = !isDirectory && !isArchiveEntry && extension in setOf("zip", "apk", "jar", "apks", "xapk", "aab")

    val uniqueKey: String
        get() = if (isArchiveEntry) "zip://${archiveFilePath}!/${archiveEntryPath}" else path
}

enum class PanelFilter(val label: String) {
    ALL("All"),
    FOLDERS("Folders only"),
    ARCHIVES("APK & Archives"),
    CODE("Code & Config"),
    MEDIA("Images & Media"),
    DATABASE("Databases"),
    TEXT("Documents & Text")
}

data class PanelState(
    val side: PanelSide,
    val currentPath: String,
    val archiveFilePath: String? = null,
    val archiveInternalPath: String = "",
    val entries: List<FileEntry> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val filter: PanelFilter = PanelFilter.ALL,
    val textFilter: String = "",
    val history: List<String> = listOf(currentPath),
    val historyIndex: Int = 0,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val searchQuery: String? = null,
    val isContentSearch: Boolean = false,
    val scrollIndex: Int = 0,
    val highlightedEntryPath: String? = null,
    val folderTransitionCue: FolderTransitionCue? = null
) {
    val isInsideArchive: Boolean get() = archiveFilePath != null
    val hasSelection: Boolean get() = selectedKeys.isNotEmpty()
    val canGoBack: Boolean get() = historyIndex > 0
    val canGoForward: Boolean get() = historyIndex < history.lastIndex
    val selectedEntries: List<FileEntry> get() = entries.filter { it.uniqueKey in selectedKeys }
    val filteredEntries: List<FileEntry>
        get() {
            val categoryEntries = when (filter) {
                PanelFilter.ALL -> entries
                PanelFilter.FOLDERS -> entries.filter { it.isDirectory }
                PanelFilter.ARCHIVES -> entries.filter { it.isDirectory || it.category == FileCategory.APK || it.category == FileCategory.ARCHIVE }
                PanelFilter.CODE -> entries.filter { it.isDirectory || it.category == FileCategory.CODE }
                PanelFilter.MEDIA -> entries.filter { it.isDirectory || it.category == FileCategory.IMAGE || it.category == FileCategory.AUDIO || it.category == FileCategory.VIDEO }
                PanelFilter.DATABASE -> entries.filter { it.isDirectory || it.category == FileCategory.DATABASE }
                PanelFilter.TEXT -> entries.filter { it.isDirectory || it.category == FileCategory.TEXT || it.category == FileCategory.PDF }
            }
            return categoryEntries.filter { NameFilter.matches(it.name, textFilter) }
        }
}

data class BookmarkEntry(
    val id: String,
    val label: String,
    val path: String
)

/** A user-granted DocumentsProvider root, persisted as a content URI. */
data class DocumentStorageEntry(
    val label: String,
    val uri: String,
    val targetPackage: String? = null,
    val providerAuthority: String? = null
)

/** A short, non-blocking indication of a folder transition in one panel. */
data class FolderTransitionCue(
    val id: Long,
    val fromPath: String,
    val toPath: String,
    val entering: Boolean
)

data class OperationLogEntry(
    val id: String,
    val timestampMs: Long,
    val action: String,
    val details: String,
    val bytesProcessed: Long = 0L,
    val success: Boolean = true
)

data class RecycleMetadata(
    val trashName: String,
    val originalPath: String,
    val deletedAtMs: Long,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

data class ArchiveInfo(
    val path: String,
    val fileName: String,
    val fileSize: Long,
    val totalEntries: Int,
    val totalUncompressed: Long,
    val totalCompressed: Long,
    val dexFiles: List<String>,
    val nativeAbis: List<String>,
    val metaInfFiles: List<String>,
    val resCount: Int,
    val assetCount: Int,
    val hasManifest: Boolean,
    val hasResourcesArsc: Boolean,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val permissions: List<String> = emptyList(),
    val activities: List<String> = emptyList(),
    val topEntries: List<ArchiveItem> = emptyList()
)

data class ArchiveItem(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val crc: Long
)

enum class DiffType { SAME, ADDED, REMOVED }

data class DiffLine(
    val leftLineNo: Int?,
    val rightLineNo: Int?,
    val content: String,
    val type: DiffType
)

enum class CompareStatus { SAME, MODIFIED, ONLY_LEFT, ONLY_RIGHT }

data class FolderCompareItem(
    val relativeName: String,
    val isDirectory: Boolean,
    val leftEntry: FileEntry?,
    val rightEntry: FileEntry?,
    val status: CompareStatus
)

data class SqliteTableInfo(
    val name: String,
    val rowCount: Int,
    val columns: List<SqliteColumnInfo>
)

data class SqliteColumnInfo(
    val name: String,
    val type: String,
    val isPrimaryKey: Boolean
)

data class SqliteQueryResult(
    val columns: List<String>,
    val rows: List<List<String>>,
    val message: String,
    val isError: Boolean = false
)

data class HttpResponseData(
    val statusCode: Int,
    val statusMessage: String,
    val durationMs: Long,
    val headers: List<Pair<String, String>>,
    val body: String,
    val sizeBytes: Long,
    val isError: Boolean = false
)

/** Physical storage device kinds NovaPane can browse in its Local section. */
enum class StorageKind { INTERNAL, SD_CARD, USB, APP_PRIVATE, SYSTEM_ROOT }

data class StorageStats(
    val label: String,
    val path: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val kind: StorageKind = StorageKind.INTERNAL,
    val removable: Boolean = false,
    val description: String? = null,
    val uuid: String? = null
)

/** How NovaPane reaches protected paths such as `Android/data`. */
enum class PrivilegedMode { NONE, ROOT, SHIZUKU }

enum class ConflictAction { OVERWRITE, SKIP, KEEP_BOTH }

data class PendingConflict(
    val sourcePaths: List<String>,
    val targetDir: String,
    val isMove: Boolean,
    val collidingNames: List<String>
)

enum class ToolboxTab { ENCODING, HASH_FILE, JSON, REGEX, COLOR }

sealed class AppScreen {
    data object Explorer : AppScreen()
    data class TextEditor(
        val filePath: String,
        val archiveFilePath: String? = null,
        val archiveEntryPath: String? = null,
        val displayName: String
    ) : AppScreen()
    data class HexViewer(
        val filePath: String,
        val archiveFilePath: String? = null,
        val archiveEntryPath: String? = null,
        val displayName: String
    ) : AppScreen()
    data class SqliteViewer(val filePath: String, val displayName: String) : AppScreen()
    data class ImageViewer(val filePath: String, val displayName: String) : AppScreen()
    data class AudioPlayer(
        val filePath: String,
        val displayName: String,
        val playlistPaths: List<String> = emptyList(),
        val playlistNames: List<String> = emptyList()
    ) : AppScreen()

    data class VideoPlayer(
        val filePath: String,
        val displayName: String,
        val playlistPaths: List<String> = emptyList(),
        val playlistNames: List<String> = emptyList()
    ) : AppScreen()
    data class ArchiveInspector(val filePath: String, val displayName: String) : AppScreen()
    data class DiffViewer(val leftPath: String, val rightPath: String) : AppScreen()
    data class Toolbox(val initialTab: ToolboxTab = ToolboxTab.ENCODING, val prefillFilePath: String? = null) : AppScreen()
    data object HttpTester : AppScreen()
    data object FolderCompare : AppScreen()
    data object TaskLog : AppScreen()
    data object DeviceInfo : AppScreen()
    data object Bookmarks : AppScreen()
    data class DocumentStorage(
        val rootUri: String,
        val title: String,
        val targetPackage: String? = null,
        val providerAuthority: String? = null
    ) : AppScreen()
    data object TargetAppProvider : AppScreen()
    data object Settings : AppScreen()
    data object AppManager : AppScreen()
    data class ApkLab(val prefillPath: String? = null) : AppScreen()
    data object SmaliRef : AppScreen()
    data object SvgVectorTool : AppScreen()
    data class PdfTool(val prefillPath: String? = null) : AppScreen()
    data object ToolsHub : AppScreen()
}
