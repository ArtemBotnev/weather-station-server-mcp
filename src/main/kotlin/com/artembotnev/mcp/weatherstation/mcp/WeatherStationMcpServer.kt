package com.artembotnev.mcp.weatherstation.mcp

import com.artembotnev.mcp.weatherstation.application.MarkdownReportFileService
import com.artembotnev.mcp.weatherstation.application.OutdoorWeatherReportService
import com.artembotnev.mcp.weatherstation.application.SavedReportQueryService
import com.artembotnev.mcp.weatherstation.application.WeatherPeriodSummaryService
import com.artembotnev.mcp.weatherstation.application.WeatherStationService
import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.MeasurementResponse
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherReport
import com.artembotnev.mcp.weatherstation.model.SavedMarkdownReport
import com.artembotnev.mcp.weatherstation.model.SavedReportDocument
import com.artembotnev.mcp.weatherstation.model.SavedReportReadResult
import com.artembotnev.mcp.weatherstation.model.SavedReportSearchResult
import com.artembotnev.mcp.weatherstation.model.SavedReportSummary
import com.artembotnev.mcp.weatherstation.model.WeatherPeriodSummary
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.builtins.ListSerializer

class WeatherStationMcpServer(
    private val service: WeatherStationService,
    private val outdoorWeatherReportService: OutdoorWeatherReportService,
    private val weatherPeriodSummaryService: WeatherPeriodSummaryService,
    private val markdownReportFileService: MarkdownReportFileService,
    private val savedReportQueryService: SavedReportQueryService,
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
                    detailsText = buildDeviceListText(devices),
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
                    detailsText = buildLastMeasurementText(measurement),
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
                    detailsText = buildOutdoorWeatherDetails(report),
                )
            }
        }

        server.addTool(
            name = "get_weather_period_summary",
            description = "Returns a summary for archived weather measurements within a time interval. If filters are omitted, the tool prefers outdoor temperature and humidity plus pressure, and falls back to available measurements on the selected device.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("from") {
                        put("type", "string")
                        put("description", "Required ISO-8601 datetime for the interval start.")
                    }
                    putJsonObject("to") {
                        put("type", "string")
                        put("description", "Required ISO-8601 datetime for the interval end.")
                    }
                    putJsonObject("deviceName") {
                        put("type", "string")
                        put("description", "Optional exact device name. If omitted or not found, the first device from /devices is used.")
                    }
                    putJsonObject("sensorPlace") {
                        put("type", "string")
                        put("description", "Optional sensor place filter. Matches by contains, case-insensitive.")
                    }
                    putJsonObject("sensorName") {
                        put("type", "string")
                        put("description", "Optional sensor name filter. Matches by contains, case-insensitive.")
                    }
                    putJsonObject("measureName") {
                        put("type", "string")
                        put("description", "Optional measure name filter. Matches by contains, case-insensitive.")
                    }
                },
                required = listOf("from", "to"),
            ),
            toolAnnotations = ToolAnnotations(
                title = "Get weather period summary",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = true,
            ),
        ) { request ->
            runTool {
                val from = request.requireString("from")
                val to = request.requireString("to")
                val deviceName = request.optionalString("deviceName")
                val sensorPlace = request.optionalString("sensorPlace")
                val sensorName = request.optionalString("sensorName")
                val measureName = request.optionalString("measureName")
                val report = weatherPeriodSummaryService.getSummary(
                    from = from,
                    to = to,
                    deviceName = deviceName,
                    sensorPlace = sensorPlace,
                    sensorName = sensorName,
                    measureName = measureName,
                )
                resultFactory.success(
                    summary = buildPeriodWeatherSummary(report),
                    payload = json.encodeToJsonElement(WeatherPeriodSummary.serializer(), report),
                    detailsText = buildPeriodWeatherDetails(report),
                )
            }
        }

        server.addTool(
            name = "save_weather_report_markdown",
            description = "Saves a human-readable weather report to a Markdown file in the reports directory beside the runtime jar, or beside the current working directory when running outside a jar.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("reportType") {
                        put("type", "string")
                        put("description", "Required report type used in the file name, for example 'period_summary'.")
                    }
                    putJsonObject("reportMarkdown") {
                        put("type", "string")
                        put("description", "Required human-readable Markdown body to save.")
                    }
                    putJsonObject("title") {
                        put("type", "string")
                        put("description", "Optional document title. Defaults to 'Weather report'.")
                    }
                    putJsonObject("reportTime") {
                        put("type", "string")
                        put("description", "Optional report time or interval text to store inside the file.")
                    }
                    putJsonObject("reportFrom") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 datetime marking the start of the report interval.")
                    }
                    putJsonObject("reportTo") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 datetime marking the end of the report interval.")
                    }
                    putJsonObject("sourceTool") {
                        put("type", "string")
                        put("description", "Optional source tool name that produced the report.")
                    }
                },
                required = listOf("reportType", "reportMarkdown"),
            ),
            toolAnnotations = ToolAnnotations(
                title = "Save weather report markdown",
                readOnlyHint = false,
                idempotentHint = false,
                openWorldHint = false,
            ),
        ) { request ->
            runTool {
                val reportType = request.requireString("reportType")
                val reportMarkdown = request.requireString("reportMarkdown")
                val title = request.optionalString("title")
                val reportTime = request.optionalString("reportTime")
                val reportFrom = request.optionalString("reportFrom")
                val reportTo = request.optionalString("reportTo")
                val sourceTool = request.optionalString("sourceTool")
                val savedReport = markdownReportFileService.saveReport(
                    reportType = reportType,
                    reportMarkdown = reportMarkdown,
                    reportTime = reportTime,
                    reportFrom = reportFrom,
                    reportTo = reportTo,
                    title = title,
                    sourceTool = sourceTool,
                )
                resultFactory.success(
                    summary = "Saved Markdown report to ${savedReport.fileName}.",
                    payload = json.encodeToJsonElement(SavedMarkdownReport.serializer(), savedReport),
                    detailsText = buildSavedReportDetails(savedReport),
                )
            }
        }

        server.addTool(
            name = "search_saved_reports",
            description = "Searches saved Markdown weather reports by file name, metadata, time ranges, or text content.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("fileName") {
                        put("type", "string")
                        put("description", "Optional exact file name.")
                    }
                    putJsonObject("reportType") {
                        put("type", "string")
                        put("description", "Optional exact report type.")
                    }
                    putJsonObject("sourceTool") {
                        put("type", "string")
                        put("description", "Optional exact source tool name.")
                    }
                    putJsonObject("createdFrom") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 start of the saved file creation window.")
                    }
                    putJsonObject("createdTo") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 end of the saved file creation window.")
                    }
                    putJsonObject("reportFrom") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 start of the report interval to match.")
                    }
                    putJsonObject("reportTo") {
                        put("type", "string")
                        put("description", "Optional ISO-8601 end of the report interval to match.")
                    }
                    putJsonObject("query") {
                        put("type", "string")
                        put("description", "Optional case-insensitive text search across title, metadata, and report body.")
                    }
                    putJsonObject("limit") {
                        put("type", "integer")
                        put("description", "Optional result limit. Defaults to 20.")
                    }
                    putJsonObject("includePreview") {
                        put("type", "boolean")
                        put("description", "Include a short text preview for each report. Defaults to true.")
                    }
                },
            ),
            toolAnnotations = ToolAnnotations(
                title = "Search saved reports",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = false,
            ),
        ) { request ->
            runTool {
                val result = savedReportQueryService.searchReports(
                    fileName = request.optionalString("fileName"),
                    reportType = request.optionalString("reportType"),
                    sourceTool = request.optionalString("sourceTool"),
                    createdFrom = request.optionalString("createdFrom"),
                    createdTo = request.optionalString("createdTo"),
                    reportFrom = request.optionalString("reportFrom"),
                    reportTo = request.optionalString("reportTo"),
                    query = request.optionalString("query"),
                    limit = request.optionalInt("limit") ?: 20,
                    includePreview = request.optionalBoolean("includePreview") ?: true,
                )
                resultFactory.success(
                    summary = "Found ${result.totalFound} saved report(s).",
                    payload = json.encodeToJsonElement(SavedReportSearchResult.serializer(), result),
                    detailsText = buildSavedReportSearchDetails(result),
                )
            }
        }

        server.addTool(
            name = "read_saved_reports",
            description = "Reads the full text content of one or more saved Markdown weather reports.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("fileNames") {
                        put("type", "array")
                        putJsonObject("items") {
                            put("type", "string")
                        }
                        put("description", "Required list of saved report file names.")
                    }
                },
                required = listOf("fileNames"),
            ),
            toolAnnotations = ToolAnnotations(
                title = "Read saved reports",
                readOnlyHint = true,
                idempotentHint = true,
                openWorldHint = false,
            ),
        ) { request ->
            runTool {
                val fileNames = request.requireStringList("fileNames")
                val result = savedReportQueryService.readReports(fileNames)
                resultFactory.success(
                    summary = "Read ${result.totalRead} saved report(s).",
                    payload = json.encodeToJsonElement(SavedReportReadResult.serializer(), result),
                    detailsText = buildSavedReportReadDetails(result),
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

    private fun CallToolRequest.requireString(name: String): String {
        return optionalString(name) ?: error("Argument '$name' must be a non-empty string.")
    }

    private fun CallToolRequest.requireStringList(name: String): List<String> {
        return optionalStringList(name) ?: error("Argument '$name' must be a non-empty string array.")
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

    private fun CallToolRequest.optionalStringList(name: String): List<String>? {
        val element = arguments?.get(name) ?: return null
        return (element as? JsonArray ?: element.jsonArray)
            .mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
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

    private fun buildPeriodWeatherSummary(report: WeatherPeriodSummary): String {
        return buildString {
            append("Selected device ")
            append(report.selectedDevice.name)
            append(" (")
            append(report.selectionStrategy)
            append("). Interval ")
            append(report.from)
            append(" to ")
            append(report.to)
            append(". Returned ")
            append(report.series.size)
            append(" measurement series.")
        }
    }

    private fun buildSavedReportDetails(report: SavedMarkdownReport): String {
        return buildString {
            append("Saved file: ")
            appendLine(report.filePath)
            append("Report type: ")
            appendLine(report.reportType)
            append("Created at: ")
            appendLine(report.createdAt)
            report.reportTime?.let {
                append("Report time: ")
                appendLine(it)
            }
            report.reportFrom?.let {
                append("Report from: ")
                appendLine(it)
            }
            report.reportTo?.let {
                append("Report to: ")
                appendLine(it)
            }
            report.sourceTool?.let {
                append("Source tool: ")
                appendLine(it)
            }
        }.trim()
    }

    private fun buildSavedReportSearchDetails(result: SavedReportSearchResult): String {
        if (result.reports.isEmpty()) {
            return "No saved reports matched the request."
        }

        return buildString {
            appendLine("Matched reports:")
            result.reports.forEachIndexed { index, report ->
                append(index + 1)
                append(". ")
                append(report.fileName)
                append(" | ")
                append(report.reportType)
                append(" | created ")
                append(report.createdAt)
                report.reportFrom?.let {
                    append(" | report ")
                    append(it)
                    report.reportTo?.let { end ->
                        append(" -> ")
                        append(end)
                    }
                }
                report.sourceTool?.let {
                    append(" | ")
                    append(it)
                }
                appendLine()
                report.preview?.let {
                    append("   ")
                    appendLine(it)
                }
            }
        }.trim()
    }

    private fun buildSavedReportReadDetails(result: SavedReportReadResult): String {
        return buildString {
            result.reports.forEachIndexed { index, report ->
                if (index > 0) {
                    appendLine()
                    appendLine("---")
                    appendLine()
                }
                append(report.title)
                append(" [")
                append(report.fileName)
                appendLine("]")
                append("Created at: ")
                appendLine(report.createdAt)
                report.reportFrom?.let {
                    append("Report from: ")
                    appendLine(it)
                }
                report.reportTo?.let {
                    append("Report to: ")
                    appendLine(it)
                }
                report.sourceTool?.let {
                    append("Source tool: ")
                    appendLine(it)
                }
                appendLine()
                appendLine(report.content)
            }
        }.trim()
    }

    private fun buildDeviceListText(devices: List<Device>): String {
        return buildString {
            appendLine("Devices:")
            devices.forEach { device ->
                append("- #")
                append(device.id)
                append(' ')
                append(device.name)
                append(" (")
                append(device.type)
                append("), location: ")
                appendLine(device.location)
            }
        }.trim()
    }

    private fun buildLastMeasurementText(measurement: MeasurementResponse): String {
        return buildString {
            append("Device: ")
            append(measurement.device.name)
            append(" (#")
            append(measurement.device.id)
            append(", ")
            append(measurement.device.type)
            appendLine(")")
            append("Location: ")
            appendLine(measurement.device.location)
            append("Timestamp: ")
            appendLine(measurement.timestamp ?: "not provided")
            append("Timezone offset: UTC")
            appendLine(formatUtcOffset(measurement.timeZoneHours))
            appendLine()
            appendLine("Measurements:")
            measurement.measures.forEach { measure ->
                append("- ")
                append(measure.sensorName ?: measure.sensorId)
                append(" / ")
                append(measure.measureName)
                append(": ")
                append(measure.measureValue)
                append(' ')
                append(measure.measureUnit)
                append(" [")
                append(measure.sensorPlace)
                append(']')
                if (measure.sensorError) {
                    append(" sensor error")
                }
                measure.dailyCalculation?.let { daily ->
                    append(" | day min ")
                    append(daily.minValue)
                    append(", max ")
                    append(daily.maxValue)
                    append(", avg ")
                    append(daily.averageValue)
                }
                appendLine()
            }
        }.trim()
    }

    private fun buildOutdoorWeatherDetails(report: OutdoorWeatherReport): String {
        return buildString {
            append("Device: ")
            append(report.selectedDevice.name)
            append(" (#")
            append(report.selectedDevice.id)
            append(")")
            appendLine()
            append("Latest sample: ")
            append(report.latest.timestamp)
            append(" | ")
            append(report.latest.temperatureCelsius)
            append(" °C, ")
            append(report.latest.humidityPercent)
            append("%, ")
            append(report.latest.pressureValue)
            append(' ')
            append(report.latest.pressureUnit)
            appendLine()
            appendLine()
            appendLine("Last 30 minutes:")
            appendLine(formatWindowSummary(report.last30Minutes))
            appendLine()
            appendLine("Last 24 hours:")
            appendLine(formatWindowSummary(report.last24Hours))
            appendLine()
            append("Recommendation: ")
            append(report.clothingRecommendation)
        }.trim()
    }

    private fun buildPeriodWeatherDetails(report: WeatherPeriodSummary): String {
        return buildString {
            append("Device: ")
            append(report.selectedDevice.name)
            append(" (#")
            append(report.selectedDevice.id)
            append(")")
            appendLine()
            append("Interval: ")
            append(report.from)
            append(" -> ")
            append(report.to)
            appendLine()
            if (report.sensorPlaceFilter != null || report.sensorNameFilter != null || report.measureNameFilter != null) {
                append("Filters: ")
                append(
                    listOfNotNull(
                        report.sensorPlaceFilter?.let { "place contains '$it'" },
                        report.sensorNameFilter?.let { "sensor contains '$it'" },
                        report.measureNameFilter?.let { "measure contains '$it'" },
                    ).joinToString(", "),
                )
                appendLine()
            }
            appendLine()
            appendLine("Series:")
            report.series.forEachIndexed { index, series ->
                append(index + 1)
                append(". ")
                append(series.measureName)
                series.sensorName?.takeIf { it.isNotBlank() }?.let {
                    append(" / ")
                    append(it)
                }
                append(" [")
                append(series.sensorPlace)
                append("] ")
                append('(')
                append(series.measureUnit)
                append(')')
                appendLine()
                append("   Samples: ")
                append(series.sampleCount)
                append(", trend: ")
                append(series.trend)
                if (series.skippedErrorSamples > 0) {
                    append(", skipped errors: ")
                    append(series.skippedErrorSamples)
                }
                appendLine()
                append("   First/last: ")
                append(series.firstValue)
                append(" -> ")
                append(series.lastValue)
                append(' ')
                append(series.measureUnit)
                append(", delta ")
                append(series.delta)
                append(' ')
                append(series.measureUnit)
                appendLine()
                append("   Min/max/avg: ")
                append(series.min)
                append(" / ")
                append(series.max)
                append(" / ")
                append(series.average)
                append(' ')
                append(series.measureUnit)
                appendLine()
                append("   Timestamps: ")
                append(series.firstTimestamp)
                append(" -> ")
                append(series.lastTimestamp)
                appendLine()
            }
        }.trim()
    }

    private fun formatWindowSummary(window: com.artembotnev.mcp.weatherstation.model.WeatherWindowSummary): String {
        return buildString {
            append("  Interval: ")
            append(window.from)
            append(" -> ")
            append(window.to)
            appendLine()
            append("  Samples: ")
            append(window.sampleCount)
            appendLine()
            append("  Temperature: ")
            append(formatAggregate(window.temperature))
            appendLine()
            append("  Humidity: ")
            append(formatAggregate(window.humidity))
            appendLine()
            append("  Pressure: ")
            append(formatAggregate(window.pressure))
        }
    }

    private fun formatAggregate(aggregate: com.artembotnev.mcp.weatherstation.model.MeasurementAggregate): String {
        return buildString {
            append("min ")
            append(aggregate.min)
            append(", max ")
            append(aggregate.max)
            append(", avg ")
            append(aggregate.average)
            append(' ')
            append(aggregate.unit)
            append(", trend ")
            append(aggregate.trend)
        }
    }

    private fun formatUtcOffset(timeZoneHours: Int): String {
        return if (timeZoneHours >= 0) {
            "+$timeZoneHours"
        } else {
            timeZoneHours.toString()
        }
    }
}
