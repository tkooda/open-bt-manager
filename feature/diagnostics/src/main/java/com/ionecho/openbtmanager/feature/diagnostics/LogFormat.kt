package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LINE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
private val FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

/**
 * "yyyy-MM-dd HH:mm:ss.SSS [category] type address detail"; a missing address is "-".
 * A non-null [deviceLabel] is shown before the address.
 */
fun formatLogLine(entry: EventEntry, zone: ZoneId = ZoneId.systemDefault(), deviceLabel: String? = null): String {
    val time = LINE_TIME.format(Instant.ofEpochMilli(entry.timestamp).atZone(zone))
    val device = entry.deviceAddress?.let { if (deviceLabel.isNullOrEmpty()) it else "$deviceLabel $it" } ?: "-"
    return "$time [${entry.category}] ${entry.type} $device ${entry.detail}".trimEnd()
}

/** Default file name for a saved log: open-bt-manager-YYYYMMDDHHMMSS.log. */
fun logFileName(timeMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    "open-bt-manager-${FILE_TIME.format(Instant.ofEpochMilli(timeMs).atZone(zone))}.log"

enum class LogTone { ERROR, SUCCESS, WARN }

/** A word in a log line that gets a color. [start] and [end] are character offsets. */
data class LogToken(val start: Int, val end: Int, val tone: LogTone)

private val WORD = Regex("[A-Za-z]+")

/** Finds the words that get a color. Matching is whole-word and case-insensitive. */
fun classifyLogTokens(line: String): List<LogToken> =
    WORD.findAll(line).mapNotNull { m ->
        toneOf(m.value.lowercase())?.let { LogToken(m.range.first, m.range.last + 1, it) }
    }.toList()

private fun toneOf(word: String): LogTone? = when (word) {
    "error", "fail", "failed" -> LogTone.ERROR
    "success", "connected", "ok" -> LogTone.SUCCESS
    "warn", "warning", "timeout" -> LogTone.WARN
    else -> null
}
