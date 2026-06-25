package com.artembotnev.mcp.weatherstation.config

import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PropertiesConfigLoaderTest {
    @Test
    fun `loads weather server base url and applies remote server defaults`() = runTest {
        val tempDir = createTempDirectory()
        val configFile = tempDir.resolve("local.properties")
        configFile.writeText("weather.server.baseUrl=http://localhost:8080/\n")

        val config = PropertiesConfigLoader(configFile.toString()).load()

        assertEquals("http://localhost:8080", config.weatherServerBaseUrl)
        assertEquals(5L, config.weatherArchivePollIntervalMinutes)
        assertEquals(7L, config.weatherArchiveRetentionDays)
        assertEquals("data_storage/weather-archive.json", config.weatherArchiveStorageFile)
        assertEquals("0.0.0.0", config.mcpServerHost)
        assertEquals(8081, config.mcpServerPort)
        assertEquals("/mcp", config.mcpServerPath)
        assertEquals(false, config.mcpEnableDnsRebindingProtection)
        assertEquals(null, config.mcpAllowedHosts)
        assertEquals(null, config.mcpAllowedOrigins)
    }

    @Test
    fun `loads explicit mcp server settings`() = runTest {
        val tempDir = createTempDirectory()
        val configFile = tempDir.resolve("local.properties")
        configFile.writeText(
            """
            weather.server.baseUrl=http://localhost:8080/
            weather.archive.pollIntervalMinutes=10
            weather.archive.retentionDays=14
            weather.archive.storageFile=/tmp/weather.json
            mcp.server.host=127.0.0.1
            mcp.server.port=9090
            mcp.server.path=api/mcp
            mcp.server.enableDnsRebindingProtection=true
            mcp.server.allowedHosts=example.com, api.example.com
            mcp.server.allowedOrigins=https://inspector.example.com, https://chat.example.com
            """.trimIndent(),
        )

        val config = PropertiesConfigLoader(configFile.toString()).load()

        assertEquals(10L, config.weatherArchivePollIntervalMinutes)
        assertEquals(14L, config.weatherArchiveRetentionDays)
        assertEquals("/tmp/weather.json", config.weatherArchiveStorageFile)
        assertEquals("127.0.0.1", config.mcpServerHost)
        assertEquals(9090, config.mcpServerPort)
        assertEquals("/api/mcp", config.mcpServerPath)
        assertEquals(true, config.mcpEnableDnsRebindingProtection)
        assertEquals(listOf("example.com", "api.example.com"), config.mcpAllowedHosts)
        assertEquals(
            listOf("https://inspector.example.com", "https://chat.example.com"),
            config.mcpAllowedOrigins,
        )
    }
}
