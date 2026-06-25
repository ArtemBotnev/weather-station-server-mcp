package com.artembotnev.mcp.weatherstation.mcp

import com.artembotnev.mcp.weatherstation.client.WeatherStationClientException
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ToolResultFactory(
    private val json: Json,
) {
    fun success(
        summary: String,
        payload: JsonElement,
        detailsText: String? = null,
    ): CallToolResult {
        val message = if (detailsText != null) {
            "$summary\n\n$detailsText"
        } else {
            val prettyPayload = json.encodeToString(JsonElement.serializer(), payload)
            if (prettyPayload == "\"OK\"") {
                summary
            } else {
                "$summary\n\n$prettyPayload"
            }
        }

        return CallToolResult(
            content = listOf(TextContent(message)),
            structuredContent = buildJsonObject {
                put("summary", summary)
                put("result", payload)
            },
        )
    }

    fun error(throwable: Throwable): CallToolResult {
        val message = when (throwable) {
            is WeatherStationClientException -> buildString {
                append("weather-station-server returned HTTP ")
                append(throwable.statusCode)
                append(" for ")
                append(throwable.endpoint)
                append('.')
                if (throwable.responseBody.isNotBlank()) {
                    append('\n')
                    append(throwable.responseBody)
                }
            }

            else -> throwable.message ?: throwable::class.simpleName ?: "Unknown error"
        }

        return CallToolResult(
            content = listOf(TextContent(message)),
            isError = true,
        )
    }
}
