package com.artembotnev.mcp.weatherstation.config

import java.util.Properties
import kotlin.io.path.Path
import kotlin.io.path.inputStream
import kotlin.io.path.exists

private const val DEFAULT_PROPERTIES_FILE = "local.properties"
private const val WEATHER_SERVER_BASE_URL = "weather.server.baseUrl"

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

        return AppConfig(
            weatherServerBaseUrl = baseUrl.trim().trimEnd('/'),
        )
    }

    private fun Properties.getRequired(key: String): String {
        return getProperty(key)?.takeIf { it.isNotBlank() }
            ?: error("Required property '$key' is missing in '$propertiesFile'.")
    }
}
