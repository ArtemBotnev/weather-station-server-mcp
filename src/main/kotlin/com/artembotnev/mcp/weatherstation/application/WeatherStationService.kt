package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import kotlinx.serialization.json.JsonElement

class WeatherStationService(
    private val client: WeatherStationHttpClient,
) {
    suspend fun listDevices(): List<Device> = client.listDevices()

    suspend fun getLastMeasurement(
        deviceId: Int,
        includeAdditional: Boolean,
    ): MeasurementResponse = client.getLastMeasurement(deviceId, includeAdditional)

    suspend fun getDeviceAnalytics(deviceId: Int?): JsonElement = client.getDeviceAnalytics(deviceId)
}
