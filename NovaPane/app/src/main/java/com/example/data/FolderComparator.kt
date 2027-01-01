package com.example.data

import java.io.File
import java.io.IOException

/** Recursive, content-based folder comparison with a bounded result set. */
object FolderComparator {
    private const val MAX_ENTRIES = 5_000

    fun compare(leftDir: File, rightDir: File): List<FolderCompareItem> {
        require(leftDir.isDirectory) { "Left path is not a folder" }
        require(rightDir.isDirectory) { "Right path is not a folder" }
        val left = flatten(leftDir)
        val right = flatten(rightDir)
        val names = (left.keys + right.keys).sortedBy { it.lowercase() }
        return names.map { name ->
            val leftFile = left[name]
            val rightFile = right[name]
            val isDirectory = leftFile?.isDirectory ?: rightFile!!.isDirectory
            val status = when {
                leftFile == null -> CompareStatus.ONLY_RIGHT
                rightFile == null -> CompareStatus.ONLY_LEFT
                leftFile.isDirectory != rightFile.isDirectory -> CompareStatus.MODIFIED
                leftFile.isDirectory -> CompareStatus.SAME
                filesHaveSameContent(leftFile, rightFile) -> CompareStatus.SAME
                else -> CompareStatus.MODIFIED
            }
            FolderCompareItem(
                relativeName = name,
                isDirectory = isDirectory,
                leftEntry = leftFile?.toEntry(),
                rightEntry = rightFile?.toEntry(),
                status = status
            )
        }
    }

    private fun flatten(root: File): Map<String, File> {
        val result = linkedMapOf<String, File>()
        root.walkTopDown().forEach { file ->
            if (file == root) return@forEach
            if (result.size >= MAX_ENTRIES) {
                throw IOException("Folder comparison is limited to $MAX_ENTRIES entries")
            }
            val relative = file.relativeTo(root).path.replace(File.separatorChar, '/')
            result[relative] = file
        }
        return result
    }

    private fun filesHaveSameContent(left: File, right: File): Boolean {
        if (left.length() != right.length()) return false
        if (left.length() == 0L) return true
        left.inputStream().buffered().use { leftInput ->
            right.inputStream().buffered().use { rightInput ->
                val leftBuffer = ByteArray(32 * 1024)
                val rightBuffer = ByteArray(32 * 1024)
                while (true) {
                    val leftRead = leftInput.read(leftBuffer)
                    val rightRead = rightInput.read(rightBuffer)
                    if (leftRead != rightRead) return false
                    if (leftRead < 0) return true
                    for (index in 0 until leftRead) {
                        if (leftBuffer[index] != rightBuffer[index]) return false
                    }
                }
            }
        }
        return true
    }

    private fun File.toEntry() = FileEntry(
        name = name,
        path = absolutePath,
        isDirectory = isDirectory,
        sizeBytes = if (isDirectory) 0L else length(),
        lastModifiedMs = lastModified(),
        permissions = ""
    )
}
