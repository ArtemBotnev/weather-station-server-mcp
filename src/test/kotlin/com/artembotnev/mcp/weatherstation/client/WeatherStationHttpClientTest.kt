package com.artembotnev.mcp.weatherstation.client

import com.artembotnev.mcp.weatherstation.serialization.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherStationHttpClientTest {
    @Test
    fun `listDevices requests devices endpoint`() = runTest {
        var requestData: HttpRequestData? = null
        val client = testClient { request ->
            requestData = request
            respond(
                content = """[{"id":1,"type":"ESP-32","name":"ESP-32 #1","location":"Home"}]""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val weatherClient = WeatherStationHttpClient("http://localhost:8080", client, AppJson.instance)

        val devices = weatherClient.listDevices()

        assertEquals(1, devices.size)
        assertEquals("http://localhost:8080/devices", requestData?.url.toString())
        assertEquals(HttpMethod.Get, requestData?.method)
    }

    @Test
    fun `getLastMeasurement sends additional query parameter`() = runTest {
        var requestData: HttpRequestData? = null
        val client = testClient { request ->
            requestData = request
            respond(
                content = """
                    {
                      "timestamp": "2024-12-30T20:18:33.583+03:00",
                      "timeZoneHours": 3,
                      "device": {
                        "id": 5,
                        "type": "ESP-32",
                        "name": "ESP-32 #5",
                        "location": "Garage"
                      },
                      "measures": []
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val weatherClient = WeatherStationHttpClient("http://localhost:8080", client, AppJson.instance)

        val response = weatherClient.getLastMeasurement(deviceId = 5, includeAdditional = true)

        assertEquals(5, response.device.id)
        assertEquals("true", requestData?.url?.parameters?.get("additional"))
        assertEquals("http://localhost:8080/last_measurement/5?additional=true", requestData?.url.toString())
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
}
