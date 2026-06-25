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
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherPeriodSummaryServiceTest {
    @Test
    fun `getSummary defaults to outdoor temperature humidity and pressure`() = runTest {
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
        )
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        listOf(
            measurement(
                device = device,
                timestamp = "2026-06-24T05:00:00+03:00",
                outdoorTemperature = 18.0,
                indoorTemperature = 24.0,
                outdoorHumidity = 60.0,
                pressure = 747.0,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T08:00:00+03:00",
                outdoorTemperature = 20.0,
                indoorTemperature = 25.0,
                outdoorHumidity = 58.0,
                pressure = 746.4,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T12:00:00+03:00",
                outdoorTemperature = 23.0,
                indoorTemperature = 26.0,
                outdoorHumidity = 55.0,
                pressure = 745.9,
            ),
        ).forEach(repository::upsertMeasurement)

        val weatherService = stubWeatherService(device)
        val collector = WeatherArchiveCollector(
            weatherStationService = weatherService,
            repository = repository,
            pollInterval = Duration.ofMinutes(5),
        )
        val summaryService = WeatherPeriodSummaryService(
            weatherStationService = weatherService,
            collector = collector,
            repository = repository,
            clock = Clock.fixed(Instant.parse("2026-06-24T09:00:00Z"), ZoneId.of("Europe/Moscow")),
        )

        val summary = summaryService.getSummary(
            from = "2026-06-24T05:00:00+03:00",
            to = "2026-06-24T12:00:00+03:00",
            deviceName = null,
            sensorPlace = null,
            sensorName = null,
            measureName = null,
        )

        assertEquals("first_available", summary.selectionStrategy)
        assertEquals(3, summary.series.size)
        assertEquals(listOf("temperature", "humidity", "pressure"), summary.series.map { it.metricType })
        assertEquals("outdoor", summary.series.first().sensorPlace)
        assertEquals(5.0, summary.series.first().delta)
        assertEquals("falling", summary.series[1].trend)
    }

    @Test
    fun `getSummary accepts hour-only request values for current local day`() = runTest {
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
        )
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        listOf(
            measurement(
                device = device,
                timestamp = "2026-06-24T14:00:00+03:00",
                outdoorTemperature = 20.0,
                indoorTemperature = 24.0,
                outdoorHumidity = 60.0,
                pressure = 747.0,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T14:30:00+03:00",
                outdoorTemperature = 21.5,
                indoorTemperature = 24.5,
                outdoorHumidity = 58.0,
                pressure = 746.7,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T15:00:00+03:00",
                outdoorTemperature = 22.0,
                indoorTemperature = 25.0,
                outdoorHumidity = 57.0,
                pressure = 746.2,
            ),
        ).forEach(repository::upsertMeasurement)

        val weatherService = stubWeatherService(device)
        val collector = WeatherArchiveCollector(
            weatherStationService = weatherService,
            repository = repository,
            pollInterval = Duration.ofMinutes(5),
        )
        val summaryService = WeatherPeriodSummaryService(
            weatherStationService = weatherService,
            collector = collector,
            repository = repository,
            clock = Clock.fixed(Instant.parse("2026-06-24T09:00:00Z"), ZoneId.of("Europe/Moscow")),
        )

        val summary = summaryService.getSummary(
            from = "14",
            to = "15 часов",
            deviceName = null,
            sensorPlace = null,
            sensorName = null,
            measureName = null,
        )

        assertEquals("2026-06-24T11:00:00Z", summary.from)
        assertEquals("2026-06-24T12:00:00Z", summary.to)
        assertEquals(3, summary.series.size)
        assertEquals(3, summary.series.first().sampleCount)
    }

    @Test
    fun `getSummary accepts russian day-part time values`() = runTest {
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
        )
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        listOf(
            measurement(
                device = device,
                timestamp = "2026-06-24T05:00:00+03:00",
                outdoorTemperature = 18.0,
                indoorTemperature = 23.0,
                outdoorHumidity = 63.0,
                pressure = 747.0,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T09:00:00+03:00",
                outdoorTemperature = 20.0,
                indoorTemperature = 24.0,
                outdoorHumidity = 59.0,
                pressure = 746.5,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T12:00:00+03:00",
                outdoorTemperature = 23.0,
                indoorTemperature = 26.0,
                outdoorHumidity = 55.0,
                pressure = 745.9,
            ),
        ).forEach(repository::upsertMeasurement)

        val weatherService = stubWeatherService(device)
        val collector = WeatherArchiveCollector(
            weatherStationService = weatherService,
            repository = repository,
            pollInterval = Duration.ofMinutes(5),
        )
        val summaryService = WeatherPeriodSummaryService(
            weatherStationService = weatherService,
            collector = collector,
            repository = repository,
            clock = Clock.fixed(Instant.parse("2026-06-24T09:00:00Z"), ZoneId.of("Europe/Moscow")),
        )

        val summary = summaryService.getSummary(
            from = "5 утра",
            to = "12 дня",
            deviceName = null,
            sensorPlace = null,
            sensorName = null,
            measureName = null,
        )

        assertEquals("2026-06-24T02:00:00Z", summary.from)
        assertEquals("2026-06-24T09:00:00Z", summary.to)
        assertEquals(3, summary.series.size)
        assertEquals(5.0, summary.series.first().delta)
    }

    @Test
    fun `getSummary applies contains filters and returns matching series`() = runTest {
        val repository = WeatherArchiveRepository(
            storageFile = createTempDirectory().resolve("weather-archive.json").toString(),
            json = AppJson.instance,
        )
        val device = Device(id = 1, type = "ESP-32", name = "Yard", location = "House")
        listOf(
            measurement(
                device = device,
                timestamp = "2026-06-24T05:00:00+03:00",
                outdoorTemperature = 18.0,
                indoorTemperature = 24.0,
                outdoorHumidity = 60.0,
                pressure = 747.0,
            ),
            measurement(
                device = device,
                timestamp = "2026-06-24T12:00:00+03:00",
                outdoorTemperature = 23.0,
                indoorTemperature = 26.0,
                outdoorHumidity = 55.0,
                pressure = 745.9,
            ),
        ).forEach(repository::upsertMeasurement)

        val weatherService = stubWeatherService(device)
        val collector = WeatherArchiveCollector(
            weatherStationService = weatherService,
            repository = repository,
            pollInterval = Duration.ofMinutes(5),
        )
        val summaryService = WeatherPeriodSummaryService(
            weatherStationService = weatherService,
            collector = collector,
            repository = repository,
            clock = Clock.fixed(Instant.parse("2026-06-24T09:00:00Z"), ZoneId.of("Europe/Moscow")),
        )

        val summary = summaryService.getSummary(
            from = "2026-06-24T05:00:00+03:00",
            to = "2026-06-24T12:00:00+03:00",
            deviceName = "Yard",
            sensorPlace = "indoor",
            sensorName = null,
            measureName = "temp",
        )

        assertEquals("exact_name_match", summary.selectionStrategy)
        assertEquals(1, summary.series.size)
        assertEquals("Indoor temp", summary.series.single().sensorName)
        assertEquals(2.0, summary.series.single().delta)
    }

    private fun measurement(
        device: Device,
        timestamp: String,
        outdoorTemperature: Double,
        indoorTemperature: Double,
        outdoorHumidity: Double,
        pressure: Double,
    ): MeasurementResponse {
        return MeasurementResponse(
            timestamp = timestamp,
            timeZoneHours = 3,
            device = device,
            measures = listOf(
                Measure(
                    sensorId = "t-out",
                    sensorName = "Outdoor temp",
                    measureName = "Temperature",
                    measureValue = outdoorTemperature,
                    measureUnit = "°C",
                    sensorPlace = "outdoor",
                ),
                Measure(
                    sensorId = "t-in",
                    sensorName = "Indoor temp",
                    measureName = "Temperature",
                    measureValue = indoorTemperature,
                    measureUnit = "°C",
                    sensorPlace = "indoor",
                ),
                Measure(
                    sensorId = "h-out",
                    sensorName = "Outdoor humidity",
                    measureName = "Humidity",
                    measureValue = outdoorHumidity,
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

    private fun stubWeatherService(device: Device): WeatherStationService {
        return WeatherStationService(
            WeatherStationHttpClient(
                baseUrl = "http://localhost:8080",
                httpClient = testClient { request ->
                    when (request.url.encodedPath) {
                        "/devices" -> jsonResponse(
                            """[{"id":${device.id},"type":"${device.type}","name":"${device.name}","location":"${device.location}"}]""",
                        )

                        else -> error("Unexpected path ${request.url.encodedPath}")
                    }
                },
                json = AppJson.instance,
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
