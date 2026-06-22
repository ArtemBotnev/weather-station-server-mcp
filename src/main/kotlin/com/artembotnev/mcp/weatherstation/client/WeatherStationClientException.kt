package com.artembotnev.mcp.weatherstation.client

class WeatherStationClientException(
    val statusCode: Int,
    val endpoint: String,
    val responseBody: String,
) : RuntimeException("Weather station request failed: HTTP $statusCode for $endpoint")
