package com.artembotnev.mcp.weatherstation.application

import com.artembotnev.mcp.weatherstation.model.Measure

internal enum class WeatherMetricType {
    TEMPERATURE,
    HUMIDITY,
    PRESSURE,
    OTHER,
}

internal fun Measure.metricType(): WeatherMetricType {
    val normalizedName = normalizeMeasureText("${measureName} ${sensorName.orEmpty()}")
    val normalizedUnit = normalizeMeasureText(measureUnit)
    return when {
        normalizedName.contains("temp") ||
            normalizedName.contains("темп") ||
            normalizedUnit == "c" ||
            normalizedUnit == "°c" ||
            normalizedUnit == "°с" -> WeatherMetricType.TEMPERATURE

        normalizedName.contains("humid") ||
            normalizedName.contains("влаж") ||
            normalizedUnit.contains("%") -> WeatherMetricType.HUMIDITY

        normalizedName.contains("pressure") ||
            normalizedName.contains("давл") ||
            normalizedUnit.contains("hpa") ||
            normalizedUnit.contains("mbar") ||
            normalizedUnit.contains("mmhg") ||
            normalizedUnit.contains("ммрт") ||
            normalizedUnit.contains("ртст") -> WeatherMetricType.PRESSURE

        else -> WeatherMetricType.OTHER
    }
}

internal fun Measure.isOutdoor(): Boolean {
    val normalizedPlace = normalizeMeasureText(sensorPlace)
    val normalizedName = normalizeMeasureText(sensorName.orEmpty())
    return listOf(normalizedPlace, normalizedName).any { value ->
        value.contains("outdoor") ||
            value.contains("outside") ||
            value.contains("street") ||
            value.contains("улиц")
    }
}

internal fun normalizeMeasureText(value: String): String {
    return value
        .lowercase()
        .replace(" ", "")
        .replace(".", "")
        .replace("/", "")
}
