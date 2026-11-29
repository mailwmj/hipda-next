package net.jejer.hipda.ui.designsystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilledTextFieldScanTest {

    @Test
    fun productionSources_useFilledFields() {
        val sourceRoot = listOf(File("src/main"), File("hipda/src/main")).first(File::isDirectory)
        val files = sourceRoot.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java", "xml") }.toList()
        assertTrue("No production Kotlin sources under ${sourceRoot.absolutePath}", files.any { it.extension == "kt" })
        val violations = files.flatMap { file ->
            forbiddenLines(file.readText()).map { line -> "${file.relativeTo(sourceRoot)}:$line" }
        }
        assertTrue("Use HiFilledTextField in production:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun scanner_reportsImportsAndCallsWithLineNumbers() {
        assertEquals(listOf(1, 4), forbiddenLines(
            """
            import androidx.compose.material3.OutlinedTextField as OldField
            import net.jejer.hipda.ui.designsystem.HiFilledTextField
            HiFilledTextField(value = "")
            androidx.compose.material3.OutlinedTextField(value = "")
            """.trimIndent(),
        ))
        assertTrue(forbiddenLines("HiFilledTextField(value = \"\")").isEmpty())
    }

    private fun forbiddenLines(source: String): List<Int> =
        source.lineSequence().mapIndexedNotNull { index, line ->
            (index + 1).takeIf { "OutlinedTextField" in line }
        }.toList()
}
