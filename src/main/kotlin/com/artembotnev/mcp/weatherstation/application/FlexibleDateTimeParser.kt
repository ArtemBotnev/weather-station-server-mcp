package com.artembotnev.mcp.weatherstation.application

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

internal class FlexibleDateTimeParser(
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    fun parseInstant(argumentName: String, value: String): Instant {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) {
            "Argument '$argumentName' must be a non-empty datetime string."
        }

        parseAbsoluteInstant(trimmed)?.let { return it }
        parseFlexibleLocalDateTime(trimmed)?.let { return it.atZone(clock.zone).toInstant() }

        error(
            "Argument '$argumentName' has unsupported datetime format '$value'. " +
                "Examples: 2026-06-25T14:00:00+03:00, 2026-06-25 14:00, 25.06 14:00, 14:00, 14, 5 утра, 12 дня.",
        )
    }

    private fun parseAbsoluteInstant(value: String): Instant? {
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .getOrNull()
    }

    private fun parseFlexibleLocalDateTime(value: String): LocalDateTime? {
        runCatching { LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }.getOrNull()?.let { return it }

        val normalized = normalizeText(value)
        parseRelativeDateTime(normalized)?.let { return it }

        splitDateAndTime(value)?.let { (datePart, timePart) ->
            val date = parseDate(datePart) ?: return@let null
            val time = parseTime(timePart) ?: return@let null
            return LocalDateTime.of(date, time)
        }

        parseDate(value)?.let { return it.atStartOfDay() }
        parseTime(value)?.let { return LocalDateTime.of(LocalDate.now(clock), it) }

        return null
    }

    private fun parseRelativeDateTime(normalized: String): LocalDateTime? {
        RELATIVE_DATE_TIME_REGEX.matchEntire(normalized)?.let { match ->
            val date = resolveRelativeDate(match.groupValues[1]) ?: return null
            val time = parseTime(match.groupValues[2]) ?: return null
            return LocalDateTime.of(date, time)
        }

        resolveRelativeDate(normalized)?.let { return it.atStartOfDay() }
        return null
    }

    private fun resolveRelativeDate(value: String): LocalDate? {
        val today = LocalDate.now(clock)
        return when (value) {
            "сегодня", "today" -> today
            "вчера", "yesterday" -> today.minusDays(1)
            "завтра", "tomorrow" -> today.plusDays(1)
            else -> null
        }
    }

    private fun splitDateAndTime(value: String): Pair<String, String>? {
        ISO_DATE_TIME_SPLIT_REGEX.matchEntire(value.trim())?.let { match ->
            return match.groupValues[1] to match.groupValues[2]
        }
        DOT_DATE_TIME_SPLIT_REGEX.matchEntire(value.trim())?.let { match ->
            return match.groupValues[1] to match.groupValues[2]
        }
        return null
    }

    private fun parseDate(value: String): LocalDate? {
        val trimmed = value.trim()
        runCatching { LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()?.let { return it }

        DOT_DATE_REGEX.matchEntire(trimmed)?.let { match ->
            val day = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: LocalDate.now(clock).year
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }

        return null
    }

    private fun parseTime(value: String): LocalTime? {
        val normalized = normalizeTimeText(value)

        return when (normalized) {
            "полдень", "noon" -> LocalTime.NOON
            "полночь", "midnight" -> LocalTime.MIDNIGHT
            else -> parseTimeWithDayPart(normalized) ?: parsePlainTime(normalized)
        }
    }

    private fun parseTimeWithDayPart(value: String): LocalTime? {
        val match = DAY_PART_TIME_REGEX.matchEntire(value) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val second = match.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        if (minute !in 0..59 || second !in 0..59) {
            return null
        }

        val normalizedHour = when (match.groupValues[4]) {
            "утра", "ночи" -> when (hour) {
                12 -> 0
                in 0..11 -> hour
                else -> return null
            }

            "дня", "вечера" -> when (hour) {
                12 -> 12
                in 1..11 -> hour + 12
                else -> return null
            }

            else -> return null
        }

        return LocalTime.of(normalizedHour, minute, second)
    }

    private fun parsePlainTime(value: String): LocalTime? {
        val match = PLAIN_TIME_REGEX.matchEntire(value) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val second = match.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return null
        }
        return LocalTime.of(hour, minute, second)
    }

    private fun normalizeText(value: String): String {
        return value.trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
    }

    private fun normalizeTimeText(value: String): String {
        return normalizeText(value)
            .removePrefix("с ")
            .removePrefix("со ")
            .removePrefix("до ")
            .removePrefix("в ")
            .removeSuffix(".")
            .trim()
    }

    companion object {
        private val RELATIVE_DATE_TIME_REGEX =
            Regex("^(сегодня|вчера|завтра|today|yesterday|tomorrow)(?:\\s+в)?\\s+(.+)$")
        private val ISO_DATE_TIME_SPLIT_REGEX =
            Regex("^(\\d{4}-\\d{1,2}-\\d{1,2})[T\\s]+(.+)$")
        private val DOT_DATE_TIME_SPLIT_REGEX =
            Regex("^(\\d{1,2}\\.\\d{1,2}(?:\\.\\d{4})?)(?:\\s+в)?\\s+(.+)$")
        private val DOT_DATE_REGEX =
            Regex("^(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{4}))?$")
        private val DAY_PART_TIME_REGEX =
            Regex("^(\\d{1,2})(?::(\\d{1,2}))?(?::(\\d{1,2}))?\\s*(утра|дня|вечера|ночи)$")
        private val PLAIN_TIME_REGEX =
            Regex("^(\\d{1,2})(?::(\\d{1,2}))?(?::(\\d{1,2}))?(?:\\s*(?:час|часа|часов|ч))?$")
    }
}
