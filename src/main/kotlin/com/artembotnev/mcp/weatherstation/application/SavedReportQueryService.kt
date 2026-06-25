package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.SavedReportDocument
import com.artembotnev.mcp.weatherstation.model.SavedReportReadResult
import com.artembotnev.mcp.weatherstation.model.SavedReportSearchResult
import com.artembotnev.mcp.weatherstation.model.SavedReportSummary
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.readText

class SavedReportQueryService(
    private val baseDirProvider: () -> Path = { MarkdownReportFileService.detectRuntimeBaseDir() },
) {
    fun searchReports(
        fileName: String?,
        reportType: String?,
        sourceTool: String?,
        createdFrom: String?,
        createdTo: String?,
        reportFrom: String?,
        reportTo: String?,
        query: String?,
        limit: Int,
        includePreview: Boolean,
    ): SavedReportSearchResult {
        require(limit > 0) { "Argument 'limit' must be greater than 0." }
        val createdRange = parseRange("createdFrom", createdFrom, "createdTo", createdTo)
        val reportRange = parseRange("reportFrom", reportFrom, "reportTo", reportTo)
        val normalizedQuery = query?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()
        val documents = loadAllDocuments()
            .asSequence()
            .filter { document -> fileName == null || document.fileName.equals(fileName.trim(), ignoreCase = true) }
            .filter { document -> reportType == null || document.reportType.equals(reportType.trim(), ignoreCase = true) }
            .filter { document -> sourceTool == null || document.sourceTool?.equals(sourceTool.trim(), ignoreCase = true) == true }
            .filter { document -> createdRange == null || matchesCreatedRange(document, createdRange.first, createdRange.second) }
            .filter { document -> reportRange == null || matchesReportRange(document, reportRange.first, reportRange.second) }
            .filter { document -> normalizedQuery == null || matchesQuery(document, normalizedQuery) }
            .sortedByDescending { parseInstant(it.createdAt) ?: Instant.MIN }
            .toList()

        return SavedReportSearchResult(
            totalFound = documents.size,
            reports = documents.take(limit).map { document ->
                SavedReportSummary(
                    fileName = document.fileName,
                    filePath = document.filePath,
                    title = document.title,
                    reportType = document.reportType,
                    createdAt = document.createdAt,
                    reportTime = document.reportTime,
                    reportFrom = document.reportFrom,
                    reportTo = document.reportTo,
                    sourceTool = document.sourceTool,
                    preview = if (includePreview) buildPreview(document.content) else null,
                )
            },
        )
    }

    fun readReports(fileNames: List<String>): SavedReportReadResult {
        require(fileNames.isNotEmpty()) { "Argument 'fileNames' must contain at least one file name." }
        val normalizedNames = fileNames.map { fileName ->
            val trimmed = fileName.trim()
            require(trimmed.isNotEmpty()) { "Argument 'fileNames' must not contain blank values." }
            require(!trimmed.contains('/') && !trimmed.contains('\\')) {
                "File names must not contain path separators."
            }
            trimmed.lowercase()
        }
        val documentsByName = loadAllDocuments().associateBy { it.fileName.lowercase() }
        val missing = normalizedNames.filter { it !in documentsByName }
        require(missing.isEmpty()) {
            "Saved report file(s) not found: ${missing.joinToString(", ")}"
        }

        val documents = normalizedNames.mapNotNull(documentsByName::get)
        return SavedReportReadResult(
            totalRead = documents.size,
            reports = documents,
        )
    }

    private fun loadAllDocuments(): List<SavedReportDocument> {
        val reportsDir = baseDirProvider().resolve(REPORTS_DIRECTORY_NAME)
        if (!reportsDir.exists() || !reportsDir.isDirectory()) {
            return emptyList()
        }

        Files.list(reportsDir).use { paths ->
            return paths
                .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".md", ignoreCase = true) }
                .map(::parseDocument)
                .toList()
                .sortedByDescending { parseInstant(it.createdAt) ?: Instant.MIN }
        }
    }

    private fun parseDocument(path: Path): SavedReportDocument {
        val content = path.readText()
        val lines = content.lines()
        val title = lines.firstOrNull()?.removePrefix("# ")?.trim().orEmpty().ifBlank { path.fileName.toString() }

        var reportType = "unknown"
        var createdAt = ""
        var reportTime: String? = null
        var reportFrom: String? = null
        var reportTo: String? = null
        var sourceTool: String? = null

        lines.drop(1).forEach { line ->
            if (line == "## Report") {
                return@forEach
            }
            when {
                line.startsWith("- Report type: ") -> reportType = line.removePrefix("- Report type: ").trim()
                line.startsWith("- Created at: ") -> createdAt = line.removePrefix("- Created at: ").trim()
                line.startsWith("- Report time: ") -> reportTime = line.removePrefix("- Report time: ").trim()
                line.startsWith("- Report from: ") -> reportFrom = line.removePrefix("- Report from: ").trim()
                line.startsWith("- Report to: ") -> reportTo = line.removePrefix("- Report to: ").trim()
                line.startsWith("- Source tool: ") -> sourceTool = line.removePrefix("- Source tool: ").trim()
            }
        }

        val body = content.substringAfter("## Report", "").trim()
        return SavedReportDocument(
            fileName = path.name,
            filePath = path.toAbsolutePath().toString(),
            title = title,
            reportType = reportType,
            createdAt = createdAt,
            reportTime = reportTime,
            reportFrom = reportFrom,
            reportTo = reportTo,
            sourceTool = sourceTool,
            content = body,
        )
    }

    private fun matchesCreatedRange(document: SavedReportDocument, from: Instant?, to: Instant?): Boolean {
        val createdAt = parseInstant(document.createdAt) ?: return false
        return !createdAt.isBefore(from ?: Instant.MIN) && !createdAt.isAfter(to ?: Instant.MAX)
    }

    private fun matchesReportRange(document: SavedReportDocument, from: Instant?, to: Instant?): Boolean {
        val fallback = parseInstant(document.createdAt) ?: return false
        val documentFrom = parseInstant(document.reportFrom) ?: fallback
        val documentTo = parseInstant(document.reportTo) ?: documentFrom
        val queryFrom = from ?: Instant.MIN
        val queryTo = to ?: Instant.MAX
        return documentFrom <= queryTo && documentTo >= queryFrom
    }

    private fun matchesQuery(document: SavedReportDocument, query: String): Boolean {
        return listOfNotNull(
            document.fileName,
            document.title,
            document.reportType,
            document.createdAt,
            document.reportTime,
            document.reportFrom,
            document.reportTo,
            document.sourceTool,
            document.content,
        ).any { value -> value.lowercase().contains(query) }
    }

    private fun buildPreview(content: String): String? {
        val normalized = content
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(" ")
        if (normalized.isBlank()) {
            return null
        }
        return if (normalized.length <= PREVIEW_LENGTH) {
            normalized
        } else {
            normalized.take(PREVIEW_LENGTH - 1).trimEnd() + ELLIPSIS
        }
    }

    private fun parseRange(
        fromName: String,
        fromValue: String?,
        toName: String,
        toValue: String?,
    ): Pair<Instant?, Instant?>? {
        val from = parseInstant(fromValue)
        val to = parseInstant(toValue)
        if (from == null && to == null) {
            return null
        }
        require(from == null || to == null || !from.isAfter(to)) {
            "Argument '$fromName' must be earlier than or equal to '$toName'."
        }
        return from to to
    }

    private fun parseInstant(value: String?): Instant? {
        val normalized = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { OffsetDateTime.parse(normalized).toInstant() }
            .recoverCatching { Instant.parse(normalized) }
            .getOrNull()
    }

    companion object {
        private const val REPORTS_DIRECTORY_NAME = "reports"
        private const val PREVIEW_LENGTH = 220
        private const val ELLIPSIS = "..."
    }
}
