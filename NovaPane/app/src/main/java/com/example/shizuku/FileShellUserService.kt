package com.example.shizuku

import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Shizuku UserService implementation. It executes in a separate process with
 * the Shizuku backend identity (shell UID 2000 via ADB/wireless debugging, or
 * root UID 0), which is what makes protected locations such as
 * `Android/data` reachable without rooting the phone.
 *
 * This class must stay free of Android UI / app-private APIs: the user-service
 * process is not a normal app process.
 */
class FileShellUserService : IFileShellService.Stub {

    // Shizuku v13 tries the Context constructor first; older versions use the
    // no-arg constructor. Both are provided intentionally.
    constructor() : super()
    constructor(@Suppress("UNUSED_PARAMETER") context: android.content.Context) : super()

    override fun execCapture(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            output + "\n__NOVAPANE_EXIT__:$exitCode"
        } catch (error: Exception) {
            "Shizuku shell error: ${error.message}\n__NOVAPANE_EXIT__:1"
        }
    }

    override fun openRead(path: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun openWrite(path: String): ParcelFileDescriptor {
        val file = File(path)
        file.parentFile?.mkdirs()
        return ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE or
                ParcelFileDescriptor.MODE_WRITE_ONLY
        )
    }

    override fun getUid(): Int = android.os.Process.myUid()

    override fun destroy() {
        // Required by Shizuku: unbinding alone does not kill the process.
        kotlin.system.exitProcess(0)
    }
}
