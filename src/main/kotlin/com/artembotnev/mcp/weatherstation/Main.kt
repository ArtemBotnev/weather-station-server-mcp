package com.artembotnev.mcp.weatherstation

import com.artembotnev.mcp.weatherstation.application.MarkdownReportFileService
import com.artembotnev.mcp.weatherstation.application.OutdoorWeatherReportService
import com.artembotnev.mcp.weatherstation.application.SavedReportQueryService
import com.artembotnev.mcp.weatherstation.application.WeatherArchiveCollector
import com.artembotnev.mcp.weatherstation.application.WeatherPeriodSummaryService
import com.artembotnev.mcp.weatherstation.application.WeatherStationService
import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.config.PropertiesConfigLoader
import com.artembotnev.mcp.weatherstation.mcp.WeatherStationMcpServer
import com.artembotnev.mcp.weatherstation.serialization.AppJson
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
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
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

fun main() {
    val config = PropertiesConfigLoader().load()
    val clock = Clock.systemUTC()
    val httpClient = createHttpClient()
    val weatherStationClient = WeatherStationHttpClient(
        baseUrl = config.weatherServerBaseUrl,
        httpClient = httpClient,
        json = AppJson.instance,
    )
    val service = WeatherStationService(weatherStationClient)
    val repository = WeatherArchiveRepository(
        storageFile = config.weatherArchiveStorageFile,
        json = AppJson.instance,
        clock = clock,
        retention = Duration.ofDays(config.weatherArchiveRetentionDays),
    )
    val collector = WeatherArchiveCollector(
        weatherStationService = service,
        repository = repository,
        pollInterval = Duration.ofMinutes(config.weatherArchivePollIntervalMinutes),
    )
    val outdoorWeatherReportService = OutdoorWeatherReportService(
        weatherStationService = service,
        collector = collector,
        repository = repository,
    )
    val weatherPeriodSummaryService = WeatherPeriodSummaryService(
        weatherStationService = service,
        collector = collector,
        repository = repository,
        clock = Clock.systemDefaultZone(),
    )
    val markdownReportFileService = MarkdownReportFileService()
    val savedReportQueryService = SavedReportQueryService()
    val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    collector.start(backgroundScope)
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
            createMcpServer(
                service,
                outdoorWeatherReportService,
                weatherPeriodSummaryService,
                markdownReportFileService,
                savedReportQueryService,
            )
        }
    }

    println(
        "Weather Station MCP listening on http://${config.mcpServerHost}:${config.mcpServerPort}${config.mcpServerPath}",
    )

    try {
        engine.start(wait = true)
    } finally {
        backgroundScope.cancel()
        httpClient.close()
    }
}

private fun createHttpClient(): HttpClient = HttpClient(CIO) {
    install(ContentNegotiation) {
        json(AppJson.instance)
    }
}

private fun createMcpServer(
    service: WeatherStationService,
    outdoorWeatherReportService: OutdoorWeatherReportService,
    weatherPeriodSummaryService: WeatherPeriodSummaryService,
    markdownReportFileService: MarkdownReportFileService,
    savedReportQueryService: SavedReportQueryService,
) = WeatherStationMcpServer(
    service = service,
    outdoorWeatherReportService = outdoorWeatherReportService,
    weatherPeriodSummaryService = weatherPeriodSummaryService,
    markdownReportFileService = markdownReportFileService,
    savedReportQueryService = savedReportQueryService,
    json = AppJson.instance,
).create()
