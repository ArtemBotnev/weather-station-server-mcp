package com.artembotnev.mcp.weatherstation.client

import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import io.ktor.client.HttpClient
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

class WeatherStationHttpClient(
    private val baseUrl: String,
    private val httpClient: HttpClient,
    private val json: Json,
) {
    suspend fun listDevices(): List<Device> =
        executeTyped("/devices") { httpClient.get(endpoint("/devices")) }

    suspend fun getLastMeasurement(
        deviceId: Int,
        includeAdditional: Boolean,
    ): MeasurementResponse = executeTyped("/last_measurement/$deviceId") {
        httpClient.get(endpoint("/last_measurement/$deviceId")) {
            parameter("additional", includeAdditional)
        }
    }

    suspend fun getDeviceAnalytics(deviceId: Int?): JsonElement {
        val path = deviceId?.let { "/device_analytics/$it" } ?: "/device_analytics"
        return executeJson(path) {
            httpClient.get(endpoint(path))
        }
    }

    private suspend inline fun <reified T> executeTyped(
        path: String,
        request: suspend () -> HttpResponse,
    ): T {
        val response = request()
        val body = response.bodyAsText()
        ensureSuccess(response.status, path, body)
        return json.decodeFromString(body)
    }

    private suspend fun executeJson(
        path: String,
        request: suspend () -> HttpResponse,
    ): JsonElement {
        val response = request()
        val body = response.bodyAsText()
        ensureSuccess(response.status, path, body)
        return parseBody(body)
    }

    private fun endpoint(path: String): String = "${baseUrl.trimEnd('/')}$path"

    private fun ensureSuccess(
        status: HttpStatusCode,
        path: String,
        body: String,
    ) {
        if (status.value !in 200..299) {
            throw WeatherStationClientException(
                statusCode = status.value,
                endpoint = path,
                responseBody = body.ifBlank { "<empty>" },
            )
        }
    }

    private fun parseBody(body: String): JsonElement {
        if (body.isBlank()) {
            return JsonPrimitive("OK")
        }

        return runCatching { json.parseToJsonElement(body) }
            .getOrElse { JsonPrimitive(body) }
    }
}
