package com.example

import com.example.data.DevToolsEngine
import com.example.data.WorkspaceRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun additionIsCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun safeFileNameAcceptsPlainNames() {
        assertEquals(
            "notes final.txt",
            WorkspaceRepository.requireSafeFileName("  notes final.txt  ")
        )
    }

    @Test
    fun safeFileNameRejectsPathsAndTraversal() {
        val invalidNames = listOf(
            "", " ", ".", "..", "../escape", "/tmp/escape",
            "folder/file", "folder\\file", "bad\u0000name"
        )
        invalidNames.forEach { name ->
            assertThrows("Expected rejection for: $name", IllegalArgumentException::class.java) {
                WorkspaceRepository.requireSafeFileName(name)
            }
        }
    }

    @Test
    fun hexDecoderHandlesPrefixAndWhitespace() {
        assertEquals("A\u0000B", DevToolsEngine.hexToText("0x41 00 42"))
        assertEquals("Hello", DevToolsEngine.hexToText("48 65 6c 6c 6f"))
    }

    @Test
    fun hexDecoderRejectsMalformedInput() {
        listOf("4", "4G", "00x041").forEach { input ->
            assertThrows("Expected rejection for: $input", IllegalArgumentException::class.java) {
                DevToolsEngine.hexToText(input)
            }
        }
    }
}
