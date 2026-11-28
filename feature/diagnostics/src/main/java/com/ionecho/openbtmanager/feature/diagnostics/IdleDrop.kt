package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventEntry

/**
 * Finds a device that drops its link after about the same connected time. Pairs each ACL
 * connect with the next ACL disconnect in [events] (one device's history). Sessions the user
 * ended, and sessions shorter than [MIN_SESSION_MS], are ignored. Of the last [RECENT]
 * sessions, returns the median duration in ms of the largest group of at least [MIN_DROPS]
 * durations within +-[TOLERANCE] of one of them, or null.
 */
fun idleDropMs(events: List<EventEntry>): Long? {
    val durations = mutableListOf<Long>()
    var connectedAt: Long? = null
    var userEnded = false
    for (e in events.sortedWith(compareBy({ it.timestamp }, { it.id }))) {
        when {
            e.category == BtEventCollector.CATEGORY && e.type == ACL_CONNECTED -> {
                connectedAt = e.timestamp
                userEnded = false
            }
            e.type in USER_DISCONNECT_TYPES -> userEnded = true
            e.category == BtEventCollector.CATEGORY && e.type == ACL_DISCONNECTED -> {
                val start = connectedAt
                if (start != null && !userEnded) {
                    val d = e.timestamp - start
                    if (d >= MIN_SESSION_MS) durations += d
                }
                connectedAt = null
                userEnded = false
            }
        }
    }
    val recent = durations.takeLast(RECENT)
    val best = recent
        .map { center -> recent.filter { it >= center * (1 - TOLERANCE) && it <= center * (1 + TOLERANCE) } }
        .maxByOrNull { it.size }
        ?: return null
    if (best.size < MIN_DROPS) return null
    return best.sorted()[best.size / 2]
}

internal const val ACL_CONNECTED = "acl_connected"
internal const val ACL_DISCONNECTED = "acl_disconnected"

/** Event types written when the user disconnects a device. */
internal val USER_DISCONNECT_TYPES = setOf("user_disconnect", "manual_disconnect")

private const val MIN_DROPS = 3
private const val RECENT = 10
private const val TOLERANCE = 0.2
private const val MIN_SESSION_MS = 10_000L
