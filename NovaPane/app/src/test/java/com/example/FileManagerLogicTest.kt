package com.example

import com.example.data.ArchivePathValidator
import com.example.data.ConflictAction
import com.example.data.FileTransfer
import com.example.data.NameFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileManagerLogicTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun nameFilterSupportsTextExclusionAndRegex() {
        assertTrue(NameFilter.matches("notes-final.txt", "FINAL"))
        assertFalse(NameFilter.matches("notes-final.txt", "!final"))
        assertTrue(NameFilter.matches("image-42.png", "/\\d+"))
        assertFalse(NameFilter.matches("image-42.png", "!/\\d+"))
        assertTrue(NameFilter.matches("image.png", "!/\\d+"))
        assertFalse(NameFilter.matches("notes.txt", "/["))
    }

    @Test
    fun nameFilterRejectsEmptyExpressions() {
        listOf("!", "/", "!/").forEach { query ->
            assertThrows(IllegalArgumentException::class.java) { NameFilter.validate(query) }
        }
        NameFilter.validate("report")
        NameFilter.validate("/\\d+")
    }

    @Test
    fun archivePathsRejectTraversalAndAbsoluteNames() {
        listOf("../escape.txt", "/tmp/escape.txt", "folder/../../escape.txt", "folder\\escape.txt", "C:/escape.txt").forEach { name ->
            assertThrows("Expected rejection for $name", IllegalArgumentException::class.java) {
                ArchivePathValidator.normalizeEntryName(name)
            }
        }
        assertEquals("assets/info.txt", ArchivePathValidator.normalizeEntryName("assets/info.txt"))
        assertEquals("assets/", ArchivePathValidator.normalizeEntryName("assets/"))
    }

    @Test
    fun extractionTargetStaysInsideDestination() {
        val root = temporaryFolder.newFolder("destination")
        val target = ArchivePathValidator.extractionTarget(root, "nested/file.txt")
        assertEquals(File(root, "nested/file.txt").canonicalFile, target)
        assertThrows(IllegalArgumentException::class.java) {
            ArchivePathValidator.extractionTarget(root, "../outside.txt")
        }
    }

    @Test
    fun copyKeepsBothSidesAndMoveRemovesSource() {
        val root = temporaryFolder.newFolder("transfer")
        val sourceDir = File(root, "source").apply { mkdirs() }
        val targetDir = File(root, "target").apply { mkdirs() }
        val source = File(sourceDir, "note.txt").apply { writeText("original") }
        File(targetDir, "note.txt").writeText("existing")

        val copied = FileTransfer.execute(
            listOf(source.absolutePath), targetDir, isMove = false, conflictAction = ConflictAction.KEEP_BOTH
        )
        assertEquals(1, copied.count)
        assertEquals("original", source.readText())
        assertEquals("existing", File(targetDir, "note.txt").readText())
        assertEquals("original", File(targetDir, "note_copy1.txt").readText())

        val moved = FileTransfer.execute(
            listOf(source.absolutePath), targetDir, isMove = true, conflictAction = ConflictAction.OVERWRITE
        )
        assertEquals(1, moved.count)
        assertFalse(source.exists())
        assertEquals("original", File(targetDir, "note.txt").readText())
    }

    @Test
    fun invalidBatchDoesNotChangeExistingFiles() {
        val root = temporaryFolder.newFolder("invalid-batch")
        val source = File(root, "source.txt").apply { writeText("safe") }
        val target = File(root, "target").apply { mkdirs() }
        File(target, "source.txt").writeText("keep me")
        val missing = File(root, "missing.txt")

        assertThrows(IllegalArgumentException::class.java) {
            FileTransfer.execute(
                listOf(source.absolutePath, missing.absolutePath),
                target,
                isMove = true,
                conflictAction = ConflictAction.OVERWRITE
            )
        }
        assertTrue(source.exists())
        assertEquals("keep me", File(target, "source.txt").readText())
    }

    @Test
    fun folderCannotBeTransferredIntoItsOwnSubtree() {
        val root = temporaryFolder.newFolder("self-transfer")
        val source = File(root, "folder").apply { mkdirs() }
        File(source, "keep.txt").writeText("keep")
        val target = File(source, "nested").apply { mkdirs() }

        assertThrows(IllegalArgumentException::class.java) {
            FileTransfer.execute(
                listOf(source.absolutePath), target, isMove = false, conflictAction = ConflictAction.KEEP_BOTH
            )
        }
        assertTrue(File(source, "keep.txt").exists())
    }
}
