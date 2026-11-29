package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class LogFormatTest {
    // 2026-03-04 05:06:07.089 UTC
    private val time = 1772600767089L

    @Test
    fun formatsLineWithAddress() {
        val e = EventEntry(timestamp = time, deviceAddress = "AA:BB:CC:DD:EE:FF", category = "bluetooth", type = "acl_connected", detail = "ACL connected")
        assertEquals(
            "2026-03-04 05:06:07.089 [bluetooth] acl_connected AA:BB:CC:DD:EE:FF ACL connected",
            formatLogLine(e, ZoneOffset.UTC),
        )
    }

    @Test
    fun showsDeviceLabelBeforeAddress() {
        val e = EventEntry(timestamp = time, deviceAddress = "AA:BB:CC:DD:EE:FF", category = "bluetooth", type = "acl_connected", detail = "ok")
        assertEquals(
            "2026-03-04 05:06:07.089 [bluetooth] acl_connected Mine (Pad) AA:BB:CC:DD:EE:FF ok",
            formatLogLine(e, ZoneOffset.UTC, "Mine (Pad)"),
        )
        assertEquals(
            "2026-03-04 05:06:07.089 [bluetooth] acl_connected AA:BB:CC:DD:EE:FF ok",
            formatLogLine(e, ZoneOffset.UTC, null),
        )
    }

    @Test
    fun formatsLineWithoutAddressOrDetail() {
        val e = EventEntry(timestamp = time, category = "ui", type = "start", detail = "")
        assertEquals("2026-03-04 05:06:07.089 [ui] start -", formatLogLine(e, ZoneOffset.UTC))
    }

    @Test
    fun buildsFileName() {
        assertEquals("open-bt-manager-20260304050607.log", logFileName(time, ZoneOffset.UTC))
    }

    @Test
    fun classifiesWholeWords() {
        val line = "connect failed: Timeout, then OK; acl_connected disconnected errors"
        val tokens = classifyLogTokens(line)
        assertEquals(
            listOf("failed" to LogTone.ERROR, "Timeout" to LogTone.WARN, "OK" to LogTone.SUCCESS, "connected" to LogTone.SUCCESS),
            tokens.map { line.substring(it.start, it.end) to it.tone },
        )
    }
}
