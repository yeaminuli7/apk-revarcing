package com.example

import com.example.data.CompareStatus
import com.example.data.FolderComparator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderComparatorTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun comparisonUsesContentNotJustSizeAndTimestamp() {
        val root = temporaryFolder.newFolder("compare")
        val left = File(root, "left").apply { mkdirs() }
        val right = File(root, "right").apply { mkdirs() }
        val leftFile = File(left, "same-size.txt").apply { writeText("aaaa") }
        val rightFile = File(right, "same-size.txt").apply { writeText("bbbb") }
        rightFile.setLastModified(leftFile.lastModified())

        val result = FolderComparator.compare(left, right)
        assertEquals(1, result.size)
        assertEquals(CompareStatus.MODIFIED, result.single().status)

        rightFile.writeText("aaaa")
        assertEquals(CompareStatus.SAME, FolderComparator.compare(left, right).single().status)
    }

    @Test
    fun comparisonIncludesNestedFilesAndOneSidedEntries() {
        val root = temporaryFolder.newFolder("nested-compare")
        val left = File(root, "left").apply { mkdirs() }
        val right = File(root, "right").apply { mkdirs() }
        File(left, "folder").apply { mkdirs() }.let { File(it, "left.txt").writeText("left") }
        File(right, "folder").apply { mkdirs() }.let { File(it, "right.txt").writeText("right") }

        val result = FolderComparator.compare(left, right)
        assertEquals(
            listOf("folder", "folder/left.txt", "folder/right.txt"),
            result.map { it.relativeName }.sorted()
        )
        assertEquals(CompareStatus.ONLY_LEFT, result.first { it.relativeName == "folder/left.txt" }.status)
        assertEquals(CompareStatus.ONLY_RIGHT, result.first { it.relativeName == "folder/right.txt" }.status)
    }
}
