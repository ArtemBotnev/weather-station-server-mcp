package com.artembotnev.mcp.weatherstation

import com.artembotnev.mcp.weatherstation.application.WeatherStationService
import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.config.PropertiesConfigLoader
import com.artembotnev.mcp.weatherstation.mcp.WeatherStationMcpServer
import com.artembotnev.mcp.weatherstation.serialization.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp

fun main() {
    val config = PropertiesConfigLoader().load()
    val httpClient = createHttpClient()
    val weatherStationClient = WeatherStationHttpClient(
        baseUrl = config.weatherServerBaseUrl,
        httpClient = httpClient,
        json = AppJson.instance,
    )
    val service = WeatherStationService(weatherStationClient)
    val engine = embeddedServer(
        factory = ServerCIO,
        host = config.mcpServerHost,
        port = config.mcpServerPort,
    ) {
        routing {
            get("/health") {
                call.respondText("OK", ContentType.Text.Plain)
            }
        }

        mcpStreamableHttp(
            path = config.mcpServerPath,
            enableDnsRebindingProtection = config.mcpEnableDnsRebindingProtection,
            allowedHosts = config.mcpAllowedHosts,
            allowedOrigins = config.mcpAllowedOrigins,
        ) {
            createMcpServer(service)
        }
    }

    println(
        "Weather Station MCP listening on http://${config.mcpServerHost}:${config.mcpServerPort}${config.mcpServerPath}",
    )

    try {
        engine.start(wait = true)
    } finally {
        httpClient.close()
    }
}

private fun createHttpClient(): HttpClient = HttpClient(CIO) {
    install(ContentNegotiation) {
        json(AppJson.instance)
    }
}

private fun createMcpServer(service: WeatherStationService) =
    WeatherStationMcpServer(service, AppJson.instance).create()
