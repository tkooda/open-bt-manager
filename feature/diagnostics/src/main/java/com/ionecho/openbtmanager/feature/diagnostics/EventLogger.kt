package com.ionecho.openbtmanager.feature.diagnostics

import com.ionecho.openbtmanager.core.data.EventDao
import com.ionecho.openbtmanager.core.data.EventEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Writes entries to the event log. [log] returns at once; [logNow] waits for the write. */
class EventLogger(
    private val dao: EventDao,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun log(category: String, type: String, detail: String = "", address: String? = null, tier: Int = 0) {
        val entry = entry(category, type, detail, address, tier)
        scope.launch { dao.insert(entry) }
    }

    suspend fun logNow(category: String, type: String, detail: String = "", address: String? = null, tier: Int = 0) {
        dao.insert(entry(category, type, detail, address, tier))
    }

    private fun entry(category: String, type: String, detail: String, address: String?, tier: Int) =
        EventEntry(
            timestamp = clock(),
            deviceAddress = address,
            category = category,
            type = type,
            detail = detail,
            tier = tier,
        )
}
