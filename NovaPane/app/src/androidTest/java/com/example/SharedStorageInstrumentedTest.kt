package com.example

import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.SortField
import com.example.data.SortOrder
import com.example.data.WorkspaceRepository
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs only on a device/emulator with all-files access granted. The smoke
 * workflow grants that access with Android's documented appops testing command.
 */
@RunWith(AndroidJUnit4::class)
class SharedStorageInstrumentedTest {

    @Test
    fun sharedStorageOperations() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = WorkspaceRepository(context)
        val root = repository.deviceStorageDir ?: error("Shared storage is not mounted")
        assumeTrue("Grant all-files access before running this test", repository.hasStorageAccess())

        val unique = "NovaPaneStorageTest${System.currentTimeMillis()}"
        val publicNames = listOf(
            Environment.DIRECTORY_DOWNLOADS,
            Environment.DIRECTORY_DOCUMENTS,
            Environment.DIRECTORY_PICTURES
        )
        var createdRoot: File? = null
        try {
            val rootFolder = repository.createFolder(root.absolutePath, unique).getOrThrow()
            createdRoot = rootFolder
            assertTrue(rootFolder.isDirectory)

            val source = repository.createFile(rootFolder.absolutePath, "source.txt", "shared-storage-ok")
                .getOrThrow()
            assertEquals("shared-storage-ok", source.readText())
            val renamed = repository.rename(source.absolutePath, "renamed.txt").getOrThrow()
            assertTrue(renamed.isFile)

            val destination = repository.createFolder(rootFolder.absolutePath, "destination").getOrThrow()
            assertEquals(
                1,
                repository.copyOrMove(listOf(renamed.absolutePath), destination.absolutePath, isMove = true)
                    .getOrThrow()
            )
            val moved = File(destination, "renamed.txt")
            assertFalse(renamed.exists())
            assertTrue(moved.isFile)

            val rootEntries = repository.listDirectory(
                root.absolutePath,
                showHidden = true,
                sortField = SortField.NAME,
                sortOrder = SortOrder.ASC
            ).getOrThrow()
            assertTrue(rootEntries.any { it.name == unique })

            // Moving a shared file into the private recycle bin must fall back
            // to copy+delete when the two storage volumes differ.
            assertEquals(1, repository.deleteOrTrash(listOf(moved.absolutePath), permanent = false).getOrThrow())
            assertFalse(moved.exists())
            val trashEntries = repository.listDirectory(
                repository.recycleBinDir.absolutePath,
                showHidden = true,
                sortField = SortField.NAME,
                sortOrder = SortOrder.ASC
            ).getOrThrow()
            val trashEntry = trashEntries.single { it.originalPathForTrash == moved.absolutePath }
            assertEquals(1, repository.restoreFromTrash(listOf(trashEntry.path)).getOrThrow())
            assertTrue(moved.isFile)
            assertEquals(1, repository.deleteOrTrash(listOf(moved.absolutePath), permanent = true).getOrThrow())
            assertFalse(moved.exists())

            // Exercise ordinary shared-storage directories, not just a custom
            // folder at the device root.
            publicNames.forEach { name ->
                val directory = File(root, name)
                if (!directory.exists()) assertTrue(directory.mkdirs())
                val fileName = "${unique}_${name}.txt"
                val file = repository.createFile(directory.absolutePath, fileName, "shared-ok").getOrThrow()
                assertTrue(file.isFile)
                val entries = repository.listDirectory(
                    directory.absolutePath,
                    showHidden = true,
                    sortField = SortField.NAME,
                    sortOrder = SortOrder.ASC
                ).getOrThrow()
                assertTrue(entries.any { it.path == file.absolutePath })
                assertEquals(1, repository.deleteOrTrash(listOf(file.absolutePath), permanent = true).getOrThrow())
                assertFalse(file.exists())
            }

            val resultDir = File(root, "NovaPaneSmoke").apply { mkdirs() }
            File(resultDir, "instrumentation-result.txt").writeText("STORAGE_OPERATIONS_OK\n")
        } finally {
            createdRoot?.deleteRecursively()
            publicNames.forEach { name ->
                File(root, name).listFiles()?.filter { it.name.startsWith(unique) }?.forEach { it.deleteRecursively() }
            }
        }
    }

    @Test
    fun archiveEditingOperations() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = WorkspaceRepository(context)
        val root = repository.deviceStorageDir ?: error("Shared storage is not mounted")
        assumeTrue("Grant all-files access before running this test", repository.hasStorageAccess())

        val folder = repository.createFolder(root.absolutePath, "NovaPaneArchiveTest${System.currentTimeMillis()}")
            .getOrThrow()
        try {
            val archive = File(folder, "roundtrip.zip")
            ZipOutputStream(archive.outputStream()).use { output ->
                listOf(
                    "note.txt" to "before",
                    "obsolete.txt" to "delete me",
                    "folder/a.txt" to "nested"
                ).forEach { (name, value) ->
                    output.putNextEntry(ZipEntry(name))
                    output.write(value.toByteArray())
                    output.closeEntry()
                }
            }
            val added = File(folder, "added.txt").apply { writeText("added") }

            assertEquals(
                1,
                repository.addFilesToArchive(archive.absolutePath, "nested", listOf(added.absolutePath)).getOrThrow()
            )
            repository.writeTextFile(
                filePath = archive.absolutePath,
                content = "after",
                archiveFilePath = archive.absolutePath,
                archiveEntryPath = "note.txt"
            ).getOrThrow()
            repository.moveArchiveEntry(archive.absolutePath, "folder/a.txt", "moved/a.txt").getOrThrow()
            repository.deleteArchiveEntry(archive.absolutePath, "obsolete.txt").getOrThrow()

            assertEquals(
                "after",
                repository.readTextFile(
                    archive.absolutePath,
                    archive.absolutePath,
                    "note.txt"
                ).getOrThrow()
            )
            assertEquals(
                "added",
                repository.readTextFile(archive.absolutePath, archive.absolutePath, "nested/added.txt").getOrThrow()
            )
            assertEquals(
                "nested",
                repository.readTextFile(archive.absolutePath, archive.absolutePath, "moved/a.txt").getOrThrow()
            )
            val entries = repository.listArchiveEntries(
                archive.absolutePath,
                "",
                SortField.NAME,
                SortOrder.ASC
            ).getOrThrow()
            assertTrue(entries.none { it.archiveEntryPath == "obsolete.txt" })

            val resultDir = File(root, "NovaPaneSmoke").apply { mkdirs() }
            File(resultDir, "archive-instrumentation-result.txt").writeText("ARCHIVE_OPERATIONS_OK\n")
        } finally {
            folder.deleteRecursively()
        }
    }
}
