package com.artembotnev.mcp.weatherstation.storage

import com.artembotnev.mcp.weatherstation.model.Device
import com.artembotnev.mcp.weatherstation.model.OutdoorWeatherSample
import com.artembotnev.mcp.weatherstation.model.WeatherArchive
import com.artembotnev.mcp.weatherstation.model.WeatherArchiveDevice
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class WeatherArchiveRepository(
    storageFile: String,
    private val json: Json,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val path = Path(storageFile)
    private val retention = Duration.ofHours(24)
    private val lock = ReentrantLock()

    fun readArchive(): WeatherArchive = lock.withLock {
        trimAndPersistIfNeeded(loadUnsafe())
    }

    fun findDevice(deviceId: Int): WeatherArchiveDevice? = lock.withLock {
        trimAndPersistIfNeeded(loadUnsafe()).devices.firstOrNull { it.id == deviceId }
    }

    fun upsertSample(
        device: Device,
        sample: OutdoorWeatherSample,
    ) = lock.withLock {
        val archive = loadUnsafe()
        val cutoff = clock.instant().minus(retention)
        val mergedDevices = archive.devices
            .map { existing ->
                if (existing.id == device.id) {
                    existing.copy(
                        type = device.type,
                        name = device.name,
                        location = device.location,
                        samples = mergeSamples(existing.samples, sample, cutoff),
                    )
                } else {
                    existing.copy(samples = existing.samples.filter { parseTimestamp(it.timestamp) >= cutoff })
                }
            }
            .toMutableList()

        if (mergedDevices.none { it.id == device.id }) {
            mergedDevices += WeatherArchiveDevice(
                id = device.id,
                type = device.type,
                name = device.name,
                location = device.location,
                samples = mergeSamples(emptyList(), sample, cutoff),
            )
        }

        persistUnsafe(
            WeatherArchive(
                devices = mergedDevices
                    .filter { it.samples.isNotEmpty() }
                    .sortedBy { it.id },
            ),
        )
    }

    private fun trimAndPersistIfNeeded(archive: WeatherArchive): WeatherArchive {
        val cutoff = clock.instant().minus(retention)
        val trimmed = archive.copy(
            devices = archive.devices
                .map { device ->
                    device.copy(
                        samples = device.samples.filter { parseTimestamp(it.timestamp) >= cutoff },
                    )
                }
                .filter { it.samples.isNotEmpty() }
                .sortedBy { it.id },
        )

        if (trimmed != archive) {
            persistUnsafe(trimmed)
        }

        return trimmed
    }

    private fun loadUnsafe(): WeatherArchive {
        if (!path.exists()) {
            return WeatherArchive()
        }

        val content = path.readText()
        if (content.isBlank()) {
            return WeatherArchive()
        }

        return json.decodeFromString<WeatherArchive>(content)
    }

    private fun persistUnsafe(archive: WeatherArchive) {
        path.parent?.createDirectories()
        val tempPath = path.resolveSibling("${path.name}.tmp")
        tempPath.writeText(json.encodeToString(archive))
        runCatching {
            Files.move(
                tempPath,
                path,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }.getOrElse {
            Files.move(
                tempPath,
                path,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun mergeSamples(
        samples: List<OutdoorWeatherSample>,
        sample: OutdoorWeatherSample,
        cutoff: Instant,
    ): List<OutdoorWeatherSample> {
        return (samples.asSequence() + sequenceOf(sample))
            .filter { parseTimestamp(it.timestamp) >= cutoff }
            .groupBy { it.timestamp }
            .map { (_, items) -> items.last() }
            .sortedBy { parseTimestamp(it.timestamp) }
    }

    private fun parseTimestamp(value: String): Instant {
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrElse { error("Invalid timestamp '$value' in weather archive.") }
    }
}
