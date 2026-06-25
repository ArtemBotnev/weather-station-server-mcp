package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class SavedMarkdownReport(
    val reportType: String,
    val title: String,
    val createdAt: String,
    val reportTime: String? = null,
    val reportFrom: String? = null,
    val reportTo: String? = null,
    val sourceTool: String? = null,
    val fileName: String,
    val filePath: String,
)
