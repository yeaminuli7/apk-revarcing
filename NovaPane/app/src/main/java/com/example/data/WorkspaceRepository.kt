package com.example.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class WorkspaceRepository(private val context: Context) {

    private val rootShell = RootShellRepository(context)

    val rootBackendEnabled: Boolean get() = rootShell.enabled

    companion object {
        /** Returns a single safe file name, rejecting paths and traversal sequences. */
        fun requireSafeFileName(name: String): String {
            val value = name.trim()
            require(value.isNotEmpty()) { "File name cannot be empty" }
            require(value != "." && value != "..") { "Invalid file name" }
            require(!value.contains('/') && !value.contains('\\')) {
                "Use a file name, not a path"
            }
            require(!value.contains('\u0000')) { "File name contains an invalid character" }
            return value
        }

        fun childFile(parent: File, name: String): File =
            File(parent, requireSafeFileName(name))
    }

    val rootDir: File = File(context.filesDir, "workspace").apply { mkdirs() }
    val recycleBinDir: File = File(rootDir, ".recycle_bin").apply { mkdirs() }
    val externalAppDir: File? = context.getExternalFilesDir(null)?.apply { mkdirs() }
    val packageName: String = context.packageName

    /** Shared storage is exposed only after the user grants the appropriate access. */
    val deviceStorageDir: File? = run {
        val state = Environment.getExternalStorageState()
        if (state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY) {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory()
        } else null
    }
    val publicStorageDirectories: List<File>
        get() = deviceStorageDir?.let { root ->
            listOf(
                File(root, Environment.DIRECTORY_DOWNLOADS),
                File(root, Environment.DIRECTORY_DOCUMENTS),
                File(root, Environment.DIRECTORY_PICTURES),
                File(root, Environment.DIRECTORY_MUSIC),
                File(root, Environment.DIRECTORY_MOVIES),
                File(root, Environment.DIRECTORY_DCIM)
            )
        }.orEmpty()

    private val prefs = context.getSharedPreferences("novapane_prefs", Context.MODE_PRIVATE)

    private val workspaceInitLock = Any()

    @Volatile
    private var workspaceInitialized = false

    /** Runs the optional sample-workspace bootstrap once, off the UI thread. */
    fun ensureWorkspaceInitialized() {
        if (workspaceInitialized) return
        synchronized(workspaceInitLock) {
            if (workspaceInitialized) return
            runCatching { bootstrapWorkspaceIfNeeded() }
                .onFailure { error ->
                    android.util.Log.w("WorkspaceRepository", "Sample workspace initialization failed", error)
                }
            workspaceInitialized = true
        }
    }

    private fun bootstrapWorkspaceIfNeeded() {
        val marker = File(rootDir, ".novapane_initialized")
        if (marker.exists()) return

        val docs = File(rootDir, "Documents").apply { mkdirs() }
        val downloads = File(rootDir, "Download").apply { mkdirs() }
        val projects = File(rootDir, "Projects").apply { mkdirs() }
        val appSrc = File(projects, "sample_app").apply { mkdirs() }
        val scripts = File(rootDir, "Scripts").apply { mkdirs() }
        val archives = File(rootDir, "Archives").apply { mkdirs() }
        File(rootDir, "Media").mkdirs()

        // Helpful real files so every viewer (Text, Code, JSON, XML, Diff, Hex, SQLite, ZIP) works immediately
        File(docs, "README.md").writeText(
            """
            # NovaPane Workspace

            Welcome to **NovaPane**, a dual-panel Android power-user file manager.

            ## Key Capabilities
            - **Dual-Panel Explorer**: Tap either panel header (`L` / `R`) to focus it. Copy or move files straight to the opposite panel in one tap.
            - **Device Storage**: Open the drawer to browse shared storage after granting the Android storage permission.
            - **Archive Browsing**: Tap any `.zip`, `.apk`, or `.jar` to browse entries inside the panel or inspect DEX/manifest details.
            - **Built-in Editors & Viewers**: Syntax-highlighted Code Editor, Hex Dump Inspector, SQLite DB Browser, Image Zoom Viewer, and LCS Diff Viewer.
            - **Developer Toolbox**: Base64 / Hex / Unicode / URL codecs, MD5 / SHA-256 checksums, JSON formatter, Regex tester, and live HTTP client.
            - **Real Recycle Bin**: Deleted items move to `.recycle_bin` with original path metadata so you can restore them anytime.
            - **Zero-Permission Import**: Use **Import** in the bottom bar to bring in real files or media via the Android Storage Access Framework or Photo Picker.
            """.trimIndent()
        )

        val configV1 = """
            {
              "app": "NovaPane",
              "version": "1.0.0",
              "theme": "obsidian-cyan",
              "dualPanel": {
                "defaultMode": "VERTICAL",
                "showHidden": false,
                "showPermissions": true
              },
              "editor": {
                "font": "JetBrains Mono",
                "wordWrap": true,
                "tabSize": 4
              }
            }
        """.trimIndent()
        File(appSrc, "config_v1.json").writeText(configV1)

        val configV2 = """
            {
              "app": "NovaPane",
              "version": "1.1.0",
              "theme": "obsidian-cyan",
              "dualPanel": {
                "defaultMode": "VERTICAL",
                "showHidden": true,
                "showPermissions": true,
                "syncScroll": false
              },
              "editor": {
                "font": "JetBrains Mono",
                "wordWrap": false,
                "tabSize": 2,
                "symbolBar": true
              }
            }
        """.trimIndent()
        File(appSrc, "config_v2.json").writeText(configV2)

        File(appSrc, "AndroidManifest.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="com.example.sampleapp">

                <uses-permission android:name="android.permission.INTERNET" />

                <application
                    android:label="SampleApp"
                    android:allowBackup="true">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )

        File(scripts, "MainActivity.smali").writeText(
            """
            .class public Lcom/example/sampleapp/MainActivity;
            .super Landroidx/activity/ComponentActivity;
            .source "MainActivity.kt"

            # virtual methods
            .method protected onCreate(Landroid/os/Bundle;)V
                .locals 2
                .param p1, "savedInstanceState"    # Landroid/os/Bundle;

                invoke-super {p0, p1}, Landroidx/activity/ComponentActivity;->onCreate(Landroid/os/Bundle;)V
                const-string v0, "NovaPane"
                const-string v1, "Initialized dual-panel workspace"
                invoke-static {v0, v1}, Landroid/util/Log;->d(Ljava/lang/String;Ljava/lang/String;)I
                return-void
            .end method
            """.trimIndent()
        )

        File(scripts, "cleanup.sh").writeText(
            """
            #!/system/bin/sh
            # Inspect workspace disk usage
            WORKSPACE="$1"
            echo "Scanning: ${'$'}WORKSPACE"
            ls -la "${'$'}WORKSPACE"
            """.trimIndent()
        )

        // Create a real SQLite database file for the built-in SQLite Viewer/Editor
        val dbFile = File(downloads, "inventory.db")
        try {
            val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS packages (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, " +
                    "version TEXT, " +
                    "size_kb INTEGER, " +
                    "status TEXT)"
            )
            db.execSQL("INSERT INTO packages (name, version, size_kb, status) VALUES ('com.novapane.core', '1.0.0', 2480, 'verified')")
            db.execSQL("INSERT INTO packages (name, version, size_kb, status) VALUES ('com.novapane.hex', '0.9.4', 512, 'active')")
            db.execSQL("INSERT INTO packages (name, version, size_kb, status) VALUES ('com.novapane.sqlite', '1.2.1', 890, 'active')")
            db.execSQL("INSERT INTO packages (name, version, size_kb, status) VALUES ('com.novapane.http', '2.0.3', 1340, 'beta')")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS notes (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "title TEXT, " +
                    "tag TEXT, " +
                    "created_at TEXT)"
            )
            db.execSQL("INSERT INTO notes (title, tag, created_at) VALUES ('Inspect manifest permissions', 'audit', '2026-12-27')")
            db.execSQL("INSERT INTO notes (title, tag, created_at) VALUES ('Compare config_v1 vs v2', 'diff', '2026-12-27')")
            db.close()
        } catch (_: Exception) {
        }

        // Create a real ZIP archive containing nested folders & files
        val sampleZip = File(archives, "sample_bundle.zip")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(sampleZip))).use { zos ->
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)
                val entries = listOf(
                    "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\nCreated-By: NovaPane Archiver\n",
                    "AndroidManifest.xml" to File(appSrc, "AndroidManifest.xml").readText(),
                    "res/values/strings.xml" to "<resources>\n    <string name=\"app_name\">SampleBundle</string>\n</resources>\n",
                    "assets/build_info.json" to "{\n  \"bundle\": \"sample_bundle\",\n  \"format\": \"zip\",\n  \"verified\": true\n}\n"
                )
                entries.forEach { (name, content) ->
                    val entry = ZipEntry(name)
                    zos.putNextEntry(entry)
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
        } catch (_: Exception) {
        }

        marker.writeText("ok")
        appendLog(
            OperationLogEntry(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                action = "INIT",
                details = "Workspace initialized with sample configs, SQLite DB & ZIP archive",
                bytesProcessed = 0L,
                success = true
            )
        )
    }

    suspend fun listDirectory(
        dirPath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        ensureWorkspaceInitialized()
        runCatching {
            ensureStorageAccess(dirPath)
            if (rootBackendEnabled && isPrivilegedPath(dirPath)) {
                val entries = rootShell.listDirectory(dirPath, showHidden).getOrThrow()
                return@runCatching sortEntries(entries, sortField, sortOrder)
            }
            val dir = File(dirPath)
            if (!dir.exists() || !dir.isDirectory) {
                throw IllegalStateException("Directory not accessible: $dirPath")
            }
            val trashMetaMap = if (dir.absolutePath == recycleBinDir.absolutePath) {
                getRecycleMetadata().associateBy { it.trashName }
            } else emptyMap()

            val children = dir.listFiles()?.toList()
                ?: throw IllegalStateException("Cannot read folder: $dirPath")
            val entries = children
                .filter { file ->
                    if (file.name == ".novapane_initialized") return@filter false
                    showHidden || !file.name.startsWith(".") || file.absolutePath == recycleBinDir.absolutePath
                }
                .map { file ->
                    val meta = trashMetaMap[file.name]
                    file.toFileEntry(originalPathForTrash = meta?.originalPath)
                }
            sortEntries(entries, sortField, sortOrder)
        }
    }

    suspend fun listArchiveEntries(
        archivePath: String,
        internalPath: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        ensureWorkspaceInitialized()
        runCatching {
            ensureStorageAccess(archivePath)
            val prefix = internalPath.trim('/').let { if (it.isEmpty()) "" else "$it/" }
            val folderMap = mutableMapOf<String, FileEntry>()
            val files = mutableListOf<FileEntry>()
            val archiveFile = File(archivePath)
            val mtime = archiveFile.lastModified()

            ZipFile(archiveFile).use { zip ->
                val enum = zip.entries()
                while (enum.hasMoreElements()) {
                    val entry = enum.nextElement()
                    val name = entry.name.trimStart('/')
                    if (!name.startsWith(prefix) || name == prefix) continue
                    val remainder = name.removePrefix(prefix)
                    val slashIdx = remainder.indexOf('/')
                    if (slashIdx >= 0) {
                        val subDirName = remainder.substring(0, slashIdx)
                        val fullDirPath = "$prefix$subDirName/"
                        if (subDirName.isNotEmpty() && !folderMap.containsKey(subDirName)) {
                            folderMap[subDirName] = FileEntry(
                                name = subDirName,
                                path = fullDirPath,
                                isDirectory = true,
                                sizeBytes = 0L,
                                lastModifiedMs = mtime,
                                permissions = "dr-xr-xr-x",
                                isArchiveEntry = true,
                                archiveFilePath = archivePath,
                                archiveEntryPath = fullDirPath
                            )
                        }
                    } else if (remainder.isNotEmpty()) {
                        files.add(
                            FileEntry(
                                name = remainder,
                                path = name,
                                isDirectory = false,
                                sizeBytes = entry.size.coerceAtLeast(0L),
                                lastModifiedMs = if (entry.time > 0) entry.time else mtime,
                                permissions = "-r--r--r--",
                                isArchiveEntry = true,
                                archiveFilePath = archivePath,
                                archiveEntryPath = name,
                                compressedSize = entry.compressedSize.coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
            sortEntries(folderMap.values + files, sortField, sortOrder)
        }
    }

    private fun sortEntries(
        entries: List<FileEntry>,
        sortField: SortField,
        sortOrder: SortOrder
    ): List<FileEntry> {
        val comparator = when (sortField) {
            SortField.NAME -> compareBy<FileEntry> { it.name.lowercase() }
            SortField.SIZE -> compareBy<FileEntry> { it.sizeBytes }.thenBy { it.name.lowercase() }
            SortField.DATE -> compareBy<FileEntry> { it.lastModifiedMs }.thenBy { it.name.lowercase() }
            SortField.EXTENSION -> compareBy<FileEntry> { it.extension }.thenBy { it.name.lowercase() }
        }
        val directed = if (sortOrder == SortOrder.ASC) comparator else comparator.reversed()
        return entries.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.then(directed))
    }

    suspend fun searchFiles(
        rootPath: String,
        query: String,
        contentSearch: Boolean,
        useRegex: Boolean,
        caseSensitive: Boolean
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(rootPath)
            val start = File(rootPath)
            if (!start.exists() || !start.isDirectory) {
                throw IllegalStateException("Directory not accessible: $rootPath")
            }
            val results = mutableListOf<FileEntry>()
            val regex = if (useRegex) {
                val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(query, opts)
            } else null

            start.walkTopDown()
                .onEnter { it.name != ".recycle_bin" || start.absolutePath == recycleBinDir.absolutePath }
                .take(4000)
                .forEach { file ->
                    if (file.absolutePath == start.absolutePath || file.name == ".novapane_initialized") return@forEach
                    val nameMatched = if (regex != null) {
                        regex.containsMatchIn(file.name)
                    } else {
                        file.name.contains(query, ignoreCase = !caseSensitive)
                    }
                    val contentMatched = if (contentSearch && file.isFile && file.length() <= 1_500_000L && !isLikelyBinary(file)) {
                        runCatching {
                            val text = file.readText()
                            if (regex != null) regex.containsMatchIn(text)
                            else text.contains(query, ignoreCase = !caseSensitive)
                        }.getOrDefault(false)
                    } else false

                    if (if (contentSearch) contentMatched else nameMatched) {
                        results.add(file.toFileEntry())
                    }
                }
            results.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
        }
    }

    private fun isLikelyBinary(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext in setOf("png", "jpg", "jpeg", "webp", "gif", "mp3", "mp4", "zip", "apk", "jar", "db", "sqlite", "pdf", "dex", "so")) {
            return true
        }
        return runCatching {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(512)
                val n = fis.read(buf)
                var nulls = 0
                for (i in 0 until n) if (buf[i] == 0.toByte()) nulls++
                nulls > 0
            }
        }.getOrDefault(false)
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(parentPath)
            val target = childFile(File(parentPath), name)
            if (rootBackendEnabled && isPrivilegedPath(parentPath)) {
                val created = rootShell.createFolder(target.absolutePath).getOrThrow()
                appendLog(log("MKDIR", "Created folder ${created.name}"))
                return@runCatching created
            }
            if (target.exists()) throw IllegalStateException("Already exists: ${target.name}")
            if (!target.mkdirs()) throw IllegalStateException("Could not create folder")
            appendLog(log("MKDIR", "Created folder ${target.name}"))
            target
        }
    }

    suspend fun createFile(parentPath: String, name: String, content: String = ""): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(parentPath)
            val target = childFile(File(parentPath), name)
            if (rootBackendEnabled && isPrivilegedPath(parentPath)) {
                val created = rootShell.createFile(target.absolutePath, content).getOrThrow()
                appendLog(log("CREATE", "Created file ${created.name}", created.length()))
                return@runCatching created
            }
            if (target.exists()) throw IllegalStateException("Already exists: ${target.name}")
            target.writeText(content)
            appendLog(log("CREATE", "Created file ${target.name}", target.length()))
            target
        }
    }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(path)
            val src = File(path).canonicalFile
            val protectedRoots = listOfNotNull(
                rootDir.canonicalFile,
                recycleBinDir.canonicalFile,
                externalAppDir?.canonicalFile,
                deviceStorageDir?.canonicalFile
            )
            require(src !in protectedRoots) { "The storage root cannot be renamed" }
            val parent = src.parentFile ?: throw IllegalStateException("Source has no parent folder")
            val dst = childFile(parent, newName)
            if (rootBackendEnabled && isPrivilegedPath(path)) {
                val renamed = rootShell.rename(src.absolutePath, newName).getOrThrow()
                appendLog(log("RENAME", "${src.name} → ${dst.name}"))
                return@runCatching renamed
            }
            if (!src.exists()) throw IllegalStateException("Source missing")
            if (dst.exists()) throw IllegalStateException("Target already exists: ${dst.name}")
            if (!src.renameTo(dst)) throw IllegalStateException("Rename failed")
            appendLog(log("RENAME", "${src.name} → ${dst.name}"))
            dst
        }
    }

    suspend fun findCollisions(sourcePaths: List<String>, targetDir: String): List<String> = withContext(Dispatchers.IO) {
        ensureStorageAccess(targetDir)
        sourcePaths.forEach(::ensureStorageAccess)
        val target = File(targetDir).canonicalFile
        if (rootBackendEnabled && (isPrivilegedPath(targetDir) || sourcePaths.any(::isPrivilegedPath))) {
            return@withContext sourcePaths.mapNotNull { sp ->
                val src = File(sp).canonicalFile
                val destination = File(target, src.name)
                val exists = rootShell.pathExists(destination.absolutePath).getOrThrow()
                if (exists && destination.canonicalFile != src) src.name else null
            }
        }
        sourcePaths.mapNotNull { sp ->
            val src = File(sp).canonicalFile
            val destination = File(target, src.name)
            if (destination.exists() && destination.canonicalFile != src) src.name else null
        }
    }

    suspend fun copyOrMove(
        sourcePaths: List<String>,
        targetDir: String,
        isMove: Boolean,
        conflictAction: ConflictAction = ConflictAction.KEEP_BOTH
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(targetDir)
            sourcePaths.forEach(::ensureStorageAccess)
            val protectedSources = listOfNotNull(
                rootDir.canonicalFile,
                recycleBinDir.canonicalFile,
                externalAppDir?.canonicalFile,
                deviceStorageDir?.canonicalFile
            )
            require(sourcePaths.map { File(it).canonicalFile }.none { it in protectedSources }) {
                "A storage root cannot be moved"
            }
            if (rootBackendEnabled && (isPrivilegedPath(targetDir) || sourcePaths.any(::isPrivilegedPath))) {
                require(sourcePaths.isNotEmpty()) { "Select at least one item" }
                val target = File(targetDir).canonicalFile
                val sources = sourcePaths.map { File(it).canonicalFile }.distinct()
                sources.forEach { source ->
                    require(rootShell.pathExists(source.absolutePath).getOrThrow()) {
                        "Source missing: ${source.name}"
                    }
                    require(source != target) { "Cannot transfer a folder to itself" }
                    require(!target.absolutePath.startsWith(source.absolutePath + File.separator)) {
                        "Cannot transfer a folder into itself"
                    }
                }
                rootShell.ensureDirectory(target.absolutePath).getOrThrow()
                var count = 0
                for (source in sources) {
                    val base = source.name.substringBeforeLast('.')
                    val extension = if (source.name.contains('.')) ".${source.name.substringAfterLast('.')}" else ""
                    var destinationName = source.name
                    var overwrite = false
                    var destination = File(target, destinationName)
                    if (rootShell.pathExists(destination.absolutePath).getOrThrow()) {
                        when (conflictAction) {
                            ConflictAction.SKIP -> continue
                            ConflictAction.OVERWRITE -> overwrite = true
                            ConflictAction.KEEP_BOTH -> {
                                var suffix = 1
                                do {
                                    destinationName = "${base}_copy$suffix$extension"
                                    suffix++
                                    destination = File(target, destinationName)
                                } while (rootShell.pathExists(destination.absolutePath).getOrThrow())
                            }
                        }
                    }
                    require(destination.canonicalFile != source) { "Source and destination are identical" }
                    rootShell.copyOrMove(
                        source.absolutePath,
                        target.absolutePath,
                        isMove,
                        destinationName,
                        overwrite
                    ).getOrThrow()
                    count++
                }
                appendLog(log(if (isMove) "MOVE" else "COPY", "$count item(s) → ${target.name}"))
                return@runCatching count
            }
            val target = File(targetDir)
            val summary = FileTransfer.execute(sourcePaths, target, isMove, conflictAction)
            val op = if (isMove) "MOVE" else "COPY"
            appendLog(log(op, "${summary.count} item(s) → ${target.name}", summary.bytes))
            summary.count
        }
    }

    private fun copyRecursive(src: File, dst: File): Long = FileTransfer.copyTree(src, dst)

    private fun deleteRecursivelyChecked(file: File) {
        val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
        if (!deleted && file.exists()) {
            throw IllegalStateException("Could not delete ${file.name}")
        }
    }

    private fun uniqueSibling(dir: File, originalName: String): File {
        val base = if (originalName.contains('.')) originalName.substringBeforeLast('.') else originalName
        val ext = if (originalName.contains('.')) ".${originalName.substringAfterLast('.')}" else ""
        var i = 1
        while (true) {
            val candidate = File(dir, "${base}_copy$i$ext")
            if (!candidate.exists()) return candidate
            i++
        }
    }

    suspend fun deleteOrTrash(paths: List<String>, permanent: Boolean): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            paths.forEach(::ensureStorageAccess)
            if (!recycleBinDir.exists() && !recycleBinDir.mkdirs()) {
                throw IllegalStateException("Could not create Recycle Bin")
            }
            val files = paths.map { File(it).canonicalFile }.distinct()
            require(files.isNotEmpty()) { "Select at least one item" }
            val protectedRoots = listOfNotNull(
                rootDir.canonicalFile,
                recycleBinDir.canonicalFile,
                externalAppDir?.canonicalFile,
                deviceStorageDir?.canonicalFile
            )
            val privilegedFiles = files.filter { isPrivilegedPath(it.absolutePath) }
            if (privilegedFiles.isNotEmpty()) {
                require(privilegedFiles.size == files.size) {
                    "Delete protected and ordinary items separately"
                }
                require(permanent) { "Protected items must be permanently deleted; moving them to the private Recycle Bin is not supported" }
                files.forEach { file ->
                    require(file !in protectedRoots) { "A storage root cannot be deleted" }
                    rootShell.delete(file.absolutePath).getOrThrow()
                }
                appendLog(log("DELETE", "${files.size} protected item(s)"))
                return@runCatching files.size
            }
            files.forEach { file ->
                require(file.exists()) { "Item missing: ${file.name}" }
                require(file !in protectedRoots) { "A storage root cannot be deleted" }
            }
            val metaList = getRecycleMetadata().toMutableList()
            var count = 0
            var bytes = 0L
            try {
                for (file in files) {
                    val size = folderSize(file)
                    val isAlreadyInTrash = file.parentFile?.canonicalFile == recycleBinDir.canonicalFile
                    if (permanent || isAlreadyInTrash) {
                        deleteRecursivelyChecked(file)
                        metaList.removeAll { it.trashName == file.name }
                    } else {
                        val trashName = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}_${file.name}"
                        val destination = File(recycleBinDir, trashName)
                        if (!file.renameTo(destination)) {
                            copyRecursive(file, destination)
                            deleteRecursivelyChecked(file)
                        }
                        metaList.add(
                            RecycleMetadata(
                                trashName = trashName,
                                originalPath = file.absolutePath,
                                deletedAtMs = System.currentTimeMillis(),
                                isDirectory = destination.isDirectory,
                                sizeBytes = size
                            )
                        )
                    }
                    bytes += size
                    count++
                }
            } finally {
                // Preserve metadata for any items completed before a later item
                // failed, so they can still be restored from the bin.
                saveRecycleMetadata(metaList)
            }
            val action = if (permanent) "DELETE" else "TRASH"
            appendLog(log(action, "$count item(s)", bytes))
            count
        }
    }

    suspend fun restoreFromTrash(trashPaths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            trashPaths.forEach(::ensureStorageAccess)
            val files = trashPaths.map { File(it).canonicalFile }.distinct()
            require(files.isNotEmpty()) { "Select at least one item" }
            files.forEach { file -> require(file.exists()) { "Trashed item missing: ${file.name}" } }
            val metaList = getRecycleMetadata().toMutableList()
            var count = 0
            try {
                for (file in files) {
                    val meta = metaList.find { it.trashName == file.name }
                    val restoreTarget = if (meta != null) File(meta.originalPath)
                    else File(rootDir, file.name.substringAfter('_'))
                    ensureStorageAccess(restoreTarget.absolutePath)
                    val parent = restoreTarget.parentFile ?: throw IllegalStateException("Restore target has no parent")
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IllegalStateException("Could not create restore folder")
                    }
                    val finalTarget = if (restoreTarget.exists()) uniqueSibling(parent, restoreTarget.name) else restoreTarget
                    if (!file.renameTo(finalTarget)) {
                        copyRecursive(file, finalTarget)
                        deleteRecursivelyChecked(file)
                    }
                    metaList.removeAll { it.trashName == file.name }
                    count++
                }
            } finally {
                saveRecycleMetadata(metaList)
            }
            appendLog(log("RESTORE", "Restored $count item(s) from Recycle Bin"))
            count
        }
    }

    suspend fun emptyRecycleBin(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val items = recycleBinDir.listFiles()?.toList().orEmpty()
            items.forEach { deleteRecursivelyChecked(it) }
            saveRecycleMetadata(emptyList())
            appendLog(log("EMPTY_BIN", "Cleared ${items.size} item(s)"))
            items.size
        }
    }

    suspend fun compressToZip(
        sourcePaths: List<String>,
        outputZipPath: String,
        level: Int = Deflater.DEFAULT_COMPRESSION
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(outputZipPath)
            sourcePaths.forEach(::ensureStorageAccess)
            val outFile = File(outputZipPath).canonicalFile
            val parent = outFile.parentFile ?: throw IllegalArgumentException("Archive has no parent folder")
            if (!parent.exists() && !parent.mkdirs()) {
                throw IllegalStateException("Could not create archive folder")
            }
            require(parent.isDirectory) { "Archive destination is not a folder" }
            val sources = sourcePaths.map { File(it).canonicalFile }.distinct()
            require(sources.isNotEmpty()) { "Select at least one item" }
            sources.forEach { source ->
                require(source.exists()) { "Source missing: ${source.name}" }
                require(source != outFile) { "An archive cannot contain itself" }
            }

            // Write beside the destination and install only after a complete ZIP
            // has been produced. The temporary file is excluded if the destination
            // directory is also one of the source folders.
            val temp = File(parent, ".novapane-archive-${UUID.randomUUID()}.zip")
            try {
                val excludedPaths = setOf(outFile.path, temp.canonicalPath)
                val seenEntries = mutableSetOf<String>()
                ZipOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { zos ->
                    zos.setLevel(level)
                    sources.forEach { source ->
                        zipRecursive(zos, source, source.name, excludedPaths, seenEntries)
                    }
                }
                FileTransfer.installStaging(temp, outFile)
                appendLog(log("ZIP", "Created ${outFile.name} (${sources.size} source(s))", outFile.length()))
                outFile
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    private fun zipRecursive(
        zos: ZipOutputStream,
        file: File,
        entryName: String,
        excludedPaths: Set<String>,
        seenEntries: MutableSet<String>
    ): Long {
        if (file.canonicalPath in excludedPaths) return 0L
        if (file.isDirectory) {
            val dirName = if (entryName.endsWith("/")) entryName else "$entryName/"
            if (seenEntries.add(dirName)) {
                zos.putNextEntry(ZipEntry(dirName))
                zos.closeEntry()
            }
            var total = 0L
            val children = file.listFiles() ?: throw IllegalStateException("Cannot read folder: ${file.name}")
            children.forEach { child ->
                total += zipRecursive(zos, child, "$dirName${child.name}", excludedPaths, seenEntries)
            }
            return total
        } else {
            if (!seenEntries.add(entryName)) return 0L
            val entry = ZipEntry(entryName)
            zos.putNextEntry(entry)
            val bytes = BufferedInputStream(FileInputStream(file)).use { it.copyTo(zos) }
            zos.closeEntry()
            return bytes
        }
    }

    suspend fun extractFromArchive(
        archivePath: String,
        entryPaths: List<String>?,
        targetDir: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(archivePath)
            ensureStorageAccess(targetDir)
            val archive = File(archivePath)
            require(archive.isFile) { "Archive not found" }
            val destRoot = File(targetDir)
            if (!destRoot.exists() && !destRoot.mkdirs()) {
                throw IllegalStateException("Could not create extraction folder")
            }
            require(destRoot.isDirectory) { "Extraction destination is not a folder" }
            var extracted = 0
            var bytes = 0L
            ZipFile(archive).use { zip ->
                val entries = java.util.Collections.list(zip.entries()).filter { entry ->
                    entryPaths == null || entryPaths.any { filter ->
                        val normalized = filter.trimStart('/')
                        entry.name == normalized ||
                            (normalized.endsWith("/") && entry.name.startsWith(normalized))
                    }
                }
                // Validate every selected entry before writing the first file.
                // This prevents a bad entry near the end of a ZIP from leaving a
                // partially extracted archive behind.
                entries.forEach { entry ->
                    ArchivePathValidator.extractionTarget(destRoot, entry.name)
                }
                entries.forEach { entry ->
                    val outFile = ArchivePathValidator.extractionTarget(destRoot, entry.name)
                    if (entry.isDirectory) {
                        if (!outFile.exists() && !outFile.mkdirs()) {
                            throw IllegalStateException("Could not create folder: ${outFile.name}")
                        }
                    } else {
                        outFile.parentFile?.let { parent ->
                            if (!parent.exists() && !parent.mkdirs()) {
                                throw IllegalStateException("Could not create parent folder")
                            }
                        }
                        zip.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                                bytes += input.copyTo(out)
                            }
                        }
                        extracted++
                    }
                }
            }
            appendLog(log("EXTRACT", "Extracted $extracted file(s) → ${destRoot.name}", bytes))
            extracted
        }
    }

    suspend fun readTextFile(
        filePath: String,
        archiveFilePath: String? = null,
        archiveEntryPath: String? = null,
        charset: Charset = Charsets.UTF_8,
        maxBytes: Int = 8_000_000
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(maxBytes > 0 && maxBytes < Int.MAX_VALUE) { "Text size limit must be positive" }
            if (archiveFilePath != null || archiveEntryPath != null) {
                require(archiveFilePath != null && archiveEntryPath != null) {
                    "Both archive path and entry path are required"
                }
            }
            ensureStorageAccess(archiveFilePath ?: filePath)
            if (archiveFilePath == null && archiveEntryPath == null &&
                rootBackendEnabled && isPrivilegedPath(filePath)
            ) {
                val bytes = rootShell.readBytes(filePath, maxBytes).getOrThrow()
                return@runCatching String(bytes, charset)
            }
            if (archiveFilePath != null && archiveEntryPath != null) {
                ZipFile(File(archiveFilePath)).use { zip ->
                    val entry = zip.getEntry(archiveEntryPath) ?: throw IllegalStateException("Entry not found")
                    require(!entry.isDirectory) { "Cannot edit an archive folder as text" }
                    zip.getInputStream(entry).use { input ->
                        val bytes = input.readBytesStrict(maxBytes)
                        String(bytes, charset)
                    }
                }
            } else {
                File(filePath).inputStream().use { input ->
                    val bytes = input.readBytesStrict(maxBytes)
                    String(bytes, charset)
                }
            }
        }
    }

    suspend fun readBytes(
        filePath: String,
        archiveFilePath: String? = null,
        archiveEntryPath: String? = null,
        maxBytes: Int = 131_072
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            if (archiveFilePath != null || archiveEntryPath != null) {
                require(archiveFilePath != null && archiveEntryPath != null) {
                    "Both archive path and entry path are required"
                }
            }
            ensureStorageAccess(archiveFilePath ?: filePath)
            if (archiveFilePath == null && archiveEntryPath == null &&
                rootBackendEnabled && isPrivilegedPath(filePath)
            ) {
                return@runCatching rootShell.readBytes(filePath, maxBytes).getOrThrow()
            }
            if (archiveFilePath != null && archiveEntryPath != null) {
                ZipFile(File(archiveFilePath)).use { zip ->
                    val entry = zip.getEntry(archiveEntryPath) ?: throw IllegalStateException("Entry not found")
                    zip.getInputStream(entry).use { it.readBytesLimited(maxBytes) }
                }
            } else {
                File(filePath).inputStream().use { it.readBytesLimited(maxBytes) }
            }
        }
    }

    suspend fun writeTextFile(
        filePath: String,
        content: String,
        charset: Charset = Charsets.UTF_8,
        archiveFilePath: String? = null,
        archiveEntryPath: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (archiveFilePath != null || archiveEntryPath != null) {
                require(archiveFilePath != null && archiveEntryPath != null) {
                    "Both archive path and entry path are required"
                }
                ensureStorageAccess(archiveFilePath)
                val archive = File(archiveFilePath)
                val normalizedEntry = ArchivePathValidator.normalizeEntryName(archiveEntryPath)
                require(!normalizedEntry.endsWith('/')) { "Cannot save text to an archive folder" }
                ZipFile(archive).use { zip ->
                    require(zip.getEntry(normalizedEntry) != null) { "Archive entry not found: $normalizedEntry" }
                }
                ZipWorkspace.rewrite(
                    archive,
                    listOf(ZipWorkspace.Change.PutBytes(normalizedEntry, content.toByteArray(charset)))
                )
                appendLog(log("SAVE_ZIP", "Saved archive entry $normalizedEntry", content.toByteArray(charset).size.toLong()))
                return@runCatching
            }
            ensureStorageAccess(filePath)
            if (rootBackendEnabled && isPrivilegedPath(filePath)) {
                require(charset == Charsets.UTF_8) { "Privileged text saving currently supports UTF-8" }
                rootShell.writeText(filePath, content).getOrThrow()
                appendLog(log("SAVE", "Saved ${File(filePath).name}", content.toByteArray().size.toLong()))
                return@runCatching
            }
            val f = File(filePath)
            f.parentFile?.mkdirs()
            f.writeText(content, charset)
            appendLog(log("SAVE", "Saved ${f.name}", f.length()))
        }
    }

    /** Adds local files to a ZIP/APK/JAR using safe, collision-free entry names. */
    suspend fun addFilesToArchive(
        archivePath: String,
        internalPath: String,
        sourcePaths: List<String>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourcePaths.isNotEmpty()) { "Select at least one file" }
            ensureStorageAccess(archivePath)
            val archive = File(archivePath)
            val prefix = internalPath.trim('/').let { if (it.isEmpty()) "" else "$it/" }
            if (prefix.isNotEmpty()) ArchivePathValidator.normalizeEntryName(prefix)
            val existingNames = mutableSetOf<String>()
            ZipFile(archive).use { zip ->
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) existingNames.add(enumeration.nextElement().name)
            }
            val changes = sourcePaths.map { sourcePath ->
                ensureStorageAccess(sourcePath)
                val source = File(sourcePath).canonicalFile
                require(source.isFile) { "Only local files can be added directly; extract folders first" }
                var entryName = ArchivePathValidator.normalizeEntryName(prefix + source.name)
                var index = 1
                while (existingNames.contains(entryName)) {
                    val dot = source.name.lastIndexOf('.')
                    val base = if (dot > 0) source.name.substring(0, dot) else source.name
                    val extension = if (dot > 0) source.name.substring(dot) else ""
                    entryName = ArchivePathValidator.normalizeEntryName("$prefix${base}_copy$index$extension")
                    index++
                }
                existingNames.add(entryName)
                ZipWorkspace.Change.PutFile(entryName, source)
            }
            val result = ZipWorkspace.rewrite(archive, changes)
            appendLog(log("ZIP_ADD", "Added ${result.added} file(s) to ${archive.name}", archive.length()))
            result.added
        }
    }

    suspend fun moveArchiveEntry(
        archivePath: String,
        sourceEntry: String,
        targetEntry: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            ensureStorageAccess(archivePath)
            val source = ArchivePathValidator.normalizeEntryName(sourceEntry)
            val target = ArchivePathValidator.normalizeEntryName(targetEntry)
            ZipWorkspace.rewrite(
                File(archivePath),
                listOf(ZipWorkspace.Change.Move(source, target))
            )
            appendLog(log("ZIP_MOVE", "Moved $source → $target", File(archivePath).length()))
        }
    }

    suspend fun deleteArchiveEntry(archivePath: String, entryPath: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureStorageAccess(archivePath)
                val entry = ArchivePathValidator.normalizeEntryName(entryPath)
                ZipWorkspace.rewrite(
                    File(archivePath),
                    listOf(ZipWorkspace.Change.Delete(entry))
                )
                appendLog(log("ZIP_DELETE", "Deleted archive entry $entry", File(archivePath).length()))
            }
        }

    suspend fun importContentUri(resolver: ContentResolver, uri: Uri, targetDir: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureStorageAccess(targetDir)
                val displayName = requireSafeFileName(
                    resolveUriDisplayName(resolver, uri) ?: "imported_${System.currentTimeMillis()}"
                )
                val dir = File(targetDir).apply { mkdirs() }
                val target = if (File(dir, displayName).exists()) uniqueSibling(dir, displayName) else File(dir, displayName)
                var copied = 0L
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output ->
                        copied = input.copyTo(output)
                    }
                } ?: throw IllegalStateException("Unable to open selected file stream")
                appendLog(log("IMPORT", "Imported ${target.name}", copied))
                target
            }
        }

    private fun resolveUriDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    fun folderSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun hasStorageAccess(): Boolean {
        if (deviceStorageDir == null) return false
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            else -> true
        }
    }

    fun isSharedStoragePath(path: String): Boolean {
        val root = deviceStorageDir?.canonicalFile ?: return false
        val candidate = File(path).canonicalFile
        externalAppDir?.canonicalFile?.let { appExternal ->
            if (candidate == appExternal || candidate.path.startsWith(appExternal.path + File.separator)) {
                return false
            }
        }
        return candidate == root || candidate.path.startsWith(root.path + File.separator)
    }

    fun canAccessPath(path: String): Boolean {
        if (isPrivilegedPath(path)) return rootBackendEnabled
        return !isSharedStoragePath(path) || hasStorageAccess()
    }

    /** Paths which ordinary Android apps generally cannot enumerate or modify. */
    fun isPrivilegedPath(path: String): Boolean {
        val normalized = runCatching { File(path).canonicalFile.absolutePath }
            .getOrElse { File(path).absolutePath }
        val appOwnedRoots = listOfNotNull(
            runCatching { context.filesDir.canonicalFile }.getOrNull(),
            runCatching { context.cacheDir.canonicalFile }.getOrNull(),
            runCatching { File(context.applicationInfo.dataDir).canonicalFile }.getOrNull(),
            runCatching { externalAppDir?.canonicalFile }.getOrNull()
        )
        if (appOwnedRoots.any { root ->
                normalized == root.absolutePath || normalized.startsWith(root.absolutePath + File.separator)
            }
        ) return false
        val roots = listOf(
            "/data", "/system", "/vendor", "/product", "/odm", "/apex",
            "/proc", "/sys", "/dev", "/etc",
            "/storage/emulated/0/Android/data", "/storage/emulated/0/Android/obb",
            "/sdcard/Android/data", "/sdcard/Android/obb"
        )
        return roots.any { root -> normalized == root || normalized.startsWith("$root/") }
    }

    fun setRootBackendEnabled(enabled: Boolean) {
        rootShell.updateEnabled(enabled)
    }

    suspend fun checkRootBackendAccess(): Result<Unit> = rootShell.checkAccess()

    fun isNavigationRoot(path: String): Boolean {
        val candidate = File(path).canonicalFile
        if (candidate == rootDir.canonicalFile) return true
        if (externalAppDir?.canonicalFile == candidate) return true
        if (candidate == File("/").canonicalFile) return true
        return deviceStorageDir?.canonicalFile == candidate
    }

    private fun ensureStorageAccess(path: String) {
        if (isPrivilegedPath(path)) {
            if (!rootBackendEnabled) {
                throw SecurityException("Protected directory requires the optional privileged backend")
            }
            // Privileged file operations are dispatched to RootShellRepository.
            // Do not turn this flag into a blanket bypass for shared storage.
            return
        }
        if (!canAccessPath(path)) {
            throw SecurityException("Allow device storage access in system settings, then try again")
        }
    }

    fun getStorageStats(): List<StorageStats> {
        val list = mutableListOf<StorageStats>()
        fun add(label: String, file: File, requireExists: Boolean = true) {
            runCatching {
                if (requireExists && !file.exists()) return@runCatching
                val stats = runCatching { StatFs(file.absolutePath) }.getOrNull()
                val total = stats?.totalBytes ?: 0L
                val free = stats?.availableBytes ?: 0L
                list.add(StorageStats(label, file.absolutePath, total, (total - free).coerceAtLeast(0L), free))
            }
        }

        // Keep public storage roots and their standard folders. NovaPane's
        // private workspace is deliberately not repeated as another location.
        @Suppress("DEPRECATION")
        val primaryStorage = deviceStorageDir ?: Environment.getExternalStorageDirectory()
        add("Storage Directory", primaryStorage, requireExists = false)
        add("Root Directory", File("/"), requireExists = false)
        publicStorageDirectories.forEach { directory ->
            add(directory.name, directory, requireExists = false)
        }

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        storageManager.storageVolumes
            .filter { volume ->
                !volume.isPrimary &&
                    (volume.state == Environment.MEDIA_MOUNTED ||
                        volume.state == Environment.MEDIA_MOUNTED_READ_ONLY)
            }
            .forEach { volume ->
                val directory = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory
                    else {
                        // StorageVolume.path was removed from the public SDK
                        // surface; reflect it only on pre-Android-11 devices.
                        val legacyPath = volume.javaClass.getMethod("getPath").invoke(volume) as? String
                            ?: throw IllegalStateException("Storage volume path is unavailable")
                        File(legacyPath)
                    }
                }.getOrNull() ?: return@forEach
                if (directory.canonicalFile != primaryStorage.canonicalFile) {
                    val suffix = volume.uuid?.let { " ($it)" }.orEmpty()
                    add("SD Card$suffix", directory, requireExists = false)
                }
            }
        return list
    }

    // --- Persisted DocumentsProvider storage locations ---
    fun getDocumentStorages(): List<DocumentStorageEntry> {
        val raw = prefs.getString("document_storages_json", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val label = item.optString("label").ifBlank { "Local storage" }
                    val uri = item.optString("uri")
                    val targetPackage = item.optString("targetPackage").ifBlank { null }
                    val providerAuthority = item.optString("providerAuthority").ifBlank { null }
                    if (uri.startsWith("content://")) {
                        add(DocumentStorageEntry(label, uri, targetPackage, providerAuthority))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addDocumentStorage(uri: Uri): Result<DocumentStorageEntry> = runCatching {
        persistDocumentStorage(uri, null, null, null)
    }

    /** Adds a provider only after verifying that it belongs to the selected app. */
    fun addTargetDocumentStorage(
        uri: Uri,
        targetPackage: String,
        targetLabel: String? = null
    ): Result<DocumentStorageEntry> = runCatching {
        require(DocumentsContract.isTreeUri(uri)) { "Choose a provider folder, not a single document" }
        val authority = uri.authority
            ?: throw SecurityException("The selected provider has no authority")
        @Suppress("DEPRECATION")
        val provider = context.packageManager.resolveContentProvider(authority, 0)
        require(provider != null && provider.packageName == targetPackage && provider.exported && provider.grantUriPermissions) {
            "The selected provider is not an exported, URI-granting provider of $targetPackage"
        }
        val entry = persistDocumentStorage(uri, targetPackage, authority, targetLabel)
        val persisted = context.contentResolver.persistedUriPermissions.any { it.uri == uri }
        if (!persisted) {
            removeDocumentStorage(uri.toString())
            throw SecurityException("The provider did not grant persistent access; the root was not saved")
        }
        entry
    }

    private fun persistDocumentStorage(
        uri: Uri,
        targetPackage: String?,
        providerAuthority: String?,
        targetLabel: String?
    ): DocumentStorageEntry {
        val resolver = context.contentResolver
        val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(uri, readWrite)
        } catch (_: SecurityException) {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val entry = DocumentStorageEntry(
            label = targetLabel ?: documentLabel(uri),
            uri = uri.toString(),
            targetPackage = targetPackage,
            providerAuthority = providerAuthority
        )
        val locations = getDocumentStorages().filterNot { it.uri == entry.uri }.toMutableList()
        locations.add(0, entry)
        prefs.edit().putString("document_storages_json", locations.toJsonArray().toString()).apply()
        return entry
    }

    /** Revalidates persisted target-provider metadata before opening a saved root. */
    fun verifyTargetDocumentStorage(entry: DocumentStorageEntry): Result<Unit> = runCatching {
        val targetPackage = entry.targetPackage ?: return@runCatching
        val uri = Uri.parse(entry.uri)
        require(DocumentsContract.isTreeUri(uri)) { "Saved target root is not a provider tree" }
        val authority = uri.authority
            ?: throw SecurityException("Saved target provider has no authority")
        require(entry.providerAuthority == null || entry.providerAuthority == authority) {
            "Saved provider authority does not match its URI"
        }
        @Suppress("DEPRECATION")
        val provider = context.packageManager.resolveContentProvider(authority, 0)
        if (provider != null) {
            require(provider.packageName == targetPackage && provider.exported && provider.grantUriPermissions) {
                "The saved provider is no longer exported by $targetPackage"
            }
        }
        require(context.contentResolver.persistedUriPermissions.any { it.uri == uri }) {
            "Android permission for this provider root is missing; grant it again"
        }
    }

    fun removeDocumentStorage(uri: String) {
        val locations = getDocumentStorages().filterNot { it.uri == uri }
        prefs.edit().putString("document_storages_json", locations.toJsonArray().toString()).apply()
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun documentLabel(uri: Uri): String {
        return runCatching {
            val documentId = DocumentsContract.getTreeDocumentId(uri)
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
            context.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val column = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (column >= 0) cursor.getString(column) else null
                } else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "Local storage"
    }

    private fun List<DocumentStorageEntry>.toJsonArray(): JSONArray =
        JSONArray().apply {
            forEach { entry ->
                put(
                    JSONObject()
                        .put("label", entry.label)
                        .put("uri", entry.uri)
                        .put("targetPackage", entry.targetPackage ?: JSONObject.NULL)
                        .put("providerAuthority", entry.providerAuthority ?: JSONObject.NULL)
                )
            }
        }

    private fun File.toFileEntry(originalPathForTrash: String? = null): FileEntry {
        val perms = buildString {
            append(if (isDirectory) 'd' else '-')
            append(if (canRead()) 'r' else '-')
            append(if (canWrite()) 'w' else '-')
            append(if (canExecute()) 'x' else '-')
            append("r--r--")
        }
        return FileEntry(
            name = name,
            path = absolutePath,
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else length(),
            lastModifiedMs = lastModified(),
            permissions = perms,
            // Directory metadata is intentionally lazy. Listing every child just
            // to show an item count doubles I/O on every folder navigation.
            childCount = null,
            originalPathForTrash = originalPathForTrash
        )
    }

    private fun java.io.InputStream.readBytesLimited(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    /** Reads a complete text value, failing instead of silently saving a prefix. */
    private fun java.io.InputStream.readBytesStrict(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val read = read(buf, 0, minOf(buf.size, maxBytes + 1 - out.size()))
            if (read < 0) break
            if (read == 0) continue
            out.write(buf, 0, read)
            if (out.size() > maxBytes) {
                throw IllegalStateException("Text exceeds the ${maxBytes}-byte editor limit")
            }
        }
        return out.toByteArray()
    }

    // --- Bookmarks Persistence ---
    fun getBookmarks(): List<BookmarkEntry> {
        val raw = prefs.getString("bookmarks_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                BookmarkEntry(obj.getString("id"), obj.getString("label"), obj.getString("path"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveBookmarks(items: List<BookmarkEntry>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("label", it.label)
                put("path", it.path)
            })
        }
        prefs.edit().putString("bookmarks_json", arr.toString()).apply()
    }

    // --- Recycle Bin Metadata Persistence ---
    private fun getRecycleMetadata(): List<RecycleMetadata> {
        val raw = prefs.getString("recycle_meta_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                RecycleMetadata(
                    trashName = obj.getString("trashName"),
                    originalPath = obj.getString("originalPath"),
                    deletedAtMs = obj.getLong("deletedAtMs"),
                    isDirectory = obj.getBoolean("isDirectory"),
                    sizeBytes = obj.getLong("sizeBytes")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecycleMetadata(items: List<RecycleMetadata>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("trashName", it.trashName)
                put("originalPath", it.originalPath)
                put("deletedAtMs", it.deletedAtMs)
                put("isDirectory", it.isDirectory)
                put("sizeBytes", it.sizeBytes)
            })
        }
        prefs.edit().putString("recycle_meta_json", arr.toString()).apply()
    }

    // --- Operation Log Persistence ---
    fun getLogs(): List<OperationLogEntry> {
        val raw = prefs.getString("logs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                OperationLogEntry(
                    id = obj.getString("id"),
                    timestampMs = obj.getLong("timestampMs"),
                    action = obj.getString("action"),
                    details = obj.getString("details"),
                    bytesProcessed = obj.optLong("bytesProcessed", 0L),
                    success = obj.optBoolean("success", true)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun appendLog(entry: OperationLogEntry) {
        val updated = (listOf(entry) + getLogs()).take(150)
        val arr = JSONArray()
        updated.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("timestampMs", it.timestampMs)
                put("action", it.action)
                put("details", it.details)
                put("bytesProcessed", it.bytesProcessed)
                put("success", it.success)
            })
        }
        prefs.edit().putString("logs_json", arr.toString()).apply()
    }

    fun clearLogs() {
        prefs.edit().remove("logs_json").apply()
    }

    // --- Preferences ---
    fun getBooleanPref(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    fun setBooleanPref(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    fun getStringPref(key: String, default: String): String = prefs.getString(key, default) ?: default
    fun setStringPref(key: String, value: String) = prefs.edit().putString(key, value).apply()

    private fun log(action: String, details: String, bytes: Long = 0L, success: Boolean = true) =
        OperationLogEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), action, details, bytes, success)
}
