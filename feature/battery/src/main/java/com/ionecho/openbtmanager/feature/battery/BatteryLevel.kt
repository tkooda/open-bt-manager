package com.ionecho.openbtmanager.feature.battery

/**
 * Parses a Battery Level (0x2A19) value: one unsigned byte, 0 to 100 percent.
 * Returns null for an empty value or a byte above 100.
 */
fun parseBatteryLevel(value: ByteArray?): Int? {
    val first = value?.firstOrNull() ?: return null
    val percent = first.toInt() and 0xFF
    return if (percent <= 100) percent else null
}
