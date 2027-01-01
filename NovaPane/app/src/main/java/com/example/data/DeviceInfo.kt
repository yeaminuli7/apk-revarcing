package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

/** RAM amounts reported by Android, with derived values kept testable. */
data class MemoryUsage(
    val totalBytes: Long,
    val availableBytes: Long
) {
    val freeBytes: Long get() = availableBytes.coerceAtLeast(0L)
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedPercent: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes * 100.0).toFloat()
        else 0f
}

/** JVM heap amounts; these are separate from Android's system RAM numbers. */
data class HeapUsage(
    val allocatedBytes: Long,
    val freeBytes: Long,
    val maxBytes: Long
) {
    val usedBytes: Long get() = (allocatedBytes - freeBytes).coerceAtLeast(0L)
}

/** A point-in-time device/runtime snapshot used by the Device Info screen. */
data class DeviceInfoSnapshot(
    val memory: MemoryUsage,
    val heap: HeapUsage,
    val lowMemory: Boolean,
    val memoryThresholdBytes: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val product: String,
    val androidVersion: String,
    val apiLevel: Int,
    val codename: String,
    val securityPatch: String,
    val buildId: String,
    val hardware: String,
    val board: String,
    val kernelVersion: String?,
    val javaRuntimeName: String,
    val javaVersion: String,
    val javaVendor: String,
    val osName: String,
    val osVersion: String,
    val osArch: String
)

/** Reads device information off the UI thread; call from Dispatchers.IO. */
object DeviceInfoCollector {
    fun collect(context: Context): DeviceInfoSnapshot {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
        val runtime = Runtime.getRuntime()
        return DeviceInfoSnapshot(
            memory = MemoryUsage(memoryInfo.totalMem, memoryInfo.availMem),
            heap = HeapUsage(runtime.totalMemory(), runtime.freeMemory(), runtime.maxMemory()),
            lowMemory = memoryInfo.lowMemory,
            memoryThresholdBytes = memoryInfo.threshold,
            cpuCores = runtime.availableProcessors(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            device = Build.DEVICE,
            product = Build.PRODUCT,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            codename = Build.VERSION.CODENAME,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            buildId = Build.ID,
            hardware = Build.HARDWARE,
            board = Build.BOARD,
            kernelVersion = runCatching {
                File("/proc/version").takeIf { it.isFile && it.canRead() }?.readText()?.trim()
            }.getOrNull()?.takeIf { it.isNotBlank() },
            javaRuntimeName = systemProperty("java.runtime.name"),
            javaVersion = systemProperty("java.version"),
            javaVendor = systemProperty("java.vendor"),
            osName = systemProperty("os.name"),
            osVersion = systemProperty("os.version"),
            osArch = systemProperty("os.arch")
        )
    }

    private fun systemProperty(name: String): String =
        runCatching { System.getProperty(name) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unavailable"
}
