package com.artembotnev.mcp.weatherstation.model

import kotlinx.serialization.Serializable

@Serializable
data class Measure(
    val sensorId: String,
    val sensorName: String? = null,
    val measureName: String,
    val measureValue: Double,
    val measureUnit: String,
    val sensorPlace: String,
    val sensorError: Boolean = false,
    val dailyCalculation: DailyCalculation? = null,
)

@Serializable
data class DailyCalculation(
    val maxValue: Double,
    val minValue: Double,
    val averageValue: Double,
    val maxValueTime: String? = null,
    val minValueTime: String? = null,
)
