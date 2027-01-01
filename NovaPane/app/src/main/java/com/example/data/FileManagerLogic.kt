package com.example.data

import java.io.File
import java.io.IOException
import java.util.UUID

/** Small, deliberately original name-filter language used by both panels. */
object NameFilter {
    fun validate(query: String) {
        val value = query.trim()
        if (value.isEmpty()) return
        when {
            value == "!" || value == "/" || value == "!/" ->
                throw IllegalArgumentException("Enter text or a regular expression after the prefix")
            value.startsWith("!/") -> Regex(value.substring(2))
            value.startsWith("/") -> Regex(value.substring(1))
        }
    }

    /**
     * Plain text is case-insensitive. Leading ! excludes text, / uses a regex,
     * and !/ uses a negated regex. Invalid expressions never crash composition.
     */
    fun matches(name: String, query: String): Boolean {
        val value = query.trim()
        if (value.isEmpty()) return true
        return try {
            when {
                value.startsWith("!/") ->
                    !Regex(value.substring(2), RegexOption.IGNORE_CASE).containsMatchIn(name)
                value.startsWith("/") ->
                    Regex(value.substring(1), RegexOption.IGNORE_CASE).containsMatchIn(name)
                value.startsWith("!") ->
                    !name.contains(value.substring(1), ignoreCase = true)
                else -> name.contains(value, ignoreCase = true)
            }
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

/** Validates ZIP entry names before any filesystem write is attempted. */
object ArchivePathValidator {
    fun normalizeEntryName(rawName: String): String {
        require(rawName.isNotEmpty()) { "Archive entry name is empty" }
        require(!rawName.contains('\u0000')) { "Archive entry contains a NUL character" }
        require(!rawName.startsWith('/') && !rawName.startsWith('\\')) {
            "Absolute archive paths are not allowed"
        }
        // A backslash is ambiguous on Android and other platforms; reject it rather
        // than silently changing the meaning of an entry.
        require(!rawName.contains('\\')) { "Backslashes are not allowed in archive paths" }

        val isDirectory = rawName.endsWith('/')
        val path = if (isDirectory) rawName.dropLast(1) else rawName
        require(path.isNotEmpty()) { "Archive entry has no name" }
        val segments = path.split('/')
        require(segments.none { it.isEmpty() || it == "." || it == ".." }) {
            "Archive entry contains an unsafe path segment"
        }
        require(!Regex("^[A-Za-z]:$").matches(segments.first())) {
            "Windows drive paths are not allowed"
        }
        return path + if (isDirectory) "/" else ""
    }

    fun extractionTarget(root: File, rawName: String): File {
        val normalized = normalizeEntryName(rawName)
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, normalized).canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        require(target.path == canonicalRoot.path || target.path.startsWith(rootPrefix)) {
            "Archive entry would be extracted outside the destination"
        }
        return target
    }

    fun isSafeEntryName(rawName: String): Boolean =
        runCatching { normalizeEntryName(rawName) }.isSuccess
}

data class TransferSummary(val count: Int, val bytes: Long)

/**
 * Filesystem transfer implementation kept separate from Android so it can be
 * tested with ordinary JUnit tests. Copies are staged beside the destination;
 * an existing destination is not deleted until the staged copy is complete.
 */
object FileTransfer {
    fun execute(
        sourcePaths: List<String>,
        targetDir: File,
        isMove: Boolean,
        conflictAction: ConflictAction
    ): TransferSummary {
        require(sourcePaths.isNotEmpty()) { "Select at least one item" }
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Could not create destination folder")
        }
        require(targetDir.isDirectory) { "Destination is not a folder" }
        val target = targetDir.canonicalFile
        val sources = sourcePaths.map { File(it).canonicalFile }.distinct()

        // Validate the complete batch before changing the filesystem.
        sources.forEach { source ->
            require(source.exists()) { "Source missing: ${source.name}" }
            require(source != target) { "Cannot transfer a folder to itself" }
            if (source.isDirectory && isWithin(source, target)) {
                throw IllegalArgumentException("Cannot transfer a folder into itself")
            }
        }

        var count = 0
        var bytes = 0L
        for (source in sources) {
            var destination = File(target, source.name)
            require(destination.canonicalFile != source) { "Source and destination are identical" }
            if (destination.exists()) {
                when (conflictAction) {
                    ConflictAction.SKIP -> continue
                    ConflictAction.OVERWRITE -> Unit
                    ConflictAction.KEEP_BOTH -> destination = uniqueSibling(target, source.name)
                }
            }

            val size = treeSize(source)
            // A same-filesystem rename avoids an unnecessary copy for the common
            // move case. If it is not possible, the staged copy below is used.
            if (isMove && !destination.exists() && source.renameTo(destination)) {
                count++
                bytes += size
                continue
            }

            val staging = temporarySibling(target, ".novapane-transfer-")
            try {
                copyTree(source, staging)
                installStaging(staging, destination)
                if (isMove) deleteSource(source)
                count++
                bytes += size
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }
        return TransferSummary(count, bytes)
    }

    fun copyTree(source: File, destination: File): Long {
        require(source.exists()) { "Source missing: ${source.name}" }
        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) {
                throw IOException("Could not create folder: ${destination.name}")
            }
            require(destination.isDirectory) { "Destination is not a folder" }
            val children = source.listFiles() ?: throw IOException("Cannot read folder: ${source.name}")
            var total = 0L
            children.forEach { child ->
                total += copyTree(child, File(destination, child.name))
            }
            destination.setLastModified(source.lastModified())
            return total
        }

        destination.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Could not create parent folder")
            }
        }
        var total = 0L
        source.inputStream().buffered().use { input ->
            destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    output.write(buffer, 0, read)
                    total += read
                }
            }
        }
        destination.setLastModified(source.lastModified())
        return total
    }

    private fun isWithin(parent: File, child: File): Boolean {
        val parentPath = parent.canonicalPath
        val childPath = child.canonicalPath
        return childPath == parentPath || childPath.startsWith(parentPath + File.separator)
    }

    private fun treeSize(file: File): Long {
        if (file.isFile) return file.length()
        val children = file.listFiles() ?: return 0L
        return children.sumOf { treeSize(it) }
    }

    private fun uniqueSibling(dir: File, originalName: String): File {
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        val extension = if (dot > 0) originalName.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = File(dir, "${base}_copy$index$extension")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun temporarySibling(dir: File, prefix: String): File =
        File(dir, "$prefix${UUID.randomUUID()}.tmp")

    fun installStaging(staging: File, destination: File) {
        val backup = if (destination.exists()) {
            temporarySibling(destination.parentFile, ".novapane-backup-")
        } else null
        try {
            if (backup != null && !destination.renameTo(backup)) {
                throw IOException("Could not prepare the existing destination")
            }
            if (!staging.renameTo(destination)) {
                throw IOException("Could not install the transferred item")
            }
            backup?.deleteRecursively()
        } catch (error: Exception) {
            // Best-effort rollback: never leave the user without the old item if
            // installation failed before the new destination was installed.
            if (backup != null && backup.exists() && !destination.exists()) {
                backup.renameTo(destination)
            }
            throw error
        }
    }

    private fun deleteSource(source: File) {
        val deleted = if (source.isDirectory) source.deleteRecursively() else source.delete()
        if (!deleted && source.exists()) {
            throw IOException("Copied item could not be removed from its source: ${source.name}")
        }
    }
}
