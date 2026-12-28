package de.koehntopp.streamcast.ui

import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import java.text.DateFormat
import java.util.Date
import java.util.Locale

object TimeUtil {

    /** "m:ss" or "h:mm:ss", never negative. */
    fun formatMs(msRaw: Long): String {
        val totalSeconds = (msRaw.coerceAtLeast(0)) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    fun formatDate(epochMs: Long): String =
        if (epochMs <= 0) "" else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMs))

    /** Compact list date: "26.12.26"; empty when unknown. Saves width so the
     * duration on the same line is never truncated (device feedback). */
    fun formatDateCompact(epochMs: Long): String =
        if (epochMs <= 0) ""
        else java.text.SimpleDateFormat("dd.MM.yy", Locale.getDefault()).format(Date(epochMs))

    fun progressFraction(episode: Episode): Float = when {
        episode.state == EpisodeState.LISTENED -> 1f
        episode.durationMs <= 0 -> 0f
        else -> (episode.positionMs.toFloat() / episode.durationMs).coerceIn(0f, 1f)
    }

    /**
     * Parses "H:MM:SS", "MM:SS", "SS", and fractional variants such as
     * "0:00:01.000" or "63.4". Returns milliseconds; 0 when unparseable.
     */
    fun parseHmss(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0
        val parts = trimmed.split(":")
        return try {
            when (parts.size) {
                // Whole seconds, but accept decimals: "63.4" -> 63400.
                1 -> {
                    val seconds = parts[0].trim().toDoubleOrNull() ?: return 0
                    Math.round(seconds * 1000)
                }
                2 -> {
                    val minutes = parts[0].trim().toLong()
                    val seconds = parts[1].trim().toDouble()
                    minutes * 60_000 + Math.round(seconds * 1000)
                }
                3 -> {
                    val hours = parts[0].trim().toLong()
                    val minutes = parts[1].trim().toLong()
                    val seconds = parts[2].trim().toDouble()
                    (hours * 3600 + minutes * 60) * 1000 + Math.round(seconds * 1000)
                }
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
    }

    /** Compact list duration: "45 min", "1 hr", "1 hr 27 min"; empty when unknown. */
    fun formatDurationShort(msRaw: Long): String {
        val totalMinutes = (msRaw.coerceAtLeast(0) + 30_000) / 60_000 // rounded to the minute
        if (totalMinutes <= 0) return ""
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours > 0 && minutes > 0 -> "$hours hr $minutes min"
            hours > 0 -> "$hours hr"
            else -> "$minutes min"
        }
    }

    /** Rest of a started episode, like [formatDurationShort] but at least "1 min". */
    fun formatTimeLeft(episode: Episode): String =
        formatDurationShort((episode.durationMs - episode.positionMs).coerceAtLeast(60_000))

    /** Maps a 0..1 drag fraction onto a position, clamped at both ends. */
    fun seekFractionToMs(fraction: Float, durationMs: Long): Long =
        if (durationMs <= 0) 0 else (fraction * durationMs).toLong().coerceIn(0, durationMs)

    /** Parses RFC 822 and ISO-8601 dates found in feeds; 0 when unparseable. */
    fun parseDate(raw: String): Long {
        if (raw.isBlank()) return 0
        // ISO-8601 with offset or Z
        runCatching { return java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
        runCatching {
            return java.time.LocalDateTime.parse(raw)
                .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        // RFC 1123
        runCatching {
            return java.time.ZonedDateTime
                .parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
        }
        // Common legacy formats
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss z",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            runCatching {
                val format = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                format.isLenient = false
                return format.parse(raw)?.time ?: continue
            }
        }
        return 0
    }
}