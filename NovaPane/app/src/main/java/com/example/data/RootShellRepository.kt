package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Optional, explicit privileged backend for paths that Android does not expose
 * to an ordinary app (for example `/storage/emulated/0/Android/data`).
 *
 * Two interchangeable backends sit behind [ShellBackend]:
 *  - ROOT: classic `su -c` (Magisk/KernelSU), UID 0.
 *  - SHIZUKU: the Shizuku UserService, shell UID 2000 via ADB/wireless
 *    debugging (or UID 0 when Shizuku itself is root-backed) — no root needed.
 *
 * Nothing in this class runs at startup or merely because a protected path
 * was opened. The caller must enable a backend after explicit confirmation,
 * and only after [checkAccessFor] succeeds for that backend.
 */
class RootShellRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("novapane_prefs", Context.MODE_PRIVATE)

    /**
     * Active backend. Falls back to the legacy boolean preference so existing
     * installs that enabled root keep working as ROOT.
     */
    var mode: PrivilegedMode
        get() {
            val raw = prefs.getString("privileged_mode", null)
            if (raw != null) {
                return runCatching { PrivilegedMode.valueOf(raw) }
                    .getOrDefault(PrivilegedMode.NONE)
            }
            return if (prefs.getBoolean("privileged_root_enabled", false)) {
                PrivilegedMode.ROOT
            } else {
                PrivilegedMode.NONE
            }
        }
        private set(value) {
            prefs.edit()
                .putString("privileged_mode", value.name)
                .putBoolean("privileged_root_enabled", value == PrivilegedMode.ROOT)
                .apply()
        }

    /** True when any privileged backend (Root or Shizuku) is enabled. */
    val enabled: Boolean get() = mode != PrivilegedMode.NONE

    fun updateEnabled(value: Boolean) {
        mode = if (value) PrivilegedMode.ROOT else PrivilegedMode.NONE
    }

    fun updateMode(value: PrivilegedMode) {
        mode = value
    }

    fun backendLabel(): String? = when (mode) {
        PrivilegedMode.NONE -> null
        PrivilegedMode.ROOT -> "Root (su)"
        PrivilegedMode.SHIZUKU -> "Shizuku (shell)"
    }

    private fun backendFor(requested: PrivilegedMode): ShellBackend? = when (requested) {
        PrivilegedMode.NONE -> null
        PrivilegedMode.ROOT -> SuShellBackend()
        PrivilegedMode.SHIZUKU -> ShizukuShellBackend(appContext)
    }

    private fun activeBackend(): ShellBackend =
        backendFor(mode) ?: throw IOException("No privileged backend is enabled")

    /**
     * Verifies one backend without enabling it. Root must report UID 0;
     * Shizuku must be running, authorised, and its user service must report
     * the shell (2000) or root (0) identity.
     */
    suspend fun checkAccessFor(requested: PrivilegedMode): Result<Unit> = runCatching {
        val backend = backendFor(requested)
            ?: throw IllegalArgumentException("No privileged backend requested")
        if (requested == PrivilegedMode.SHIZUKU) {
            // getOrThrow() here must stay inside runCatching: a denied
            // Shizuku permission is an expected failure, not a crash.
            ShizukuBackendManager.requestPermissionAndWait().getOrThrow()
        }
        val output = backend.exec("id", timeoutSeconds = 60).getOrThrow()
        when (requested) {
            PrivilegedMode.ROOT -> require(Regex("uid=0\\b").containsMatchIn(output)) {
                "su did not return a root id"
            }
            PrivilegedMode.SHIZUKU -> require(
                Regex("uid=(2000|0)\\b").containsMatchIn(output)
            ) { "Shizuku service did not return a shell/root id: $output" }
            PrivilegedMode.NONE -> Unit
        }
        Unit
    }

    /** Legacy root-only check kept for existing callers. */
    suspend fun checkAccess(): Result<Unit> = checkAccessFor(PrivilegedMode.ROOT)

    suspend fun listDirectory(path: String, showHidden: Boolean): Result<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val directory = requireAbsolutePath(path)
                val quoted = shellQuote(directory)
                val hiddenGlobs = if (showHidden) " $quoted/.[!.]* $quoted/..?*" else ""
                val command = buildString {
                    append("for p in ").append(quoted).append("/*").append(hiddenGlobs).append("; do\n")
                    append("  [ -e \"${'$'}p\" ] || [ -L \"${'$'}p\" ] || continue\n")
                    append("  name=${'$'}{p##*/}\n")
                    append("  if [ -d \"${'$'}p\" ]; then type=d; else type=f; fi\n")
                    append("  size=$(stat -c %s \"${'$'}p\" 2>/dev/null || printf 0)\n")
                    append("  modified=$(stat -c %Y \"${'$'}p\" 2>/dev/null || printf 0)\n")
                    append("  permissions=$(stat -c %A \"${'$'}p\" 2>/dev/null || printf '?????????')\n")
                    append("  printf '%s\\t%s\\t%s\\t%s\\t%s\\n' \"${'$'}type\" \"${'$'}name\" \"${'$'}size\" \"${'$'}modified\" \"${'$'}permissions\"\n")
                    append("done\n")
                }
                val output = execute(command).getOrThrow()
                output.lineSequence().mapNotNull { line ->
                    val columns = line.split('\t')
                    if (columns.size != 5 || columns[0] !in setOf("d", "f")) return@mapNotNull null
                    val name = columns[1]
                    if (name.isBlank() || name == "." || name == ".." || name.contains('/')) return@mapNotNull null
                    if (name.contains('\t') || name.contains('\n') || name.contains('\r')) return@mapNotNull null
                    if (!showHidden && name.startsWith('.')) return@mapNotNull null
                    val isDirectory = columns[0] == "d"
                    FileEntry(
                        name = name,
                        path = File(directory, name).absolutePath,
                        isDirectory = isDirectory,
                        sizeBytes = if (isDirectory) 0L else columns[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                        lastModifiedMs = (columns[3].toLongOrNull() ?: 0L) * 1000L,
                        permissions = columns[4],
                        childCount = null
                    )
                }.toList()
            }
        }

    suspend fun readBytes(path: String, maxBytes: Int): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            require(maxBytes > 0 && maxBytes < Int.MAX_VALUE) { "Byte limit must be positive and bounded" }
            // Root crosses Base64; Shizuku streams via ParcelFileDescriptor.
            activeBackend().readBytes(requireAbsolutePath(path), maxBytes).getOrThrow()
        }
    }

    suspend fun writeText(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = requireAbsolutePath(path)
            requireSafeMutation(target)
            activeBackend()
                .writeBytes(target, content.toByteArray(Charsets.UTF_8))
                .getOrThrow()
            Unit
        }
    }

    suspend fun createFolder(path: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = requireAbsolutePath(path)
            requireSafeMutation(target)
            execute("if [ -e ${shellQuote(target)} ] || [ -L ${shellQuote(target)} ]; then exit 1; fi; mkdir ${shellQuote(target)}").getOrThrow()
            File(target)
        }
    }

    suspend fun createFile(path: String, content: String = ""): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = requireAbsolutePath(path)
            requireSafeMutation(target)
            execute(
                "if [ -e ${shellQuote(target)} ] || [ -L ${shellQuote(target)} ]; then exit 1; fi"
            ).getOrThrow()
            activeBackend()
                .writeBytes(target, content.toByteArray(Charsets.UTF_8))
                .getOrThrow()
            File(target)
        }
    }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = requireAbsolutePath(path)
            requireSafeMutation(source)
            val safeName = WorkspaceRepository.requireSafeFileName(newName)
            val destination = File(File(source).parentFile, safeName).absolutePath
            requireSafeMutation(destination)
            execute(
                "if [ -e ${shellQuote(destination)} ] || [ -L ${shellQuote(destination)} ]; then exit 1; fi; " +
                    "mv ${shellQuote(source)} ${shellQuote(destination)}"
            ).getOrThrow()
            File(destination)
        }
    }

    suspend fun delete(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = requireAbsolutePath(path)
            requireSafeMutation(target)
            execute(
                "if [ ! -e ${shellQuote(target)} ] && [ ! -L ${shellQuote(target)} ]; then exit 1; fi; " +
                    "rm -rf -- ${shellQuote(target)}"
            ).getOrThrow()
            Unit
        }
    }

    suspend fun pathExists(path: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val quoted = shellQuote(requireAbsolutePath(path))
            val output = execute("if [ -e $quoted ] || [ -L $quoted ]; then printf 1; else printf 0; fi").getOrThrow()
            output.trim() == "1"
        }
    }

    suspend fun ensureDirectory(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = requireAbsolutePath(path)
            requireSafeMutationDirectory(directory)
            execute("mkdir -p ${shellQuote(directory)}").getOrThrow()
            Unit
        }
    }

    suspend fun copyOrMove(
        sourcePath: String,
        targetDirectory: String,
        isMove: Boolean,
        destinationName: String? = null,
        overwrite: Boolean = false
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = requireAbsolutePath(sourcePath)
            val targetDir = requireAbsolutePath(targetDirectory)
            requireSafeMutation(source)
            requireSafeMutationDirectory(targetDir)
            val safeName = destinationName?.let(WorkspaceRepository::requireSafeFileName)
                ?: WorkspaceRepository.requireSafeFileName(File(source).name)
            val destination = File(targetDir, safeName).absolutePath
            requireSafeMutation(destination)
            val command = if (isMove) "mv" else "cp -R"
            val overwriteCommand = if (overwrite) "rm -rf -- ${shellQuote(destination)}; " else
                "if [ -e ${shellQuote(destination)} ] || [ -L ${shellQuote(destination)} ]; then exit 1; fi; "
            execute(
                overwriteCommand + "$command ${shellQuote(source)} ${shellQuote(destination)}"
            ).getOrThrow()
            File(destination)
        }
    }

    private fun requireAbsolutePath(path: String): String {
        require(path.startsWith('/')) { "Privileged paths must be absolute" }
        require(!path.contains('\u0000') && !path.contains('\n') && !path.contains('\r')) {
            "Path contains an invalid character"
        }
        require(path.split('/').none { it == ".." }) { "Parent traversal is not allowed" }
        return File(path).absolutePath
    }

    private fun requireSafeMutationDirectory(path: String) {
        val normalized = File(path).absolutePath
        require(
            !normalized.startsWith("/proc/") && !normalized.startsWith("/sys/") &&
                !normalized.startsWith("/dev/") && normalized !in setOf("/proc", "/sys", "/dev")
        ) { "Mutating pseudo-filesystems is not allowed" }
        val forbidden = setOf(
            "/",
            File(appContext.filesDir, "workspace").absolutePath,
            File(appContext.filesDir, "workspace/.recycle_bin").absolutePath
        )
        require(normalized !in forbidden) { "This privileged destination is not allowed for $normalized" }
    }

    private fun requireSafeMutation(path: String) {
        val normalized = File(path).absolutePath
        require(
            !normalized.startsWith("/proc/") && !normalized.startsWith("/sys/") &&
                !normalized.startsWith("/dev/")
        ) { "Mutating pseudo-filesystems is not allowed" }
        val forbidden = setOf(
            "/", "/data", "/system", "/vendor", "/product", "/odm", "/apex", "/proc", "/sys", "/dev", "/etc",
            "/storage", "/storage/emulated", "/storage/emulated/0",
            File(appContext.filesDir, "workspace").absolutePath,
            File(appContext.filesDir, "workspace/.recycle_bin").absolutePath
        )
        require(normalized !in forbidden) { "This privileged operation is not allowed for $normalized" }
    }

    /** Single-quote a value for POSIX shell without evaluating its contents. */
    private fun shellQuote(value: String): String = novaShellQuote(value)

    /**
     * Recursive name search for privileged locations, where the ordinary
     * java.io walk cannot see anything. Returns at most [limit] entries;
     * content search is intentionally not done through the shell.
     */
    suspend fun searchDirectory(
        rootPath: String,
        limit: Int = 4000
    ): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = requireAbsolutePath(rootPath)
            val quoted = shellQuote(root)
            val command = buildString {
                append("find ").append(quoted)
                append(" \\( -type f -o -type d -o -type l \\) 2>/dev/null")
                append(" | head -n ").append(limit + 1).append("\n")
                append("while IFS= read -r p; do\n")
                append("  [ \"${'$'}p\" = ").append(quoted).append(" ] && continue\n")
                append("  [ -d \"${'$'}p\" ] && type=d || type=f\n")
                append("  size=$(stat -c %s \"${'$'}p\" 2>/dev/null || printf 0)\n")
                append("  modified=$(stat -c %Y \"${'$'}p\" 2>/dev/null || printf 0)\n")
                append("  permissions=$(stat -c %A \"${'$'}p\" 2>/dev/null || printf '?????????')\n")
                append("  printf '%s\\t%s\\t%s\\t%s\\t%s\\n' \"${'$'}type\" \"${'$'}p\" \"${'$'}size\" \"${'$'}modified\" \"${'$'}permissions\"\n")
                append("done\n")
            }
            val output = execute(command, timeoutSeconds = 60).getOrThrow()
            output.lineSequence().mapNotNull { line ->
                val columns = line.split('\t')
                if (columns.size != 5 || columns[0] !in setOf("d", "f")) return@mapNotNull null
                val fullPath = columns[1]
                val name = File(fullPath).name
                if (name.isBlank() || name.contains('\t') || name.contains('\r')) return@mapNotNull null
                FileEntry(
                    name = name,
                    path = fullPath,
                    isDirectory = columns[0] == "d",
                    sizeBytes = if (columns[0] == "d") 0L
                    else columns[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                    lastModifiedMs = (columns[3].toLongOrNull() ?: 0L) * 1000L,
                    permissions = columns[4]
                )
            }.toList()
        }
    }

    private suspend fun execute(
        command: String,
        requireEnabled: Boolean = true,
        timeoutSeconds: Long = 12
    ): Result<String> {
        if (requireEnabled && mode == PrivilegedMode.NONE) {
            return Result.failure(IOException("The optional privileged backend is disabled"))
        }
        val backend = backendFor(mode)
            ?: return Result.failure(IOException("The optional privileged backend is disabled"))
        return backend.exec(command, timeoutSeconds)
    }
}
