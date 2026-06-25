package com.artembotnev.mcp.weatherstation.application

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SavedReportQueryServiceTest {
    @Test
    fun `searchReports finds reports by report interval and text query`() {
        val tempDir = createTempDirectory()
        MarkdownReportFileService(
            clock = Clock.fixed(Instant.parse("2026-06-25T09:15:30Z"), ZoneId.of("Europe/Moscow")),
            baseDirProvider = { tempDir },
        ).saveReport(
            reportType = "period_summary",
            reportMarkdown = "Температура для Yard росла утром.",
            reportTime = "Утро 25 июня",
            reportFrom = "2026-06-25T05:00:00+03:00",
            reportTo = "2026-06-25T12:00:00+03:00",
            title = "Morning Yard report",
            sourceTool = "get_weather_period_summary",
        )
        MarkdownReportFileService(
            clock = Clock.fixed(Instant.parse("2026-06-25T09:15:31Z"), ZoneId.of("Europe/Moscow")),
            baseDirProvider = { tempDir },
        ).saveReport(
            reportType = "period_summary",
            reportMarkdown = "Вечером влажность снижалась.",
            reportTime = "Вечер 25 июня",
            reportFrom = "2026-06-25T18:00:00+03:00",
            reportTo = "2026-06-25T21:00:00+03:00",
            title = "Evening report",
            sourceTool = "get_weather_period_summary",
        )

        val queryService = SavedReportQueryService(baseDirProvider = { tempDir })

        val result = queryService.searchReports(
            fileName = null,
            reportType = "period_summary",
            sourceTool = "get_weather_period_summary",
            createdFrom = null,
            createdTo = null,
            reportFrom = "2026-06-25T06:00:00+03:00",
            reportTo = "2026-06-25T10:00:00+03:00",
            query = "yard",
            limit = 20,
            includePreview = true,
        )

        assertEquals(1, result.totalFound)
        val report = result.reports.single()
        assertEquals("Morning Yard report", report.title)
        assertEquals("2026-06-25T05:00:00+03:00", report.reportFrom)
        assertTrue(report.preview?.contains("Yard", ignoreCase = true) == true)
    }

    @Test
    fun `readReports returns full content for requested files`() {
        val tempDir = createTempDirectory()
        val saveService = MarkdownReportFileService(
            clock = Clock.fixed(Instant.parse("2026-06-25T09:15:30Z"), ZoneId.of("Europe/Moscow")),
            baseDirProvider = { tempDir },
        )
        val saved = saveService.saveReport(
            reportType = "outdoor_report",
            reportMarkdown = "Полный текст отчёта для чтения.",
            reportTime = "2026-06-25 09:00 Europe/Moscow",
            reportFrom = null,
            reportTo = null,
            title = "Outdoor report",
            sourceTool = "get_outdoor_weather_report",
        )

        val queryService = SavedReportQueryService(baseDirProvider = { tempDir })
        val result = queryService.readReports(listOf(saved.fileName))

        assertEquals(1, result.totalRead)
        val report = result.reports.single()
        assertEquals(saved.fileName, report.fileName)
        assertEquals("Outdoor report", report.title)
        assertTrue(report.content.contains("Полный текст отчёта"))
    }

    @Test
    fun `searchReports falls back to createdAt when report interval is absent`() {
        val tempDir = createTempDirectory()
        val saveService = MarkdownReportFileService(
            clock = Clock.fixed(Instant.parse("2026-06-25T09:15:30Z"), ZoneId.of("Europe/Moscow")),
            baseDirProvider = { tempDir },
        )
        saveService.saveReport(
            reportType = "generic",
            reportMarkdown = "Текст без интервала.",
            reportTime = null,
            reportFrom = null,
            reportTo = null,
            title = "Generic report",
            sourceTool = "save_weather_report_markdown",
        )

        val queryService = SavedReportQueryService(baseDirProvider = { tempDir })
        val result = queryService.searchReports(
            fileName = null,
            reportType = null,
            sourceTool = null,
            createdFrom = null,
            createdTo = null,
            reportFrom = "2026-06-25T12:00:00+03:00",
            reportTo = "2026-06-25T12:30:00+03:00",
            query = null,
            limit = 20,
            includePreview = false,
        )

        assertEquals(1, result.totalFound)
        assertEquals("Generic report", result.reports.single().title)
        assertEquals(null, result.reports.single().preview)
    }
}
