package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.FileCategory
import com.example.data.FileEntry
import com.example.ui.theme.LocalNovaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

data class EntryVisual(
    val icon: ImageVector,
    val tint: Color,
    val badgeText: String? = null
)

@Composable
fun entryVisualStyle(entry: FileEntry, isActivePane: Boolean): EntryVisual {
    val c = LocalNovaColors.current
    if (entry.isDirectory) {
        val folderColor = if (isActivePane) c.folderTint else c.inactiveFolderTint
        return EntryVisual(Icons.Rounded.Folder, folderColor, null)
    }
    val ext = entry.extension
    return when {
        ext in setOf("json", "yaml", "yml", "toml", "properties", "env") ->
            EntryVisual(Icons.Rounded.DataObject, c.configTint, ext.uppercase().take(4))
        ext == "smali" ->
            EntryVisual(Icons.Rounded.Code, c.codeTint, "SML")
        ext in setOf("xml", "kt", "java", "sh", "py", "js", "ts", "sql", "html", "css", "gradle", "kts") ->
            EntryVisual(Icons.Rounded.Code, c.codeTint, ext.uppercase().take(4))
        ext in setOf("db", "sqlite", "sqlite3") ->
            EntryVisual(Icons.Rounded.Storage, c.dbTint, "DB")
        ext in setOf("apk", "apks", "xapk", "aab") ->
            EntryVisual(Icons.Rounded.Android, c.apkTint, ext.uppercase().take(4))
        ext in setOf("zip", "jar", "rar", "7z", "tar", "gz", "bz2", "xz") ->
            EntryVisual(Icons.Rounded.FolderZip, c.archiveTint, ext.uppercase().take(4))
        ext in setOf("md", "txt", "log", "csv") ->
            EntryVisual(Icons.Rounded.Description, c.docTint, ext.uppercase().take(4))
        else -> {
            val (icon, tint) = fileCategoryIconAndColor(entry.category)
            EntryVisual(icon, tint, null)
        }
    }
}

@Composable
fun fileCategoryIconAndColor(category: FileCategory): Pair<ImageVector, Color> {
    val c = LocalNovaColors.current
    return when (category) {
        FileCategory.FOLDER -> Icons.Rounded.Folder to c.folderTint
        FileCategory.APK -> Icons.Rounded.Android to c.apkTint
        FileCategory.ARCHIVE -> Icons.Rounded.FolderZip to c.archiveTint
        FileCategory.CODE -> Icons.Rounded.Code to c.codeTint
        FileCategory.DATABASE -> Icons.Rounded.Storage to c.dbTint
        FileCategory.IMAGE -> Icons.Rounded.Image to c.mediaTint
        FileCategory.AUDIO -> Icons.Rounded.AudioFile to c.mediaTint
        FileCategory.VIDEO -> Icons.Rounded.VideoFile to c.mediaTint
        FileCategory.PDF -> Icons.Rounded.PictureAsPdf to c.danger
        FileCategory.TEXT -> Icons.Rounded.Description to c.docTint
        FileCategory.BINARY -> Icons.Rounded.Memory to c.warning
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val group = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(group.toDouble())
    return if (group == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", value, units[group])
}

private val dateFormat = SimpleDateFormat("yy-MM-dd HH:mm", Locale.US)

fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return "--"
    return dateFormat.format(Date(ms))
}

fun formatDisplayPath(rawPath: String, rootPath: String, extPath: String?): String {
    return when {
        rawPath == rootPath -> "/Workspace"
        rawPath.startsWith("$rootPath/") -> "/Workspace/${rawPath.removePrefix("$rootPath/")}"
        extPath != null && rawPath == extPath -> "/External"
        extPath != null && rawPath.startsWith("$extPath/") -> "/External/${rawPath.removePrefix("$extPath/")}"
        else -> rawPath
    }
}
