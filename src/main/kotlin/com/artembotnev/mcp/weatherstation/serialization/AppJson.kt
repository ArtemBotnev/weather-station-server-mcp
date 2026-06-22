package com.artembotnev.mcp.weatherstation.serialization

import kotlinx.serialization.json.Json

object AppJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        explicitNulls = false
    }
}
