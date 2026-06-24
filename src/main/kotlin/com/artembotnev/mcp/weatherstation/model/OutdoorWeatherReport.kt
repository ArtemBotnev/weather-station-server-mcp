package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class OutdoorWeatherReport(
    val requestedDeviceName: String? = null,
    val selectionStrategy: String,
    val selectedDevice: Device,
    val latest: OutdoorWeatherSample,
    val last30Minutes: WeatherWindowSummary,
    val last24Hours: WeatherWindowSummary,
    val clothingRecommendation: String,
)

@Serializable
data class WeatherWindowSummary(
    val from: String,
    val to: String,
    val sampleCount: Int,
    val temperature: MeasurementAggregate,
    val humidity: MeasurementAggregate,
    val pressure: MeasurementAggregate,
)

@Serializable
data class MeasurementAggregate(
    val unit: String,
    val min: Double,
    val max: Double,
    val average: Double,
    val trend: String,
)
