package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherSample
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
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherArchiveCollectorTest {
    @Test
    fun `collectAllDevicesOnce stores outdoor sample in json archive`() = runTest {
        val repository = createRepository(clock = fixedClock("2026-06-24T12:00:00Z"))
        val weatherService = WeatherStationService(
            WeatherStationHttpClient(
                baseUrl = "http://localhost:8080",
                httpClient = testClient { request ->
                    when (request.url.encodedPath) {
                        "/devices" -> jsonResponse(
                            """[{"id":1,"type":"ESP-32","name":"Yard","location":"House"}]""",
                        )

                        "/last_measurement/1" -> jsonResponse(
                            """
                            {
                              "timestamp": "2026-06-24T14:00:00+02:00",
                              "timeZoneHours": 2,
                              "device": {
                                "id": 1,
                                "type": "ESP-32",
                                "name": "Yard",
                                "location": "House"
                              },
                              "measures": [
                                {
                                  "sensorId": "t1",
                                  "sensorName": "Outdoor temp",
                                  "measureName": "Temperature",
                                  "measureValue": 21.5,
                                  "measureUnit": "°C",
                                  "sensorPlace": "outdoor"
                                },
                                {
                                  "sensorId": "h1",
                                  "sensorName": "Outdoor humidity",
                                  "measureName": "Humidity",
                                  "measureValue": 63.0,
                                  "measureUnit": "%",
                                  "sensorPlace": "outdoor"
                                },
                                {
                                  "sensorId": "p1",
                                  "sensorName": "Pressure",
                                  "measureName": "Pressure",
                                  "measureValue": 748.0,
                                  "measureUnit": "mmHg",
                                  "sensorPlace": "indoor"
                                }
                              ]
                            }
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
            pollInterval = java.time.Duration.ofMinutes(5),
        )

        collector.collectAllDevicesOnce()

        val archive = repository.readArchive()
        val sample = archive.devices.single().samples.single()
        assertEquals(21.5, sample.temperatureCelsius)
        assertEquals(63.0, sample.humidityPercent)
        assertEquals(748.0, sample.pressureValue)
        assertEquals("mmHg", sample.pressureUnit)
    }

    @Test
    fun `collectDeviceOnce reuses last archived pressure when fresh batch has no pressure`() = runTest {
        val repository = createRepository(clock = fixedClock("2026-06-24T12:10:00Z"))
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        repository.upsertSample(
            device = device,
            sample = OutdoorWeatherSample(
                timestamp = "2026-06-24T12:00:00Z",
                temperatureCelsius = 20.0,
                humidityPercent = 60.0,
                pressureValue = 747.0,
                pressureUnit = "mmHg",
            ),
        )
        val weatherService = WeatherStationService(
            WeatherStationHttpClient(
                baseUrl = "http://localhost:8080",
                httpClient = testClient { request ->
                    when (request.url.encodedPath) {
                        "/last_measurement/1" -> jsonResponse(
                            """
                            {
                              "timestamp": "2026-06-24T12:05:00Z",
                              "timeZoneHours": 0,
                              "device": {
                                "id": 1,
                                "type": "ESP-32",
                                "name": "Yard",
                                "location": "House"
                              },
                              "measures": [
                                {
                                  "sensorId": "t1",
                                  "sensorName": "Outdoor temp",
                                  "measureName": "Temperature",
                                  "measureValue": 19.0,
                                  "measureUnit": "°C",
                                  "sensorPlace": "outdoor"
                                },
                                {
                                  "sensorId": "h1",
                                  "sensorName": "Outdoor humidity",
                                  "measureName": "Humidity",
                                  "measureValue": 70.0,
                                  "measureUnit": "%",
                                  "sensorPlace": "outdoor"
                                }
                              ]
                            }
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
            pollInterval = java.time.Duration.ofMinutes(5),
        )

        collector.collectDeviceOnce(device)

        val samples = repository.readArchive().devices.single().samples
        assertEquals(2, samples.size)
        assertEquals(747.0, samples.last().pressureValue)
        assertEquals("mmHg", samples.last().pressureUnit)
    }

    private fun createRepository(clock: Clock): WeatherArchiveRepository {
        val tempDir = createTempDirectory()
        return WeatherArchiveRepository(
            storageFile = tempDir.resolve("weather-archive.json").toString(),
            json = AppJson.instance,
            clock = clock,
        )
    }

    private fun fixedClock(instant: String): Clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC)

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
