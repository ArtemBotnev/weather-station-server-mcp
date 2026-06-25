package com.artembotnev.mcp.weatherstation.application

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MarkdownReportFileServiceTest {
    @Test
    fun `saveReport creates markdown file in reports directory with metadata`() {
        val tempDir = createTempDirectory()
        val clock = Clock.fixed(Instant.parse("2026-06-25T09:15:30Z"), ZoneId.of("Europe/Moscow"))
        val service = MarkdownReportFileService(
            clock = clock,
            baseDirProvider = { tempDir },
        )

        val saved = service.saveReport(
            reportType = "period_summary",
            reportMarkdown = """
            Температура росла в течение утра.

            - Температура: 18 -> 23 °C
            - Влажность: 60 -> 55 %
            """.trimIndent(),
            reportTime = "2026-06-25 05:00-12:00 Europe/Moscow",
            reportFrom = "2026-06-25T05:00:00+03:00",
            reportTo = "2026-06-25T12:00:00+03:00",
            title = "Morning weather report",
            sourceTool = "get_weather_period_summary",
        )

        val expectedPath = tempDir.resolve("reports").resolve("period-summary-2026-06-25_12-15-30.md")
        assertEquals(expectedPath.toAbsolutePath().toString(), saved.filePath)
        assertTrue(expectedPath.exists())

        val content = expectedPath.readText()
        assertTrue(content.contains("# Morning weather report"))
        assertTrue(content.contains("- Report type: period_summary"))
        assertTrue(content.contains("- Created at: 2026-06-25T12:15:30+03:00"))
        assertTrue(content.contains("- Report time: 2026-06-25 05:00-12:00 Europe/Moscow"))
        assertTrue(content.contains("- Report from: 2026-06-25T05:00:00+03:00"))
        assertTrue(content.contains("- Report to: 2026-06-25T12:00:00+03:00"))
        assertTrue(content.contains("- Source tool: get_weather_period_summary"))
        assertTrue(content.contains("## Report"))
        assertTrue(content.contains("Температура росла в течение утра."))
    }

    @Test
    fun `saveReport rejects inverted report interval`() {
        val tempDir = createTempDirectory()
        val service = MarkdownReportFileService(
            clock = Clock.fixed(Instant.parse("2026-06-25T09:15:30Z"), ZoneId.of("Europe/Moscow")),
            baseDirProvider = { tempDir },
        )

        val error = assertFailsWith<IllegalArgumentException> {
            service.saveReport(
                reportType = "period_summary",
                reportMarkdown = "text",
                reportTime = null,
                reportFrom = "2026-06-25T12:00:00+03:00",
                reportTo = "2026-06-25T05:00:00+03:00",
                title = null,
                sourceTool = null,
            )
        }

        assertTrue(error.message.orEmpty().contains("reportFrom"))
    }

    @Test
    fun `resolveRuntimeBaseDir uses working directory when runtime location is not a jar`() {
        val workingDir = Path("/tmp/workdir")
        val classesDir = Path("/tmp/build/classes/kotlin/main")

        val resolved = MarkdownReportFileService.resolveRuntimeBaseDir(
            runtimeLocation = classesDir,
            workingDir = workingDir,
        )

        assertEquals(workingDir, resolved)
    }
}
