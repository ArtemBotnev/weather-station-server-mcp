package com.artembotnev.mcp.weatherstation.config

import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PropertiesConfigLoaderTest {
    @Test
    fun `loads weather server base url and trims trailing slash`() = runTest {
        val tempDir = createTempDirectory()
        val configFile = tempDir.resolve("local.properties")
        configFile.writeText("weather.server.baseUrl=http://localhost:8080/\n")

        val config = PropertiesConfigLoader(configFile.toString()).load()

        assertEquals("http://localhost:8080", config.weatherServerBaseUrl)
    }
}
