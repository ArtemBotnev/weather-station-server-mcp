package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class WeatherArchive(
    val devices: List<WeatherArchiveDevice> = emptyList(),
)

@Serializable
data class WeatherArchiveDevice(
    val id: Int,
    val type: String,
    val name: String,
    val location: String,
    val samples: List<OutdoorWeatherSample> = emptyList(),
)
