package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.SavedMarkdownReport
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.io.path.writeText

class MarkdownReportFileService(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val baseDirProvider: () -> java.nio.file.Path = { detectRuntimeBaseDir() },
) {
    fun saveReport(
        reportType: String,
        reportMarkdown: String,
        reportTime: String?,
        reportFrom: String?,
        reportTo: String?,
        title: String?,
        sourceTool: String?,
    ): SavedMarkdownReport {
        val normalizedReportFrom = reportFrom?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedReportTo = reportTo?.trim()?.takeIf { it.isNotEmpty() }
        val parsedReportFrom = parseInstant(normalizedReportFrom)
        val parsedReportTo = parseInstant(normalizedReportTo)
        require(normalizedReportFrom == null || parsedReportFrom != null) {
            "Argument 'reportFrom' must be a valid ISO-8601 datetime."
        }
        require(normalizedReportTo == null || parsedReportTo != null) {
            "Argument 'reportTo' must be a valid ISO-8601 datetime."
        }
        require(parsedReportFrom == null || parsedReportTo == null || !parsedReportFrom.isAfter(parsedReportTo)) {
            "Argument 'reportFrom' must be earlier than or equal to 'reportTo'."
        }

        val createdAt = OffsetDateTime.now(clock)
        val safeReportType = sanitizeReportType(reportType)
        val effectiveTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Weather report"
        val fileName = "$safeReportType-${FILE_NAME_FORMATTER.format(createdAt)}.md"
        val reportsDir = baseDirProvider().resolve(REPORTS_DIRECTORY_NAME)
        reportsDir.createDirectories()
        val reportPath = reportsDir.resolve(fileName)
        reportPath.writeText(
            buildMarkdown(
                title = effectiveTitle,
                reportType = reportType.trim(),
                createdAt = createdAt.toString(),
                reportTime = reportTime?.trim()?.takeIf { it.isNotEmpty() },
                reportFrom = normalizedReportFrom,
                reportTo = normalizedReportTo,
                sourceTool = sourceTool?.trim()?.takeIf { it.isNotEmpty() },
                reportMarkdown = reportMarkdown.trim(),
            ),
        )

        return SavedMarkdownReport(
            reportType = reportType.trim(),
            title = effectiveTitle,
            createdAt = createdAt.toString(),
            reportTime = reportTime?.trim()?.takeIf { it.isNotEmpty() },
            reportFrom = normalizedReportFrom,
            reportTo = normalizedReportTo,
            sourceTool = sourceTool?.trim()?.takeIf { it.isNotEmpty() },
            fileName = fileName,
            filePath = reportPath.toAbsolutePath().toString(),
        )
    }

    private fun buildMarkdown(
        title: String,
        reportType: String,
        createdAt: String,
        reportTime: String?,
        reportFrom: String?,
        reportTo: String?,
        sourceTool: String?,
        reportMarkdown: String,
    ): String {
        return buildString {
            append("# ")
            appendLine(title)
            appendLine()
            appendLine("- Report type: $reportType")
            appendLine("- Created at: $createdAt")
            reportTime?.let { appendLine("- Report time: $it") }
            reportFrom?.let { appendLine("- Report from: $it") }
            reportTo?.let { appendLine("- Report to: $it") }
            sourceTool?.let { appendLine("- Source tool: $it") }
            appendLine()
            appendLine("## Report")
            appendLine()
            appendLine(reportMarkdown)
        }.trim()
    }

    companion object {
        private const val REPORTS_DIRECTORY_NAME = "reports"
        private val FILE_NAME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

        internal fun detectRuntimeBaseDir(
            referenceClass: Class<*> = MarkdownReportFileService::class.java,
            workingDir: java.nio.file.Path = Path(System.getProperty("user.dir")),
        ): java.nio.file.Path {
            val runtimeLocation = runCatching {
                referenceClass.protectionDomain?.codeSource?.location?.toURI()?.let(java.nio.file.Paths::get)
            }.getOrNull()
            return resolveRuntimeBaseDir(runtimeLocation, workingDir)
        }

        internal fun resolveRuntimeBaseDir(
            runtimeLocation: java.nio.file.Path?,
            workingDir: java.nio.file.Path,
        ): java.nio.file.Path {
            return if (runtimeLocation != null && runtimeLocation.isRegularFile()) {
                runtimeLocation.parent ?: workingDir
            } else {
                workingDir
            }
        }

        private fun sanitizeReportType(reportType: String): String {
            val normalized = reportType
                .trim()
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
            return normalized.ifBlank { "report" }
        }

        private fun parseInstant(value: String?): Instant? {
            val normalized = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { OffsetDateTime.parse(normalized).toInstant() }
                .recoverCatching { Instant.parse(normalized) }
                .getOrNull()
        }
    }
}
