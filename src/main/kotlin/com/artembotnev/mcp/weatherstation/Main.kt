package com.artembotnev.mcp.weatherstation

import com.artembotnev.mcp.weatherstation.application.WeatherStationService
import com.artembotnev.mcp.weatherstation.client.WeatherStationHttpClient
import com.artembotnev.mcp.weatherstation.config.PropertiesConfigLoader
import com.artembotnev.mcp.weatherstation.mcp.WeatherStationMcpServer
import com.artembotnev.mcp.weatherstation.serialization.AppJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.buffered
import io.ktor.utils.io.streams.asInput

fun main() {
    val config = PropertiesConfigLoader().load()
    val httpClient = createHttpClient()
    val weatherStationClient = WeatherStationHttpClient(
        baseUrl = config.weatherServerBaseUrl,
        httpClient = httpClient,
        json = AppJson.instance,
    )
    val service = WeatherStationService(weatherStationClient)
    val server = WeatherStationMcpServer(service, AppJson.instance).create()
    val transport = StdioServerTransport(
        System.`in`.asInput(),
        System.out.asSink().buffered(),
    ) {
    }

    httpClient.use {
        runBlocking {
            val session = server.createSession(transport)
            val done = Job()
            session.onClose {
                done.complete()
            }
            done.join()
        }
    }
}

private fun createHttpClient(): HttpClient = HttpClient(CIO) {
    install(ContentNegotiation) {
        json(AppJson.instance)
    }
}
