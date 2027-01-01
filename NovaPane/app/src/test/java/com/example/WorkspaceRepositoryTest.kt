package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.PrivilegedMode
import com.example.data.SortField
import com.example.data.SortOrder
import com.example.data.WorkspaceRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.json.JSONArray
import org.json.JSONObject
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
    fun androidDataIsPrivilegedOnEveryVolume() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)

        // Internal volume, SD card volume and USB media_rw volume must all
        // be classified as protected (Root/Shizuku territory) ...
        assertTrue(repository.isPrivilegedPath("/storage/emulated/0/Android/data/com.example.app"))
        assertTrue(repository.isPrivilegedPath("/storage/1234-ABCD/Android/data/com.example.app"))
        assertTrue(repository.isPrivilegedPath("/mnt/media_rw/8013-83C4/Android/obb/com.example.app"))
        assertTrue(repository.isPrivilegedPath("/"))
        // ... while ordinary shared folders are not.
        assertFalse(repository.isPrivilegedPath("/storage/emulated/0/Download"))
        assertFalse(repository.isPrivilegedPath("/storage/emulated/0/DCIM/Camera"))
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

    @Test
    fun sharedStorageParentsAreNotNavigationRoots() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)

        assertFalse(repository.isNavigationRoot("/storage/emulated/0"))
        assertFalse(repository.isNavigationRoot("/storage/emulated"))
        assertFalse(repository.isNavigationRoot("/storage"))
        assertTrue(repository.isNavigationRoot("/"))
    }

    @Test
    fun rootBrowsingDoesNotGrantPrivilegedMutationAccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)
        val previousMode = repository.privilegedMode
        repository.setPrivilegedMode(PrivilegedMode.NONE)
        try {
            // Robolectric runs on a host filesystem whose / is readable. The
            // policy must follow that ordinary read permission, while writes
            // still require an explicitly enabled privileged backend.
            assertTrue(repository.canBrowsePath("/"))
            assertFalse(repository.canAccessPath("/"))
        } finally {
            repository.setPrivilegedMode(previousMode)
        }
    }

    @Test
    fun readableRootCanBeListedWithoutEnablingPrivilegedBackend() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)
        val previousMode = repository.privilegedMode
        repository.setPrivilegedMode(PrivilegedMode.NONE)
        try {
            assumeTrue(repository.canBrowsePath("/"))
            val root = repository.listDirectory(
                "/", showHidden = true, sortField = SortField.NAME, sortOrder = SortOrder.ASC
            ).getOrThrow()
            assertTrue("Root listing must include the visible system folders", root.any { it.name == "etc" })
        } finally {
            repository.setPrivilegedMode(previousMode)
        }
    }

    @Test
    fun protectedStorageRemainsProtectedWhileParentsAreBrowsable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)

        assertFalse(repository.isPrivilegedPath("/storage/emulated"))
        assertFalse(repository.isPrivilegedPath("/storage"))
        assertTrue(repository.isPrivilegedPath("/storage/emulated/0/Android/data"))
        assertTrue(repository.isPrivilegedPath("/storage/emulated/0/Android/obb"))
    }

    @Test
    fun savedNullProviderMetadataStaysNullInsteadOfBecomingTargetApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = WorkspaceRepository(context)
        val prefs = context.getSharedPreferences("novapane_prefs", Context.MODE_PRIVATE)
        val key = "document_storages_json"
        val previous = prefs.getString(key, null)
        try {
            val stored = JSONArray()
            stored.put(
                JSONObject()
                    .put("label", "home")
                    .put("uri", "content://com.termux.documents/tree/primary%3ANovaPane")
                    .put("targetPackage", JSONObject.NULL)
                    .put("providerAuthority", JSONObject.NULL)
            )
            // Older builds could write the literal string "null" after a
            // failed read. It must be treated the same way as JSON null.
            stored.put(
                JSONObject()
                    .put("label", "legacy")
                    .put("uri", "content://com.example.documents/tree/primary%3ADocs")
                    .put("targetPackage", "null")
                    .put("providerAuthority", "null")
            )
            prefs.edit().putString(key, stored.toString()).commit()

            val entries = repository.getDocumentStorages()
            assertEquals(2, entries.size)
            entries.forEach {
                assertNull(it.targetPackage)
                assertNull(it.providerAuthority)
            }
            // A user-granted SAF root must not enter target-app verification.
            assertTrue(repository.verifyTargetDocumentStorage(entries.first()).isSuccess)
        } finally {
            if (previous == null) prefs.edit().remove(key).commit()
            else prefs.edit().putString(key, previous).commit()
        }
    }
}
