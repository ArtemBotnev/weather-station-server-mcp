package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.ArchivedMeasurementSnapshot
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.Measure
import com.artembotnev.mcp.weatherstation.model.MeasureSeriesSummary
import com.artembotnev.mcp.weatherstation.model.WeatherArchive
import com.artembotnev.mcp.weatherstation.model.WeatherArchiveDevice
import com.artembotnev.mcp.weatherstation.model.WeatherPeriodSummary
import com.artembotnev.mcp.weatherstation.storage.WeatherArchiveRepository
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.abs
import kotlin.math.round

class WeatherPeriodSummaryService(
    private val weatherStationService: WeatherStationService,
    private val collector: WeatherArchiveCollector,
    private val repository: WeatherArchiveRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val requestDateTimeParser = FlexibleDateTimeParser(clock)

    suspend fun getSummary(
        from: String,
        to: String,
        deviceName: String?,
        sensorPlace: String?,
        sensorName: String?,
        measureName: String?,
    ): WeatherPeriodSummary {
        val fromInstant = requestDateTimeParser.parseInstant("from", from)
        val toInstant = requestDateTimeParser.parseInstant("to", to)
        require(!fromInstant.isAfter(toInstant)) {
            "Argument 'from' must be earlier than or equal to 'to'."
        }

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
        val snapshots = deviceArchive.snapshots
            .filter { snapshot ->
                val timestamp = parseArchiveTimestamp(snapshot.timestamp)
                !timestamp.isBefore(fromInstant) && !timestamp.isAfter(toInstant)
            }
            .sortedBy { parseArchiveTimestamp(it.timestamp) }
        require(snapshots.isNotEmpty()) {
            "No archived measurements are available for device ${device.id} (${device.name}) in the requested time window."
        }

        val summaries = buildSeriesSummaries(
            snapshots = snapshots,
            sensorPlace = sensorPlace,
            sensorName = sensorName,
            measureName = measureName,
        )
        val selectedSeries = if (sensorPlace == null && sensorName == null && measureName == null) {
            selectDefaultSeries(summaries)
        } else {
            summaries.sortedWith(summaryOrdering())
        }
        require(selectedSeries.isNotEmpty()) {
            "No matching measurements were found for the requested filters."
        }

        return WeatherPeriodSummary(
            requestedDeviceName = deviceName,
            selectionStrategy = selectionStrategy,
            selectedDevice = deviceArchive.toDevice(),
            from = fromInstant.toString(),
            to = toInstant.toString(),
            sensorPlaceFilter = sensorPlace,
            sensorNameFilter = sensorName,
            measureNameFilter = measureName,
            series = selectedSeries.map { it.publicSummary },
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

    private fun buildSeriesSummaries(
        snapshots: List<ArchivedMeasurementSnapshot>,
        sensorPlace: String?,
        sensorName: String?,
        measureName: String?,
    ): List<CandidateSeriesSummary> {
        val grouped = linkedMapOf<SeriesKey, MutableSeriesAccumulator>()
        snapshots.forEach { snapshot ->
            snapshot.measures.forEach { measure ->
                if (!matchesFilter(measure.sensorPlace, sensorPlace)) return@forEach
                if (!matchesFilter(measure.sensorName.orEmpty(), sensorName)) return@forEach
                if (!matchesFilter(measure.measureName, measureName)) return@forEach

                val key = SeriesKey(
                    sensorId = measure.sensorId,
                    sensorName = measure.sensorName,
                    sensorPlace = measure.sensorPlace,
                    measureName = measure.measureName,
                    measureUnit = measure.measureUnit,
                )
                val accumulator = grouped.getOrPut(key) {
                    MutableSeriesAccumulator(
                        metricType = measure.metricType(),
                        outdoor = measure.isOutdoor(),
                    )
                }
                if (measure.sensorError) {
                    accumulator.skippedErrorSamples += 1
                } else {
                    accumulator.points += MeasurePoint(snapshot.timestamp, measure.measureValue)
                }
            }
        }

        return grouped.entries
            .mapNotNull { (key, accumulator) ->
                if (accumulator.points.isEmpty()) {
                    null
                } else {
                    CandidateSeriesSummary(
                        publicSummary = buildPublicSummary(
                            key = key,
                            metricType = accumulator.metricType,
                            points = accumulator.points.sortedBy { parseArchiveTimestamp(it.timestamp) },
                            skippedErrorSamples = accumulator.skippedErrorSamples,
                        ),
                        metricType = accumulator.metricType,
                        outdoor = accumulator.outdoor,
                    )
                }
            }
    }

    private fun buildPublicSummary(
        key: SeriesKey,
        metricType: WeatherMetricType,
        points: List<MeasurePoint>,
        skippedErrorSamples: Int,
    ): MeasureSeriesSummary {
        val values = points.map(MeasurePoint::value)
        val delta = values.last() - values.first()
        return MeasureSeriesSummary(
            sensorId = key.sensorId,
            sensorName = key.sensorName,
            sensorPlace = key.sensorPlace,
            measureName = key.measureName,
            measureUnit = key.measureUnit,
            metricType = metricType.name.lowercase(),
            sampleCount = points.size,
            skippedErrorSamples = skippedErrorSamples,
            firstValue = round2(values.first()),
            lastValue = round2(values.last()),
            delta = round2(delta),
            min = round2(values.min()),
            max = round2(values.max()),
            average = round2(values.average()),
            trend = when {
                abs(delta) < threshold(metricType) -> "stable"
                delta > 0 -> "rising"
                else -> "falling"
            },
            firstTimestamp = points.first().timestamp,
            lastTimestamp = points.last().timestamp,
        )
    }

    private fun selectDefaultSeries(summaries: List<CandidateSeriesSummary>): List<CandidateSeriesSummary> {
        if (summaries.isEmpty()) {
            return emptyList()
        }

        val selected = listOf(
            pickBestSummary(summaries, WeatherMetricType.TEMPERATURE),
            pickBestSummary(summaries, WeatherMetricType.HUMIDITY),
            pickBestSummary(summaries, WeatherMetricType.PRESSURE),
        ).filterNotNull()
            .distinctBy { summary ->
                listOf(
                    summary.publicSummary.sensorId,
                    summary.publicSummary.measureName,
                    summary.publicSummary.measureUnit,
                    summary.publicSummary.sensorPlace,
                ).joinToString("|")
            }

        return if (selected.isNotEmpty()) {
            selected.sortedWith(summaryOrdering())
        } else {
            summaries.sortedWith(summaryOrdering())
        }
    }

    private fun pickBestSummary(
        summaries: List<CandidateSeriesSummary>,
        metricType: WeatherMetricType,
    ): CandidateSeriesSummary? {
        val candidates = summaries.filter { it.metricType == metricType }
        if (candidates.isEmpty()) {
            return null
        }

        return candidates.maxWithOrNull(
            compareBy<CandidateSeriesSummary>(
                { if (metricType == WeatherMetricType.PRESSURE) 0 else if (it.outdoor) 1 else 0 },
                { it.publicSummary.sampleCount },
                { -it.publicSummary.skippedErrorSamples },
            ).thenByDescending { parseArchiveTimestamp(it.publicSummary.lastTimestamp) },
        )
    }

    private fun summaryOrdering(): Comparator<CandidateSeriesSummary> {
        return compareByDescending<CandidateSeriesSummary> { metricPriority(it.metricType) }
            .thenByDescending { it.publicSummary.sampleCount }
            .thenBy { normalizeMeasureText(it.publicSummary.sensorPlace) }
            .thenBy { normalizeMeasureText(it.publicSummary.sensorName.orEmpty()) }
            .thenBy { normalizeMeasureText(it.publicSummary.measureName) }
    }

    private fun metricPriority(metricType: WeatherMetricType): Int {
        return when (metricType) {
            WeatherMetricType.TEMPERATURE -> 4
            WeatherMetricType.HUMIDITY -> 3
            WeatherMetricType.PRESSURE -> 2
            WeatherMetricType.OTHER -> 1
        }
    }

    private fun matchesFilter(value: String, filter: String?): Boolean {
        val normalizedFilter = filter?.trim()?.takeIf(String::isNotEmpty) ?: return true
        return normalizeMeasureText(value).contains(normalizeMeasureText(normalizedFilter))
    }

    private fun threshold(metricType: WeatherMetricType): Double {
        return when (metricType) {
            WeatherMetricType.TEMPERATURE -> 0.5
            WeatherMetricType.HUMIDITY -> 3.0
            WeatherMetricType.PRESSURE -> 1.0
            WeatherMetricType.OTHER -> 0.01
        }
    }

    private fun WeatherArchiveDevice.toDevice(): Device = Device(
        id = id,
        type = type,
        name = name,
        location = location,
    )

    private fun parseArchiveTimestamp(value: String): Instant {
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrElse { error("Invalid timestamp '$value' in weather archive.") }
    }

    private fun round2(value: Double): Double = round(value * 100.0) / 100.0

    private data class SeriesKey(
        val sensorId: String,
        val sensorName: String?,
        val sensorPlace: String,
        val measureName: String,
        val measureUnit: String,
    )

    private data class MeasurePoint(
        val timestamp: String,
        val value: Double,
    )

    private data class MutableSeriesAccumulator(
        val metricType: WeatherMetricType,
        val outdoor: Boolean,
        val points: MutableList<MeasurePoint> = mutableListOf(),
        var skippedErrorSamples: Int = 0,
    )

    private data class CandidateSeriesSummary(
        val publicSummary: MeasureSeriesSummary,
        val metricType: WeatherMetricType,
        val outdoor: Boolean,
    )
}
