package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class OutdoorWeatherSample(
    val timestamp: String,
    val temperatureCelsius: Double,
    val humidityPercent: Double,
    val pressureValue: Double,
    val pressureUnit: String,
)
