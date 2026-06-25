package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.Measure
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import com.artembotnev.mcp.weatherstation.serialization.AppJson
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutdoorWeatherReportServiceTest {
    @Test
    fun `getReport falls back to first device and returns aggregated windows`() = runTest {
        val clock = Clock.fixed(Instant.parse("2026-06-24T12:30:00Z"), ZoneOffset.UTC)
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
            clock = clock,
        )
        val firstDevice = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        listOf(
            measurement(firstDevice, "2026-06-24T12:00:00Z", 20.0, 55.0, 746.0),
            measurement(firstDevice, "2026-06-24T12:10:00Z", 21.0, 58.0, 745.5),
            measurement(firstDevice, "2026-06-24T12:20:00Z", 22.0, 60.0, 745.0),
            measurement(firstDevice, "2026-06-24T12:30:00Z", 23.0, 62.0, 744.5),
        ).forEach(repository::upsertMeasurement)

        val weatherService = WeatherStationService(
            WeatherStationHttpClient(
                baseUrl = "http://localhost:8080",
                httpClient = testClient { request ->
                    when (request.url.encodedPath) {
                        "/devices" -> jsonResponse(
                            """
                            [
                              {"id":1,"type":"ESP-32","name":"Yard","location":"House"},
                              {"id":2,"type":"ESP-32","name":"Balcony","location":"Flat"}
                            ]
                            """.trimIndent(),
                        )

                        else -> error("Unexpected path ${request.url.encodedPath}")
                    }
                },
                json = AppJson.instance,
            ),
        )
        val collector = WeatherArchiveCollector(
            weatherStationService = weatherService,
            repository = repository,
            pollInterval = Duration.ofMinutes(5),
        )
        val reportService = OutdoorWeatherReportService(
            weatherStationService = weatherService,
            collector = collector,
            repository = repository,
        )

        val report = reportService.getReport("Unknown")

        assertEquals("first_available_fallback", report.selectionStrategy)
        assertEquals("Yard", report.selectedDevice.name)
        assertEquals(4, report.last30Minutes.sampleCount)
        assertEquals(20.0, report.last30Minutes.temperature.min)
        assertEquals(23.0, report.last30Minutes.temperature.max)
        assertEquals(21.5, report.last30Minutes.temperature.average)
        assertEquals("rising", report.last30Minutes.temperature.trend)
        assertEquals(4, report.last24Hours.sampleCount)
        assertTrue(report.clothingRecommendation.lowercase().contains("лёг"))
    }

    @Test
    fun `repository trims snapshots older than seven days`() {
        val clock = Clock.fixed(Instant.parse("2026-06-30T12:30:00Z"), ZoneOffset.UTC)
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
            clock = clock,
        )
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")

        repository.upsertMeasurement(measurement(device, "2026-06-23T12:29:59Z", 18.0, 50.0, 747.0))
        repository.upsertMeasurement(measurement(device, "2026-06-23T12:30:00Z", 19.0, 52.0, 747.2))
        repository.upsertMeasurement(measurement(device, "2026-06-30T12:30:00Z", 21.0, 60.0, 746.5))

        val snapshots = repository.readArchive().devices.single().snapshots
        assertEquals(2, snapshots.size)
        assertEquals("2026-06-23T12:30:00Z", snapshots.first().timestamp)
        assertEquals("2026-06-30T12:30:00Z", snapshots.last().timestamp)
    }

    private fun measurement(
        device: Device,
        timestamp: String,
        temperature: Double,
        humidity: Double,
        pressure: Double,
    ): MeasurementResponse {
        return MeasurementResponse(
            timestamp = timestamp,
            timeZoneHours = 0,
            device = device,
            measures = listOf(
                Measure(
                    sensorId = "t1",
                    sensorName = "Outdoor temp",
                    measureName = "Temperature",
                    measureValue = temperature,
                    measureUnit = "°C",
                    sensorPlace = "outdoor",
                ),
                Measure(
                    sensorId = "h1",
                    sensorName = "Outdoor humidity",
                    measureName = "Humidity",
                    measureValue = humidity,
                    measureUnit = "%",
                    sensorPlace = "outdoor",
                ),
                Measure(
                    sensorId = "p1",
                    sensorName = "Pressure",
                    measureName = "Pressure",
                    measureValue = pressure,
                    measureUnit = "mmHg",
                    sensorPlace = "indoor",
                ),
            ),
        )
    }

    private fun testClient(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): HttpClient {
        return HttpClient(MockEngine) {
            engine {
                addHandler(handler)
            }
            install(ContentNegotiation) {
                json(AppJson.instance)
            }
        }
    }

    private fun MockRequestHandleScope.jsonResponse(content: String): HttpResponseData {
        return respond(
            content = content,
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
    }
}
