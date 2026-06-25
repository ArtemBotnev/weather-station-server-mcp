package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WeatherArchiveCollector(
    private val weatherStationService: WeatherStationService,
    private val repository: WeatherArchiveRepository,
    private val pollInterval: Duration,
) {
    fun start(scope: CoroutineScope): Job {
        return scope.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching { collectAllDevicesOnce() }
                    .onFailure { println("Weather archive collection failed: ${it.message}") }
                delay(pollInterval.toMillis())
            }
        }
    }

    suspend fun collectAllDevicesOnce() {
        val devices = weatherStationService.listDevices()
        devices.forEach { device ->
            runCatching { collectDeviceOnce(device) }
                .onFailure {
                    println("Failed to collect weather archive for device ${device.id} (${device.name}): ${it.message}")
                }
        }
    }

    suspend fun collectDeviceOnce(device: Device) {
        val measurement = weatherStationService.getLastMeasurement(device.id, includeAdditional = false)
        repository.upsertMeasurement(measurement)
    }
}
