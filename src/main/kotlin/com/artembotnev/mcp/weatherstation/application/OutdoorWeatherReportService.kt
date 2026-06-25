package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.ArchivedMeasurementSnapshot
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.Measure
import com.artembotnev.mcp.weatherstation.model.MeasurementAggregate
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherReport
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherSample
import com.artembotnev.mcp.weatherstation.model.WeatherArchive
import com.artembotnev.mcp.weatherstation.model.WeatherArchiveDevice
import com.artembotnev.mcp.weatherstation.model.WeatherWindowSummary
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.abs
import kotlin.math.round

class OutdoorWeatherReportService(
    private val weatherStationService: WeatherStationService,
    private val collector: WeatherArchiveCollector,
    private val repository: WeatherArchiveRepository,
) {
    suspend fun getReport(deviceName: String?): OutdoorWeatherReport {
        ensureArchiveIsPrimed()
        val archive = repository.readArchive()
        val availableDevices = loadAvailableDevices(archive)
        require(availableDevices.isNotEmpty()) { "No weather station devices are available." }

        val (device, selectionStrategy) = resolveDevice(availableDevices, deviceName)
        if (repository.findDevice(device.id)?.snapshots.isNullOrEmpty()) {
            collector.collectDeviceOnce(device)
        }

        val deviceArchive = repository.findDevice(device.id)
            ?: error("Weather archive for device ${device.id} (${device.name}) is empty.")
        val samples = buildOutdoorSamples(deviceArchive)
        require(samples.isNotEmpty()) {
            "No temperature and humidity samples are available for device ${device.id} (${device.name})."
        }

        val latest = samples.maxByOrNull(::sampleTimestamp)
            ?: error("Weather archive for device ${device.id} (${device.name}) is empty.")
        val windowEnd = sampleTimestamp(latest)

        return OutdoorWeatherReport(
            requestedDeviceName = deviceName,
            selectionStrategy = selectionStrategy,
            selectedDevice = deviceArchive.toDevice(),
            latest = latest,
            last30Minutes = summarize(samples, windowEnd, Duration.ofMinutes(30)),
            last24Hours = summarize(samples, windowEnd, Duration.ofHours(24)),
            clothingRecommendation = buildRecommendation(latest),
        )
    }

    private suspend fun ensureArchiveIsPrimed() {
        if (repository.readArchive().devices.isEmpty()) {
            collector.collectAllDevicesOnce()
        }
    }

    private suspend fun loadAvailableDevices(archive: WeatherArchive): List<Device> {
        return runCatching { weatherStationService.listDevices() }
            .getOrElse {
                archive.devices.map { it.toDevice() }
            }
    }

    private fun resolveDevice(
        devices: List<Device>,
        requestedName: String?,
    ): Pair<Device, String> {
        val normalizedRequestedName = requestedName?.trim()?.takeIf(String::isNotEmpty)
        if (normalizedRequestedName == null) {
            return devices.first() to "first_available"
        }

        val exactMatch = devices.firstOrNull { it.name.equals(normalizedRequestedName, ignoreCase = true) }
        return if (exactMatch != null) {
            exactMatch to "exact_name_match"
        } else {
            devices.first() to "first_available_fallback"
        }
    }

    private fun buildOutdoorSamples(deviceArchive: WeatherArchiveDevice): List<OutdoorWeatherSample> {
        var lastPressure: Measure? = null
        return deviceArchive.snapshots
            .sortedBy(::snapshotTimestamp)
            .mapNotNull { snapshot ->
                val temperature = selectPreferredMeasure(snapshot.measures, WeatherMetricType.TEMPERATURE)
                val humidity = selectPreferredMeasure(snapshot.measures, WeatherMetricType.HUMIDITY)
                val pressure = selectPreferredMeasure(snapshot.measures, WeatherMetricType.PRESSURE)

                if (pressure != null) {
                    lastPressure = pressure
                }

                val effectivePressure = pressure ?: lastPressure
                if (temperature == null || humidity == null || effectivePressure == null) {
                    return@mapNotNull null
                }

                OutdoorWeatherSample(
                    timestamp = snapshot.timestamp,
                    temperatureCelsius = temperature.measureValue,
                    humidityPercent = humidity.measureValue,
                    pressureValue = effectivePressure.measureValue,
                    pressureUnit = effectivePressure.measureUnit,
                )
            }
    }

    private fun selectPreferredMeasure(
        measures: List<Measure>,
        metricType: WeatherMetricType,
    ): Measure? {
        return measures
            .asSequence()
            .filter { !it.sensorError && it.metricType() == metricType }
            .sortedWith(
                compareByDescending<Measure> { it.isOutdoor() }
                    .thenBy { normalizeMeasureText(it.sensorPlace) }
                    .thenBy { normalizeMeasureText(it.sensorName.orEmpty()) }
                    .thenBy { normalizeMeasureText(it.measureName) },
            )
            .firstOrNull()
    }

    private fun summarize(
        samples: List<OutdoorWeatherSample>,
        windowEnd: Instant,
        duration: Duration,
    ): WeatherWindowSummary {
        val windowStart = windowEnd.minus(duration)
        val windowSamples = samples
            .filter { sampleTimestamp(it) >= windowStart }
            .sortedBy(::sampleTimestamp)
        require(windowSamples.isNotEmpty()) {
            "No archived weather samples are available for the requested time window."
        }

        return WeatherWindowSummary(
            from = windowStart.toString(),
            to = windowEnd.toString(),
            sampleCount = windowSamples.size,
            temperature = aggregate(
                samples = windowSamples,
                unit = "°C",
                selector = OutdoorWeatherSample::temperatureCelsius,
                threshold = 0.5,
            ),
            humidity = aggregate(
                samples = windowSamples,
                unit = "%",
                selector = OutdoorWeatherSample::humidityPercent,
                threshold = 3.0,
            ),
            pressure = aggregate(
                samples = windowSamples,
                unit = windowSamples.last().pressureUnit,
                selector = OutdoorWeatherSample::pressureValue,
                threshold = 1.0,
            ),
        )
    }

    private fun aggregate(
        samples: List<OutdoorWeatherSample>,
        unit: String,
        selector: (OutdoorWeatherSample) -> Double,
        threshold: Double,
    ): MeasurementAggregate {
        val values = samples.map(selector)
        val delta = values.last() - values.first()

        return MeasurementAggregate(
            unit = unit,
            min = round2(values.min()),
            max = round2(values.max()),
            average = round2(values.average()),
            trend = when {
                abs(delta) < threshold -> "stable"
                delta > 0 -> "rising"
                else -> "falling"
            },
        )
    }

    private fun buildRecommendation(sample: OutdoorWeatherSample): String {
        val base = when {
            sample.temperatureCelsius >= 28 -> "Футболка, шорты и лёгкая обувь."
            sample.temperatureCelsius >= 22 -> "Лёгкая одежда, без тёплого слоя."
            sample.temperatureCelsius >= 16 -> "Футболка и лёгкая кофта или тонкая ветровка."
            sample.temperatureCelsius >= 10 -> "Кофта или ветровка, закрытая обувь."
            sample.temperatureCelsius >= 4 -> "Демисезонная куртка и плотный верхний слой."
            sample.temperatureCelsius >= -3 -> "Тёплая куртка, шапка по ощущениям."
            else -> "Зимняя куртка, шапка и перчатки."
        }

        val humidityNote = when {
            sample.humidityPercent >= 85 && sample.temperatureCelsius <= 10 ->
                " Высокая влажность, на улице будет ощущаться холоднее."
            sample.humidityPercent >= 70 && sample.temperatureCelsius >= 24 ->
                " Влажность высокая, лучше дышащая одежда."
            else -> ""
        }

        val pressureNote = when {
            sample.pressureUnit.equals("hPa", ignoreCase = true) && sample.pressureValue < 990 ->
                " Давление пониженное, погода может ощущаться сырой."
            sample.pressureUnit.equals("mmHg", ignoreCase = true) && sample.pressureValue < 742 ->
                " Давление пониженное, погода может ощущаться сырой."
            else -> ""
        }

        return base + humidityNote + pressureNote
    }

    private fun WeatherArchiveDevice.toDevice(): Device = Device(
        id = id,
        type = type,
        name = name,
        location = location,
    )

    private fun snapshotTimestamp(snapshot: ArchivedMeasurementSnapshot): Instant = parseTimestamp(snapshot.timestamp)

    private fun sampleTimestamp(sample: OutdoorWeatherSample): Instant = parseTimestamp(sample.timestamp)

    private fun parseTimestamp(value: String): Instant {
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrElse { error("Invalid timestamp '$value' in weather archive.") }
    }

    private fun round2(value: Double): Double = round(value * 100.0) / 100.0
}
