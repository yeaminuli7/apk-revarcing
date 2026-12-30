package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.WorkspaceRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkspaceRepositoryTest {
    @Test
    fun appOwnedWorkspaceIsNotMisclassifiedAsPrivileged() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)

        assertFalse(repository.isPrivilegedPath(repository.rootDir.absolutePath))
        assertTrue(repository.canAccessPath(repository.rootDir.absolutePath))
        assertTrue(repository.isPrivilegedPath("/data/user/0/another.app/files"))
    }

    @Test
    fun zipCreationExcludesItselfAndExtractionRestoresFiles() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val repository = WorkspaceRepository(context)
            val base = File(context.filesDir, "repository-test-${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val source = File(base, "source").apply { mkdirs() }
                File(source, "hello.txt").writeText("hello")
                val output = File(source, "bundle.zip")

                val compressed = repository.compressToZip(listOf(source.absolutePath), output.absolutePath)
                assertTrue(compressed.exceptionOrNull()?.toString().orEmpty(), compressed.isSuccess)
                ZipFile(output).use { zip ->
                    assertNotNull(zip.getEntry("source/hello.txt"))
                    assertNull(zip.getEntry("source/bundle.zip"))
                    assertTrue(
                        java.util.Collections.list(zip.entries()).none { it.name.contains(".novapane-archive-") }
                    )
                }

                val destination = File(base, "destination").apply { mkdirs() }
                val extracted = repository.extractFromArchive(output.absolutePath, null, destination.absolutePath)
                assertEquals(1, extracted.getOrThrow())
                assertEquals("hello", File(destination, "source/hello.txt").readText())
            } finally {
                base.deleteRecursively()
            }
        }
    }

    @Test
    fun trashAndRestoreRoundTripPreservesContent() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val repository = WorkspaceRepository(context)
            val base = File(context.filesDir, "repository-trash-${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val original = File(base, "note.txt").apply { writeText("restore me") }
                assertEquals(1, repository.deleteOrTrash(listOf(original.absolutePath), false).getOrThrow())
                assertFalse(original.exists())
                val trashed = repository.recycleBinDir.listFiles().orEmpty().single { it.name.endsWith("_note.txt") }
                assertEquals("restore me", trashed.readText())

                assertEquals(1, repository.restoreFromTrash(listOf(trashed.absolutePath)).getOrThrow())
                assertEquals("restore me", original.readText())
                assertFalse(trashed.exists())
            } finally {
                base.deleteRecursively()
            }
        }
    }

    @Test
    fun unsafeArchiveIsRejectedBeforeAnyEntryIsWritten() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val repository = WorkspaceRepository(context)
            val base = File(context.filesDir, "repository-security-${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val archive = File(base, "unsafe.zip")
                ZipOutputStream(archive.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("good.txt"))
                    zip.write("good".toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("../escape.txt"))
                    zip.write("bad".toByteArray())
                    zip.closeEntry()
                }
                val destination = File(base, "destination").apply { mkdirs() }

                val result = repository.extractFromArchive(archive.absolutePath, null, destination.absolutePath)
                assertTrue(result.isFailure)
                assertFalse(File(destination, "good.txt").exists())
                assertFalse(File(base, "escape.txt").exists())
            } finally {
                base.deleteRecursively()
            }
        }
    }
}
