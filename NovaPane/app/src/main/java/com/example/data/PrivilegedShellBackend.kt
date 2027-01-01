package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Base64
import com.example.shizuku.FileShellUserService
import com.example.shizuku.IFileShellService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Single-quote a value for POSIX shell without evaluating its contents. */
internal fun novaShellQuote(value: String): String =
    "'${value.replace("'", "'\"'\"'")}'"

/**
 * A privileged command/file backend. Root (`su`) and Shizuku (shell UID 2000
 * via its UserService) expose the same operations, so the rest of the file
 * manager does not care which one granted access to protected paths.
 */
interface ShellBackend {
    val label: String

    suspend fun exec(command: String, timeoutSeconds: Long = 12): Result<String>

    /** Default implementation crosses the shell boundary as Base64 text. */
    suspend fun readBytes(path: String, maxBytes: Int): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val quoted = novaShellQuote(path)
                val encoded = exec(
                    "if [ ! -f $quoted ] || [ ! -r $quoted ]; then exit 1; fi; " +
                        "head -c ${maxBytes + 1} $quoted | base64"
                ).getOrThrow().replace(Regex("\\s"), "")
                val bytes = try {
                    Base64.decode(encoded, Base64.NO_WRAP)
                } catch (error: IllegalArgumentException) {
                    throw IOException("Privileged shell returned invalid Base64", error)
                }
                if (bytes.size > maxBytes) {
                    throw IOException("File exceeds the $maxBytes-byte preview limit")
                }
                bytes
            }
        }

    /** Default implementation crosses the shell boundary as Base64 text. */
    suspend fun writeBytes(path: String, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val parent = File(path).parentFile?.absolutePath
                    ?: throw IOException("File has no parent folder")
                exec("mkdir -p ${novaShellQuote(parent)}").getOrThrow()
                exec("printf '%s' '$encoded' | base64 -d > ${novaShellQuote(path)}").getOrThrow()
                Unit
            }
        }
}

/** Classic Magisk/KernelSU `su -c` backend. */
class SuShellBackend : ShellBackend {
    override val label: String = "Root (su)"

    override suspend fun exec(command: String, timeoutSeconds: Long): Result<String> =
        withContext(Dispatchers.IO) {
            var process: Process? = null
            try {
                val running = ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start()
                process = running
                val reading = async(Dispatchers.IO) {
                    running.inputStream.bufferedReader().use { it.readText() }
                }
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
                Result.failure(IOException("Root shell output timed out; disable the privileged backend and retry"))
            } catch (error: CancellationException) {
                process?.destroy()
                throw error
            } catch (error: Throwable) {
                process?.destroy()
                Result.failure(error)
            }
        }
}

/**
 * Shizuku backend. File *contents* travel through ParcelFileDescriptors
 * returned by the user service, avoiding Binder size limits; short shell
 * commands (list/stat/mkdir/mv/cp/rm) travel as captured text output.
 */
class ShizukuShellBackend(private val context: Context) : ShellBackend {
    override val label: String = "Shizuku (shell)"

    override suspend fun exec(command: String, timeoutSeconds: Long): Result<String> =
        runCatching {
            val service = bindService().getOrThrow()
            val raw = withContext(Dispatchers.IO) {
                withTimeoutOrNull(timeoutSeconds * 1000 + 5_000) {
                    service.execCapture(command)
                } ?: throw IOException("Shizuku shell timed out")
            }
            val marker = "\n__NOVAPANE_EXIT__:"
            val index = raw.lastIndexOf(marker)
            if (index < 0) throw IOException("Shizuku shell returned no exit code")
            val output = raw.substring(0, index)
            val code = raw.substring(index + marker.length).trim().toIntOrNull() ?: 1
            if (code != 0) throw IOException(output.ifBlank { "Shizuku command failed (exit $code)" })
            output
        }

    override suspend fun readBytes(path: String, maxBytes: Int): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val service = bindService().getOrThrow()
                val descriptor = service.openRead(path)
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (out.size() <= maxBytes) {
                        val read = input.read(buffer, 0, minOf(buffer.size, maxBytes + 1 - out.size()))
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                    if (out.size() > maxBytes) {
                        throw IOException("File exceeds the $maxBytes-byte preview limit")
                    }
                    out.toByteArray()
                }
            }
        }

    override suspend fun writeBytes(path: String, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val service = bindService().getOrThrow()
                val parent = File(path).parentFile?.absolutePath
                    ?: throw IOException("File has no parent folder")
                exec("mkdir -p ${novaShellQuote(parent)}").getOrThrow()
                val descriptor = service.openWrite(path)
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                    output.write(bytes)
                    output.flush()
                }
                Unit
            }
        }

    private suspend fun bindService(): Result<IFileShellService> =
        ShizukuBackendManager.bindService(context)
}

/** Owns the Shizuku binder / permission / user-service binding lifecycle. */
object ShizukuBackendManager {

    private const val PERMISSION_REQUEST_CODE = 1001

    @Volatile
    private var boundService: IFileShellService? = null

    fun isBinderAvailable(): Boolean = runCatching {
        !Shizuku.isPreV11() && Shizuku.pingBinder()
    }.getOrDefault(false)

    fun isPermissionGranted(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Asks the user to authorise NovaPane in the Shizuku app; waits for the answer. */
    suspend fun requestPermissionAndWait(): Result<Unit> {
        if (!isBinderAvailable()) {
            return Result.failure(IOException("Shizuku is not running. Start Shizuku first (wireless debugging or root), then try again."))
        }
        if (isPermissionGranted()) return Result.success(Unit)
        val deferred = CompletableDeferred<Boolean>()
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode == PERMISSION_REQUEST_CODE && !deferred.isCompleted) {
                    deferred.complete(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
        }
        return runCatching {
            Shizuku.addRequestPermissionResultListener(listener, null)
            try {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
                val granted = withTimeoutOrNull(60_000) { deferred.await() } ?: false
                require(granted) { "Shizuku permission was not granted" }
            } finally {
                runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
            }
            Unit
        }
    }

    suspend fun bindService(context: Context): Result<IFileShellService> {
        boundService?.let { existing ->
            if (runCatching { existing.asBinder().isBinderAlive }.getOrDefault(false)) {
                return Result.success(existing)
            }
            boundService = null
        }
        if (!isBinderAvailable()) {
            return Result.failure(IOException("Shizuku is not running. Start Shizuku first, then try again."))
        }
        if (!isPermissionGranted()) {
            requestPermissionAndWait().getOrThrow()
        }
        val deferred = CompletableDeferred<IFileShellService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service == null) {
                    if (!deferred.isCompleted) deferred.completeExceptionally(IOException("Shizuku user service returned no binder"))
                    return
                }
                val remote = IFileShellService.Stub.asInterface(service)
                boundService = remote
                if (!deferred.isCompleted) deferred.complete(remote)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                boundService = null
                if (!deferred.isCompleted) {
                    deferred.completeExceptionally(IOException("Shizuku user service disconnected"))
                }
            }
        }
        return runCatching {
            val component = ComponentName(context.applicationContext, FileShellUserService::class.java)
            val args = Shizuku.UserServiceArgs(component)
                .daemon(false)
                .version(1)
                .processNameSuffix("novapane_shell")
            Shizuku.bindUserService(args, connection)
            withTimeoutOrNull(15_000) { deferred.await() }
                ?: throw IOException("Timed out waiting for the Shizuku user service")
        }
    }

    fun privilegedUid(): Int? = runCatching {
        if (isBinderAvailable()) Shizuku.getUid() else null
    }.getOrNull()
}
