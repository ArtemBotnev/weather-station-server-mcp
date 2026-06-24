package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.Measure
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherSample
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
import java.time.Duration
import java.time.OffsetDateTime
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
        val fallbackPressure = repository.findDevice(device.id)?.samples?.lastOrNull()
        val sample = measurement.toOutdoorWeatherSample(fallbackPressure)
            ?: error("Outdoor temperature/humidity or pressure is missing for device ${device.id} (${device.name}).")
        repository.upsertSample(measurement.device, sample)
    }

    private fun MeasurementResponse.toOutdoorWeatherSample(fallbackSample: OutdoorWeatherSample?): OutdoorWeatherSample? {
        val outdoorTemperature = measures.firstOrNull { it.isOutdoorTemperature() && !it.sensorError } ?: return null
        val outdoorHumidity = measures.firstOrNull { it.isOutdoorHumidity() && !it.sensorError } ?: return null
        val pressure = measures.firstOrNull { it.isPressure() && !it.sensorError }

        val pressureValue = pressure?.measureValue ?: fallbackSample?.pressureValue ?: return null
        val pressureUnit = pressure?.measureUnit ?: fallbackSample?.pressureUnit ?: return null
        val effectiveTimestamp = timestamp ?: OffsetDateTime.now().toString()

        return OutdoorWeatherSample(
            timestamp = effectiveTimestamp,
            temperatureCelsius = outdoorTemperature.measureValue,
            humidityPercent = outdoorHumidity.measureValue,
            pressureValue = pressureValue,
            pressureUnit = pressureUnit,
        )
    }

    private fun Measure.isOutdoorTemperature(): Boolean = isOutdoor() && looksLikeTemperature()

    private fun Measure.isOutdoorHumidity(): Boolean = isOutdoor() && looksLikeHumidity()

    private fun Measure.isPressure(): Boolean {
        val normalizedName = normalize("${measureName} ${sensorName.orEmpty()}")
        val normalizedUnit = normalize(measureUnit)
        return normalizedName.contains("pressure") ||
            normalizedName.contains("давл") ||
            normalizedUnit.contains("hpa") ||
            normalizedUnit.contains("mbar") ||
            normalizedUnit.contains("mmhg") ||
            normalizedUnit.contains("ммрт") ||
            normalizedUnit.contains("ртст")
    }

    private fun Measure.isOutdoor(): Boolean {
        val normalizedPlace = normalize(sensorPlace)
        val normalizedName = normalize(sensorName.orEmpty())
        return listOf(normalizedPlace, normalizedName).any { value ->
            value.contains("outdoor") ||
                value.contains("outside") ||
                value.contains("street") ||
                value.contains("улиц")
        }
    }

    private fun Measure.looksLikeTemperature(): Boolean {
        val normalizedName = normalize("${measureName} ${sensorName.orEmpty()}")
        val normalizedUnit = normalize(measureUnit)
        return normalizedName.contains("temp") ||
            normalizedName.contains("темп") ||
            normalizedUnit == "c" ||
            normalizedUnit == "°c" ||
            normalizedUnit == "°с"
    }

    private fun Measure.looksLikeHumidity(): Boolean {
        val normalizedName = normalize("${measureName} ${sensorName.orEmpty()}")
        val normalizedUnit = normalize(measureUnit)
        return normalizedName.contains("humid") ||
            normalizedName.contains("влаж") ||
            normalizedUnit.contains("%")
    }

    private fun normalize(value: String): String {
        return value
            .lowercase()
            .replace(" ", "")
            .replace(".", "")
            .replace("/", "")
    }
}
