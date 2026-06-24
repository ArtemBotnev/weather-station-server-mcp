package com.artembotnev.mcp.weatherstation.mcp

import com.artembotnev.mcp.weatherstation.application.OutdoorWeatherReportService
import com.artembotnev.mcp.weatherstation.application.WeatherStationService
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherReport
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.builtins.ListSerializer

class WeatherStationMcpServer(
    private val service: WeatherStationService,
    private val outdoorWeatherReportService: OutdoorWeatherReportService,
    private val json: Json,
) {
    private val resultFactory = ToolResultFactory(json)

    fun create(): Server {
        val server = Server(
            serverInfo = Implementation(
                name = "weather-station-mcp",
                version = "1.0.0",
            ),
            options = ServerOptions(
                capabilities = ServerCapabilities(
                    tools = ServerCapabilities.Tools(listChanged = false),
                ),
            ),
        )

        registerTools(server)

        return server
    }

    private fun registerTools(server: Server) {
        server.addTool(
            name = "list_devices",
            description = "Returns all weather station devices from weather-station-server.",
            inputSchema = ToolSchema(),
            toolAnnotations = ToolAnnotations(
                title = "List devices",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = true,
            ),
        ) { _ ->
            runTool {
                val devices = service.listDevices()
                resultFactory.success(
                    summary = "Fetched ${devices.size} device(s).",
                    payload = json.encodeToJsonElement(ListSerializer(Device.serializer()), devices),
                )
            }
        }

        server.addTool(
            name = "get_last_measurement",
            description = "Returns the latest measurement batch for a device.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("deviceId") {
                        put("type", "integer")
                        put("description", "Device identifier from /devices.")
                    }
                    putJsonObject("includeAdditional") {
                        put("type", "boolean")
                        put("description", "Include daily min/max/average calculations.")
                    }
                },
                required = listOf("deviceId"),
            ),
            toolAnnotations = ToolAnnotations(
                title = "Get last measurement",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = true,
            ),
        ) { request ->
            runTool {
                val deviceId = request.requireInt("deviceId")
                val includeAdditional = request.optionalBoolean("includeAdditional") ?: false
                val measurement = service.getLastMeasurement(deviceId, includeAdditional)
                resultFactory.success(
                    summary = "Fetched ${measurement.measures.size} measurement(s) for device $deviceId.",
                    payload = json.encodeToJsonElement(MeasurementResponse.serializer(), measurement),
                )
            }
        }

        server.addTool(
            name = "get_device_analytics",
            description = "Returns error analytics for all devices or for one device.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("deviceId") {
                        put("type", "integer")
                        put("description", "Optional device identifier. If omitted, analytics for all devices is returned.")
                    }
                },
            ),
            toolAnnotations = ToolAnnotations(
                title = "Get analytics",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = true,
            ),
        ) { request ->
            runTool {
                val deviceId = request.optionalInt("deviceId")
                val analytics = service.getDeviceAnalytics(deviceId)
                val summary = if (deviceId == null) {
                    "Fetched analytics for all devices."
                } else {
                    "Fetched analytics for device $deviceId."
                }
                resultFactory.success(summary, analytics)
            }
        }

        server.addTool(
            name = "get_outdoor_weather_report",
            description = "Returns the latest outdoor weather measurement, 30-minute and 24-hour summaries, and clothing recommendation.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("deviceName") {
                        put("type", "string")
                        put("description", "Optional exact device name. If omitted or not found, the first device from /devices is used.")
                    }
                },
            ),
            toolAnnotations = ToolAnnotations(
                title = "Get outdoor weather report",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = true,
            ),
        ) { request ->
            runTool {
                val deviceName = request.optionalString("deviceName")
                val report = outdoorWeatherReportService.getReport(deviceName)
                resultFactory.success(
                    summary = buildOutdoorWeatherSummary(report),
                    payload = json.encodeToJsonElement(OutdoorWeatherReport.serializer(), report),
                )
            }
        }
    }

    private suspend inline fun runTool(crossinline block: suspend () -> CallToolResult): CallToolResult {
        return try {
            block()
        } catch (throwable: Throwable) {
            resultFactory.error(throwable)
        }
    }

    private fun CallToolRequest.requireInt(name: String): Int {
        return optionalInt(name) ?: error("Argument '$name' must be an integer.")
    }

    private fun CallToolRequest.optionalInt(name: String): Int? {
        return arguments?.get(name)?.jsonPrimitive?.intOrNull
    }

    private fun CallToolRequest.optionalBoolean(name: String): Boolean? {
        return arguments?.get(name)?.jsonPrimitive?.booleanOrNull
            ?: arguments?.get(name)?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
    }

    private fun CallToolRequest.optionalString(name: String): String? {
        return arguments?.get(name)?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun buildOutdoorWeatherSummary(report: OutdoorWeatherReport): String {
        return buildString {
            append("Selected device ")
            append(report.selectedDevice.name)
            append(" (")
            append(report.selectionStrategy)
            append("). Latest outdoor weather: ")
            append(report.latest.temperatureCelsius)
            append(" °C, ")
            append(report.latest.humidityPercent)
            append("% humidity, ")
            append(report.latest.pressureValue)
            append(' ')
            append(report.latest.pressureUnit)
            append(".")
        }
    }
}
