package com.artembotnev.mcp.weatherstation.config

data class AppConfig(
    val weatherServerBaseUrl: String,
    val weatherArchivePollIntervalMinutes: Long,
    val weatherArchiveRetentionDays: Long,
    val weatherArchiveStorageFile: String,
    val mcpServerHost: String,
    val mcpServerPort: Int,
    val mcpServerPath: String,
    val mcpEnableDnsRebindingProtection: Boolean,
    val mcpAllowedHosts: List<String>?,
    val mcpAllowedOrigins: List<String>?,
)
