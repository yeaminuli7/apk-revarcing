package com.example.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Small, original ZIP/APK/JAR entry editor.
 *
 * Java's ZIP API cannot safely update an archive in place. This class builds a
 * complete replacement beside the original, verifies it, and only then installs
 * it. Existing entries are streamed from the source archive; new file contents
 * are supplied as bytes or as a local file.
 */
object ZipWorkspace {
    sealed class Change {
        data class PutBytes(val entryName: String, val bytes: ByteArray) : Change()
        data class PutFile(val entryName: String, val sourceFile: File) : Change()
        data class Move(val sourceEntry: String, val targetEntry: String) : Change()
        data class Delete(val entryName: String) : Change()
    }

    data class RewriteResult(
        val added: Int,
        val updated: Int,
        val moved: Int,
        val deleted: Int
    )

    private data class PlannedEntry(
        val sourceName: String?,
        val original: ZipEntry?,
        val bytes: ByteArray? = null,
        val sourceFile: File? = null,
        val isDirectory: Boolean = false
    )

    fun rewrite(archive: File, changes: List<Change>): RewriteResult {
        require(archive.isFile) { "Archive not found: ${archive.name}" }
        require(changes.isNotEmpty()) { "No archive changes supplied" }
        val parent = archive.absoluteFile.parentFile
            ?: throw IOException("Archive has no parent folder")

        var planned = LinkedHashMap<String, PlannedEntry>()
        ZipFile(archive).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                require(!planned.containsKey(entry.name)) {
                    "Archive contains duplicate entry: ${entry.name}"
                }
                planned[entry.name] = PlannedEntry(
                    sourceName = entry.name,
                    original = entry,
                    isDirectory = entry.isDirectory
                )
            }
        }

        var added = 0
        var updated = 0
        var moved = 0
        var deleted = 0

        changes.forEach { change ->
            when (change) {
                is Change.PutBytes -> {
                    val name = normalizeFileEntry(change.entryName)
                    val old = planned[name]
                    requirePathAvailable(planned, name, isDirectory = false)
                    planned[name] = PlannedEntry(
                        sourceName = old?.sourceName,
                        original = old?.original,
                        bytes = change.bytes
                    )
                    if (old == null) added++ else updated++
                }
                is Change.PutFile -> {
                    val name = normalizeFileEntry(change.entryName)
                    require(change.sourceFile.isFile) { "Source file not found: ${change.sourceFile.name}" }
                    require(change.sourceFile.canonicalFile != archive.canonicalFile) {
                        "An archive cannot be added into itself"
                    }
                    val old = planned[name]
                    requirePathAvailable(planned, name, isDirectory = false)
                    planned[name] = PlannedEntry(
                        sourceName = old?.sourceName,
                        original = old?.original,
                        sourceFile = change.sourceFile
                    )
                    if (old == null) added++ else updated++
                }
                is Change.Move -> {
                    val result = moveEntry(planned, change.sourceEntry, change.targetEntry)
                    planned = result.first
                    moved += result.second
                }
                is Change.Delete -> {
                    val name = ArchivePathValidator.normalizeEntryName(change.entryName)
                    val isDirectory = name.endsWith('/')
                    val matches = planned.keys.filter { key ->
                        if (isDirectory) key == name || key.startsWith(name)
                        else key == name
                    }
                    require(matches.isNotEmpty()) { "Archive entry not found: $name" }
                    matches.forEach(planned::remove)
                    deleted += matches.size
                }
            }
        }

        if (added == 0 && updated == 0 && moved == 0 && deleted == 0) {
            return RewriteResult(added, updated, moved, deleted)
        }

        val temporary = File.createTempFile(".novapane-zip-", ".tmp", parent)
        try {
            ZipFile(archive).use { source ->
                BufferedOutputStream(FileOutputStream(temporary)).use { fileOut ->
                    ZipOutputStream(fileOut).use { output ->
                        planned.forEach { (name, item) ->
                            val outputEntry = ZipEntry(name)
                            outputEntry.time = item.original?.time ?: System.currentTimeMillis()
                            item.original?.comment?.let(outputEntry::setComment)
                            if (item.isDirectory) {
                                outputEntry.method = ZipEntry.STORED
                                outputEntry.size = 0L
                                outputEntry.compressedSize = 0L
                                outputEntry.crc = 0L
                            } else {
                                outputEntry.method = ZipEntry.DEFLATED
                            }
                            output.putNextEntry(outputEntry)
                            when {
                                item.bytes != null -> output.write(item.bytes)
                                item.sourceFile != null ->
                                    BufferedInputStream(FileInputStream(item.sourceFile)).use { input ->
                                        input.copyTo(output)
                                    }
                                item.sourceName != null -> {
                                    val sourceEntry = source.getEntry(item.sourceName)
                                        ?: throw IOException("Original archive entry disappeared: ${item.sourceName}")
                                    source.getInputStream(sourceEntry).use { input -> input.copyTo(output) }
                                }
                                else -> throw IOException("No content for archive entry: $name")
                            }
                            output.closeEntry()
                        }
                    }
                }
            }
            verifyArchive(temporary, planned.keys.toList())
            FileTransfer.installStaging(temporary, archive)
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                temporary.deleteOnExit()
            }
        }
        return RewriteResult(added, updated, moved, deleted)
    }

    private fun normalizeFileEntry(rawName: String): String {
        val name = ArchivePathValidator.normalizeEntryName(rawName.trim())
        require(!name.endsWith('/')) { "A file entry cannot end with '/'" }
        return name
    }

    private fun requirePathAvailable(
        planned: Map<String, PlannedEntry>,
        newName: String,
        isDirectory: Boolean
    ) {
        val old = planned[newName]
        if (old != null && old.isDirectory != isDirectory) {
            throw IllegalArgumentException("Entry already exists with a different type: $newName")
        }
        planned.keys.forEach { existing ->
            if (existing == newName) return@forEach
            val fileConflict = !isDirectory &&
                (existing == "$newName/" || existing.startsWith("$newName/"))
            val parentConflict = !existing.endsWith('/') && newName.startsWith("$existing/")
            require(!fileConflict && !parentConflict) {
                "Archive path conflicts with $existing"
            }
        }
    }

    private fun moveEntry(
        current: LinkedHashMap<String, PlannedEntry>,
        rawSource: String,
        rawTarget: String
    ): Pair<LinkedHashMap<String, PlannedEntry>, Int> {
        val source = ArchivePathValidator.normalizeEntryName(rawSource.trim())
        val isDirectory = source.endsWith('/') ||
            (!current.containsKey(source) && current.keys.any { it.startsWith("$source/") })
        val target = ArchivePathValidator.normalizeEntryName(rawTarget.trim())
        if (isDirectory) {
            val directorySource = if (source.endsWith('/')) source else "$source/"
            val directoryTarget = if (target.endsWith('/')) target else "$target/"
            require(directoryTarget != directorySource) { "Entry path is unchanged" }
            require(!directoryTarget.startsWith(directorySource)) {
                "Cannot move a folder into itself"
            }
            val matches = current.keys.filter { it == directorySource || it.startsWith(directorySource) }
            require(matches.isNotEmpty()) { "Archive folder not found: $directorySource" }
            val matchSet = matches.toSet()
            val replacements = matches.associateWith { oldName ->
                directoryTarget + oldName.removePrefix(directorySource)
            }
            val outsideTargets = replacements.values.filter { it !in matchSet }
            outsideTargets.forEach { newName ->
                require(!current.containsKey(newName) || newName in matchSet) {
                    "Archive entry already exists: $newName"
                }
            }
            val result = LinkedHashMap<String, PlannedEntry>()
            current.forEach { (oldName, item) ->
                val newName = replacements[oldName] ?: oldName
                require(!result.containsKey(newName)) { "Archive path collision: $newName" }
                result[newName] = item
            }
            return result to matches.size
        }

        require(!source.endsWith('/')) { "Folder path must end with '/'" }
        require(current.containsKey(source)) { "Archive entry not found: $source" }
        val normalizedTarget = ArchivePathValidator.normalizeEntryName(rawTarget.trim())
        require(!normalizedTarget.endsWith('/')) { "A file entry cannot end with '/'" }
        require(normalizedTarget != source) { "Entry path is unchanged" }
        require(!current.containsKey(normalizedTarget)) {
            "Archive entry already exists: $normalizedTarget"
        }
        requirePathAvailable(current, normalizedTarget, isDirectory = false)
        val result = LinkedHashMap<String, PlannedEntry>()
        current.forEach { (name, item) ->
            result[if (name == source) normalizedTarget else name] = item
        }
        return result to 1
    }

    private fun verifyArchive(file: File, expectedNames: List<String>) {
        ZipFile(file).use { zip ->
            val actualNames = mutableListOf<String>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                actualNames.add(entry.name)
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                    }
                }
            }
            require(actualNames == expectedNames) { "Rebuilt archive failed verification" }
        }
    }
}
