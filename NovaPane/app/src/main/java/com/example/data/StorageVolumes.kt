package com.example.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File

/**
 * Single source of truth for physical storage volumes (internal, SD card,
 * USB OTG). This replaces the old drawer logic that listed the internal
 * storage root, every public sub-folder (Download, Pictures, ...) and "/"
 * as if they were separate devices, each with its own duplicated capacity bar.
 *
 * Public shortcut folders are *not* volumes; see
 * [WorkspaceRepository.publicStorageDirectories].
 */
object StorageVolumes {

    fun list(context: Context): List<StorageStats> {
        val results = mutableListOf<StorageStats>()
        val seen = mutableSetOf<String>()

        fun add(stats: StorageStats) {
            val key = runCatching { File(stats.path).canonicalPath }
                .getOrElse { stats.path }
            if (seen.add(key)) results += stats
        }

        val manager = runCatching {
            context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        }.getOrNull()

        manager?.storageVolumes.orEmpty()
            .filter { volume ->
                volume.state == Environment.MEDIA_MOUNTED ||
                    volume.state == Environment.MEDIA_MOUNTED_READ_ONLY
            }
            .forEach { volume ->
                val directory = volumeDirectory(volume) ?: return@forEach
                val path = directory.absolutePath
                if (path.isBlank()) return@forEach

                val description = volumeDescription(context, volume)
                val isPrimary = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                    runCatching { volume.isPrimary }.getOrDefault(false))
                val removable = runCatching { volume.isRemovable }.getOrDefault(false)
                val uuid = runCatching { volume.uuid }.getOrNull()

                val kind = when {
                    isPrimary -> StorageKind.INTERNAL
                    isUsbLike(path, description) -> StorageKind.USB
                    removable -> StorageKind.SD_CARD
                    else -> StorageKind.SD_CARD
                }
                val label = when {
                    kind == StorageKind.INTERNAL -> "Internal storage"
                    description != null && !description.equals(path, ignoreCase = true) -> description
                    kind == StorageKind.USB -> uuid?.let { "USB storage ($it)" } ?: "USB storage"
                    else -> uuid?.let { "SD card ($it)" } ?: "SD card"
                }

                val (total, free) = runCatching {
                    val stat = StatFs(path)
                    stat.totalBytes to stat.availableBytes
                }.getOrDefault(0L to 0L)

                add(
                    StorageStats(
                        label = label,
                        path = path,
                        totalBytes = total,
                        usedBytes = (total - free).coerceAtLeast(0L),
                        freeBytes = free,
                        kind = kind,
                        removable = removable,
                        description = description,
                        uuid = uuid
                    )
                )
            }

        // Fallback for devices/emulators where the primary volume reports no
        // directory through the public API.
        if (results.none { it.kind == StorageKind.INTERNAL }) {
            @Suppress("DEPRECATION")
            val primary = Environment.getExternalStorageDirectory()
            val (total, free) = runCatching {
                val stat = StatFs(primary.absolutePath)
                stat.totalBytes to stat.availableBytes
            }.getOrDefault(0L to 0L)
            add(
                StorageStats(
                    label = "Internal storage",
                    path = primary.absolutePath,
                    totalBytes = total,
                    usedBytes = (total - free).coerceAtLeast(0L),
                    freeBytes = free,
                    kind = StorageKind.INTERNAL
                )
            )
        }
        return results
    }

    /** Primary shared-storage directory, or null when nothing is mounted. */
    fun primaryDirectory(context: Context): File? =
        list(context).firstOrNull { it.kind == StorageKind.INTERNAL }?.let { File(it.path) }
            ?: runCatching {
                @Suppress("DEPRECATION")
                Environment.getExternalStorageDirectory()
                    .takeIf { it.exists() }
            }.getOrNull()

    private fun volumeDirectory(volume: android.os.storage.StorageVolume): File? {
        // StorageVolume.getDirectory() is public from API 30 (Android 11).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching { volume.directory }.getOrNull()
        }
        // Pre-Android-11 fallback via the reflective legacy path (best effort).
        return runCatching {
            val method = volume.javaClass.getMethod("getPath")
            (method.invoke(volume) as? String)?.let { File(it) }
        }.getOrNull()
    }

    private fun volumeDescription(
        context: Context,
        volume: android.os.storage.StorageVolume
    ): String? {
        // StorageVolume.getDescription(Context) is public from API 29.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching { volume.getDescription(context) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun isUsbLike(path: String, description: String?): Boolean {
        if (description?.contains("usb", ignoreCase = true) == true) return true
        val normalized = path.lowercase()
        return normalized.startsWith("/mnt/media_rw/") ||
            normalized.startsWith("/mnt/usb") ||
            normalized.contains("/usb")
    }
}
