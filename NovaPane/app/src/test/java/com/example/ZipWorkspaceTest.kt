package com.example

import com.example.data.ZipWorkspace
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ZipWorkspaceTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun editsAddMoveAndDeleteEntriesWithoutLosingOtherContent() {
        val archive = temporaryFolder.newFile("sample.zip")
        writeArchive(
            archive,
            linkedMapOf(
                "keep.txt" to "keep".toByteArray(),
                "old.txt" to "old".toByteArray(),
                "remove.txt" to "remove".toByteArray()
            )
        )

        val result = ZipWorkspace.rewrite(
            archive,
            listOf(
                ZipWorkspace.Change.PutBytes("new.txt", "new".toByteArray()),
                ZipWorkspace.Change.PutBytes("keep.txt", "updated".toByteArray()),
                ZipWorkspace.Change.Move("old.txt", "nested/renamed.txt"),
                ZipWorkspace.Change.Delete("remove.txt")
            )
        )

        assertEquals(1, result.added)
        assertEquals(1, result.updated)
        assertEquals(1, result.moved)
        assertEquals(1, result.deleted)
        assertEquals(
            mapOf("keep.txt" to "updated", "new.txt" to "new", "nested/renamed.txt" to "old"),
            readTextEntries(archive)
        )
    }

    @Test
    fun localFileCanBeAddedAtANestedEntryPath() {
        val archive = temporaryFolder.newFile("add.zip")
        writeArchive(archive, linkedMapOf("existing.txt" to "existing".toByteArray()))
        val source = temporaryFolder.newFile("source.txt").apply { writeText("from disk") }

        val result = ZipWorkspace.rewrite(
            archive,
            listOf(ZipWorkspace.Change.PutFile("nested/source.txt", source))
        )

        assertEquals(1, result.added)
        assertEquals("from disk", readTextEntries(archive)["nested/source.txt"])
        assertEquals("existing", readTextEntries(archive)["existing.txt"])
    }

    @Test
    fun movingFolderMovesAllDescendants() {
        val archive = temporaryFolder.newFile("folders.zip")
        writeArchive(
            archive,
            linkedMapOf(
                "folder/" to ByteArray(0),
                "folder/a.txt" to "a".toByteArray(),
                "folder/nested/b.txt" to "b".toByteArray(),
                "other.txt" to "other".toByteArray()
            )
        )

        ZipWorkspace.rewrite(
            archive,
            listOf(ZipWorkspace.Change.Move("folder/", "moved/"))
        )

        val entries = readTextEntries(archive)
        assertEquals("a", entries["moved/a.txt"])
        assertEquals("b", entries["moved/nested/b.txt"])
        assertEquals("other", entries["other.txt"])
        assertFalse(entries.keys.any { it.startsWith("folder/") })
    }

    @Test
    fun invalidBatchLeavesOriginalArchiveUntouched() {
        val archive = temporaryFolder.newFile("atomic.zip")
        writeArchive(archive, linkedMapOf("safe.txt" to "safe".toByteArray()))
        val before = archive.readBytes()

        assertThrows(IllegalArgumentException::class.java) {
            ZipWorkspace.rewrite(
                archive,
                listOf(
                    ZipWorkspace.Change.PutBytes("new.txt", "new".toByteArray()),
                    ZipWorkspace.Change.Move("missing.txt", "other.txt")
                )
            )
        }

        assertArrayEquals(before, archive.readBytes())
        assertEquals(mapOf("safe.txt" to "safe"), readTextEntries(archive))
    }

    @Test
    fun unsafeEntryNamesAreRejectedBeforeReplacement() {
        val archive = temporaryFolder.newFile("safe.zip")
        writeArchive(archive, linkedMapOf("safe.txt" to "safe".toByteArray()))
        val before = archive.readBytes()

        assertThrows(IllegalArgumentException::class.java) {
            ZipWorkspace.rewrite(
                archive,
                listOf(ZipWorkspace.Change.PutBytes("../escape.txt", "bad".toByteArray()))
            )
        }

        assertArrayEquals(before, archive.readBytes())
        assertTrue(File(archive.parentFile, "escape.txt").exists().not())
    }

    private fun writeArchive(file: File, entries: LinkedHashMap<String, ByteArray>) {
        ZipOutputStream(file.outputStream()).use { output ->
            entries.forEach { (name, bytes) ->
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
    }

    private fun readTextEntries(file: File): Map<String, String> {
        val result = linkedMapOf<String, String>()
        ZipFile(file).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (!entry.isDirectory) {
                    result[entry.name] = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }
                }
            }
        }
        return result
    }
}
