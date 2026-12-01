package com.zoya.ai

import com.zoya.ai.data.CodingWorkspaceManager
import com.zoya.ai.data.WorkspaceWriteOutcome
import com.zoya.ai.model.CodingLanguageOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CodingWorkspaceManagerTest {

    @Test
    fun sanitizeRelativePathBlocksTraversal() {
        assertNull(CodingWorkspaceManager.sanitizeRelativePath("../secrets.txt"))
        assertNull(CodingWorkspaceManager.sanitizeRelativePath("src/../../etc/passwd"))
        assertNull(CodingWorkspaceManager.sanitizeRelativePath("   "))
        assertEquals("src/Main.kt", CodingWorkspaceManager.sanitizeRelativePath("/src\\Main.kt"))
    }

    @Test
    fun requiresExplicitConfirmationBeforeOverwritingExistingFiles() {
        val tempRoot = Files.createTempDirectory("zoya_ws_test").toFile()
        try {
            val firstWrite = CodingWorkspaceManager.writeFilesSafely(
                rootDir = tempRoot,
                filesToWrite = mapOf("src/App.kt" to "fun main() = println(1)"),
                allowOverwrite = false
            )
            assertTrue(firstWrite is WorkspaceWriteOutcome.Written)

            val conflictWrite = CodingWorkspaceManager.writeFilesSafely(
                rootDir = tempRoot,
                filesToWrite = mapOf("src/App.kt" to "fun main() = println(2)"),
                allowOverwrite = false
            )
            assertTrue(conflictWrite is WorkspaceWriteOutcome.OverwriteConfirmationNeeded)
            assertEquals(
                listOf("src/App.kt"),
                (conflictWrite as WorkspaceWriteOutcome.OverwriteConfirmationNeeded).existingPaths
            )

            // Ensure original content was NOT modified before confirmation
            assertEquals("fun main() = println(1)", CodingWorkspaceManager.readFile(tempRoot, "src/App.kt"))

            val confirmedWrite = CodingWorkspaceManager.writeFilesSafely(
                rootDir = tempRoot,
                filesToWrite = mapOf("src/App.kt" to "fun main() = println(2)"),
                allowOverwrite = true
            )
            assertTrue(confirmedWrite is WorkspaceWriteOutcome.Written)
            assertEquals("fun main() = println(2)", CodingWorkspaceManager.readFile(tempRoot, "src/App.kt"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun parsesMultipleFileBlocksFromGeminiCodingResponse() {
        val raw = """
            Here is a starter Kotlin utility and test.
            [FILE:src/MathUtil.kt]
            fun add(a: Int, b: Int) = a + b
            [/FILE]
            [FILE:../unsafe.kt]
            evil()
            [/FILE]
        """.trimIndent()

        val parsed = CodingWorkspaceManager.parseAiCodingResponse(raw, CodingLanguageOption.KOTLIN)
        assertTrue(parsed.explanation.contains("starter Kotlin utility"))
        assertTrue(parsed.files.containsKey("src/MathUtil.kt"))
        assertEquals("fun add(a: Int, b: Int) = a + b", parsed.files["src/MathUtil.kt"])
    }
}
