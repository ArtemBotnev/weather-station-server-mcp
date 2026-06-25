package com.artembotnev.mcp.weatherstation.config

import java.util.Properties
import kotlin.io.path.Path
import kotlin.io.path.inputStream
import kotlin.io.path.exists

private const val DEFAULT_PROPERTIES_FILE = "local.properties"
private const val WEATHER_SERVER_BASE_URL = "weather.server.baseUrl"
private const val WEATHER_ARCHIVE_POLL_INTERVAL_MINUTES = "weather.archive.pollIntervalMinutes"
private const val WEATHER_ARCHIVE_RETENTION_DAYS = "weather.archive.retentionDays"
private const val WEATHER_ARCHIVE_STORAGE_FILE = "weather.archive.storageFile"
private const val MCP_SERVER_HOST = "mcp.server.host"
private const val MCP_SERVER_PORT = "mcp.server.port"
private const val MCP_SERVER_PATH = "mcp.server.path"
private const val MCP_DNS_REBINDING_PROTECTION = "mcp.server.enableDnsRebindingProtection"
private const val MCP_ALLOWED_HOSTS = "mcp.server.allowedHosts"
private const val MCP_ALLOWED_ORIGINS = "mcp.server.allowedOrigins"

private const val DEFAULT_MCP_SERVER_HOST = "0.0.0.0"
private const val DEFAULT_MCP_SERVER_PORT = 8081
private const val DEFAULT_MCP_SERVER_PATH = "/mcp"
private const val DEFAULT_MCP_DNS_REBINDING_PROTECTION = false
private const val DEFAULT_WEATHER_ARCHIVE_POLL_INTERVAL_MINUTES = 5L
private const val DEFAULT_WEATHER_ARCHIVE_RETENTION_DAYS = 7L
private const val DEFAULT_WEATHER_ARCHIVE_STORAGE_FILE = "data_storage/weather-archive.json"

class PropertiesConfigLoader(
    private val propertiesFile: String = DEFAULT_PROPERTIES_FILE,
) {
    fun load(): AppConfig {
        val path = Path(propertiesFile)
        require(path.exists()) {
            "Configuration file '$propertiesFile' was not found. Create it from local.properties.example."
        }

        val properties = Properties().apply {
            path.inputStream().use(::load)
        }

        val baseUrl = properties.getRequired(WEATHER_SERVER_BASE_URL)
        val weatherArchivePollIntervalMinutes = properties.parseLong(WEATHER_ARCHIVE_POLL_INTERVAL_MINUTES)
            ?: DEFAULT_WEATHER_ARCHIVE_POLL_INTERVAL_MINUTES
        val weatherArchiveRetentionDays = properties.parseLong(WEATHER_ARCHIVE_RETENTION_DAYS)
            ?: DEFAULT_WEATHER_ARCHIVE_RETENTION_DAYS
        val weatherArchiveStorageFile = properties.getOptional(WEATHER_ARCHIVE_STORAGE_FILE)
            ?.trim()
            .orEmpty()
            .ifBlank { DEFAULT_WEATHER_ARCHIVE_STORAGE_FILE }
        val mcpServerHost = properties.getOptional(MCP_SERVER_HOST)?.trim().orEmpty().ifBlank { DEFAULT_MCP_SERVER_HOST }
        val mcpServerPort = properties.parseInt(MCP_SERVER_PORT) ?: DEFAULT_MCP_SERVER_PORT
        val mcpServerPath = normalizePath(properties.getOptional(MCP_SERVER_PATH) ?: DEFAULT_MCP_SERVER_PATH)
        val enableDnsRebindingProtection = properties.parseBoolean(MCP_DNS_REBINDING_PROTECTION)
            ?: DEFAULT_MCP_DNS_REBINDING_PROTECTION
        val allowedHosts = properties.getOptionalList(MCP_ALLOWED_HOSTS)
        val allowedOrigins = properties.getOptionalList(MCP_ALLOWED_ORIGINS)

        require(mcpServerPort in 1..65535) {
            "Property '$MCP_SERVER_PORT' must be between 1 and 65535."
        }
        require(weatherArchivePollIntervalMinutes > 0) {
            "Property '$WEATHER_ARCHIVE_POLL_INTERVAL_MINUTES' must be greater than 0."
        }
        require(weatherArchiveRetentionDays > 0) {
            "Property '$WEATHER_ARCHIVE_RETENTION_DAYS' must be greater than 0."
        }

        return AppConfig(
            weatherServerBaseUrl = baseUrl.trim().trimEnd('/'),
            weatherArchivePollIntervalMinutes = weatherArchivePollIntervalMinutes,
            weatherArchiveRetentionDays = weatherArchiveRetentionDays,
            weatherArchiveStorageFile = weatherArchiveStorageFile,
            mcpServerHost = mcpServerHost,
            mcpServerPort = mcpServerPort,
            mcpServerPath = mcpServerPath,
            mcpEnableDnsRebindingProtection = enableDnsRebindingProtection,
            mcpAllowedHosts = allowedHosts,
            mcpAllowedOrigins = allowedOrigins,
        )
    }

    private fun Properties.getRequired(key: String): String {
        return getProperty(key)?.takeIf { it.isNotBlank() }
            ?: error("Required property '$key' is missing in '$propertiesFile'.")
    }

    private fun Properties.getOptional(key: String): String? {
        return getProperty(key)?.takeIf { it.isNotBlank() }
    }

    private fun Properties.getOptionalList(key: String): List<String>? {
        return getOptional(key)
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            ?.ifEmpty { null }
    }

    private fun Properties.parseInt(key: String): Int? {
        val value = getOptional(key) ?: return null
        return value.toIntOrNull() ?: error("Property '$key' must be a valid integer.")
    }

    private fun Properties.parseLong(key: String): Long? {
        val value = getOptional(key) ?: return null
        return value.toLongOrNull() ?: error("Property '$key' must be a valid integer.")
    }

    private fun Properties.parseBoolean(key: String): Boolean? {
        val value = getOptional(key) ?: return null
        return value.toBooleanStrictOrNull() ?: error("Property '$key' must be either 'true' or 'false'.")
    }

    private fun normalizePath(path: String): String {
        val normalized = path.trim()
        require(normalized.isNotEmpty()) {
            "Property '$MCP_SERVER_PATH' must not be blank."
        }

        return if (normalized.startsWith('/')) {
            normalized
        } else {
            "/$normalized"
        }
    }
}
