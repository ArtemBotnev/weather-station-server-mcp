package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class SavedReportSearchResult(
    val totalFound: Int,
    val reports: List<SavedReportSummary>,
)

@Serializable
data class SavedReportSummary(
    val fileName: String,
    val filePath: String,
    val title: String,
    val reportType: String,
    val createdAt: String,
    val reportTime: String? = null,
    val reportFrom: String? = null,
    val reportTo: String? = null,
    val sourceTool: String? = null,
    val preview: String? = null,
)

@Serializable
data class SavedReportReadResult(
    val totalRead: Int,
    val reports: List<SavedReportDocument>,
)

@Serializable
data class SavedReportDocument(
    val fileName: String,
    val filePath: String,
    val title: String,
    val reportType: String,
    val createdAt: String,
    val reportTime: String? = null,
    val reportFrom: String? = null,
    val reportTo: String? = null,
    val sourceTool: String? = null,
    val content: String,
)
