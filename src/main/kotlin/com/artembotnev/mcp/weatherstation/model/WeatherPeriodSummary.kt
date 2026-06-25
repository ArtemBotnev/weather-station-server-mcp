package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class WeatherPeriodSummary(
    val requestedDeviceName: String? = null,
    val selectionStrategy: String,
    val selectedDevice: Device,
    val from: String,
    val to: String,
    val sensorPlaceFilter: String? = null,
    val sensorNameFilter: String? = null,
    val measureNameFilter: String? = null,
    val series: List<MeasureSeriesSummary>,
)

@Serializable
data class MeasureSeriesSummary(
    val sensorId: String,
    val sensorName: String? = null,
    val sensorPlace: String,
    val measureName: String,
    val measureUnit: String,
    val metricType: String,
    val sampleCount: Int,
    val skippedErrorSamples: Int,
    val firstValue: Double,
    val lastValue: Double,
    val delta: Double,
    val min: Double,
    val max: Double,
    val average: Double,
    val trend: String,
    val firstTimestamp: String,
    val lastTimestamp: String,
)
