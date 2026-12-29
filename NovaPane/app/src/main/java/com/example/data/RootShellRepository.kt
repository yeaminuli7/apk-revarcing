package com.example.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Optional, explicit privileged backend for paths that Android does not expose
 * to an ordinary app. Nothing in this class runs at startup or merely because a
 * protected path was opened. The caller must enable it after confirmation.
 */
class RootShellRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("novapane_prefs", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("privileged_root_enabled", false)
        private set(value) = prefs.edit().putBoolean("privileged_root_enabled", value).apply()

    fun updateEnabled(value: Boolean) {
        enabled = value
    }

    /**
     * Checks su only when the user explicitly requests backend verification.
     * The backend stays disabled until this check succeeds.
     */
    suspend fun checkAccess(): Result<Unit> = execute(
        "id",
        requireEnabled = false,
        timeoutSeconds = 60
    ).map { output ->
        require(Regex("uid=0\\b").containsMatchIn(output)) { "su did not return a root id" }
        Unit
    }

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
            val quoted = shellQuote(requireAbsolutePath(path))
            // Base64 keeps arbitrary bytes intact while crossing the shell
            // boundary. head bounds the amount read for preview operations.
            val encoded = execute(
                "if [ ! -f $quoted ] || [ ! -r $quoted ]; then exit 1; fi; " +
                    "head -c ${maxBytes + 1} $quoted | base64"
            ).getOrThrow()
                .replace(Regex("\\s"), "")
            val bytes = try {
                Base64.decode(encoded, Base64.NO_WRAP)
            } catch (error: IllegalArgumentException) {
                throw IOException("Root shell returned invalid Base64", error)
            }
            if (bytes.size > maxBytes) throw IOException("File exceeds the ${maxBytes}-byte preview limit")
            bytes
        }
    }

    suspend fun writeText(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = requireAbsolutePath(path)
            requireSafeMutation(target)
            val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val parent = File(target).parentFile?.absolutePath
                ?: throw IOException("File has no parent folder")
            execute("mkdir -p ${shellQuote(parent)}").getOrThrow()
            execute("printf '%s' '${encoded}' | base64 -d > ${shellQuote(target)}").getOrThrow()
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
            val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            execute(
                "if [ -e ${shellQuote(target)} ] || [ -L ${shellQuote(target)} ]; then exit 1; fi; " +
                    "printf '%s' '${encoded}' | base64 -d > ${shellQuote(target)}"
            ).getOrThrow()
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
    private fun shellQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

    private suspend fun execute(
        command: String,
        requireEnabled: Boolean = true,
        timeoutSeconds: Long = 12
    ): Result<String> = withContext(Dispatchers.IO) {
        var process: Process? = null
        var output: kotlinx.coroutines.Deferred<String>? = null
        try {
            if (requireEnabled) {
                require(enabled) { "The optional privileged backend is disabled" }
            }
            val running = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            process = running
            val reading = async(Dispatchers.IO) {
                running.inputStream.bufferedReader().use { it.readText() }
            }
            output = reading
            val exited = CountDownLatch(1)
            val waiter = Thread {
                try {
                    running.waitFor()
                } finally {
                    exited.countDown()
                }
            }
            waiter.isDaemon = true
            waiter.start()
            if (!exited.await(timeoutSeconds, TimeUnit.SECONDS)) {
                running.destroy()
                reading.cancel()
                throw IOException("Root shell timed out; grant su access or disable the privileged backend")
            }
            val text = withTimeout(5_000) { reading.await() }
            val exitCode = running.exitValue()
            if (exitCode != 0) {
                throw IOException(text.ifBlank { "Root command failed (exit $exitCode)" })
            }
            Result.success(text)
        } catch (error: TimeoutCancellationException) {
            process?.destroy()
            output?.cancel()
            Result.failure(IOException("Root shell output timed out; disable the privileged backend and retry"))
        } catch (error: CancellationException) {
            process?.destroy()
            output?.cancel()
            throw error
        } catch (error: Throwable) {
            process?.destroy()
            output?.cancel()
            Result.failure(error)
        }
    }
}
