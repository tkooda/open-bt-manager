package com.ionecho.openbtmanager.feature.reconnect

import java.util.concurrent.ConcurrentHashMap

/** When the user last disconnected each device by hand. In memory only; lost on process death. */
class ManualDisconnects(private val clock: () -> Long = System::currentTimeMillis) {
    private val times = ConcurrentHashMap<String, Long>()

    fun record(address: String) {
        times[address] = clock()
    }

    /** Epoch millis of the last manual disconnect of [address], or null. */
    fun lastAt(address: String): Long? = times[address]
}
