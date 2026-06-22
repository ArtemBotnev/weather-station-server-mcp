package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class MeasurementResponse(
    val timestamp: String? = null,
    val timeZoneHours: Int,
    val device: Device,
    val measures: List<Measure>,
)
