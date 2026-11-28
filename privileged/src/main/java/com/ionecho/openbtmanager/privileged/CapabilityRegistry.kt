package com.ionecho.openbtmanager.privileged

import com.ionecho.openbtmanager.core.data.CapabilityProbe
import com.ionecho.openbtmanager.core.data.CapabilityProbeDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Which privileged calls work here. Results are stored per build [fingerprint]; rows from
 * another build are ignored and dropped on the next probe run. Each capability is probed
 * once per run; a run happens when the backend becomes ready (binder appears) and on
 * [reprobe]. Until a run finishes the stored results for this build apply.
 */
class CapabilityRegistry(
    private val backend: PrivilegedBackend,
    private val dao: CapabilityProbeDao,
    private val fingerprint: String,
    private val scope: CoroutineScope,
    /** Writes one log line: type, detail. */
    private val log: (String, String) -> Unit,
    /** Input node of a connected managed device, for a real grab probe; null when none. */
    private val grabProbePath: suspend () -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _capabilities = MutableStateFlow(Capabilities())
    val capabilities: StateFlow<Capabilities> = _capabilities.asStateFlow()
    private val mutex = Mutex()

    fun start(): Job = scope.launch {
        val cached = dao.getFor(fingerprint).mapNotNull { row -> Capability.ofKey(row.capability)?.let { it to row.result } }.toMap()
        log("probe_cache", if (cached.isEmpty()) "no stored probes for this build" else "loaded ${cached.size} stored probe(s) for this build")
        _capabilities.update { it.copy(results = it.results + cached) }
        var lastUid: Int? = null
        backend.state.collect { state ->
            val uid = (state as? BackendState.Ready)?.uid
            _capabilities.update { it.copy(uid = uid) }
            if (uid != null && uid != lastUid) {
                log("probe_trigger", "backend ready as uid $uid")
                probeAll()
            }
            lastUid = uid
        }
    }

    /** User asked to probe again. */
    fun reprobe(): Job = scope.launch {
        log("probe_trigger", "user re-probe")
        probeAll()
    }

    private suspend fun probeAll() = mutex.withLock {
        if (backend.state.value !is BackendState.Ready) {
            log("probe", "skipped: backend ${backend.state.value}")
            return@withLock
        }
        dao.clear()
        val results = HashMap<Capability, Boolean>()
        for (capability in Capability.entries) {
            var result = backend.probe(capability)
            if (capability == Capability.GRAB_INPUT && result.ok) {
                // Grab only a managed device, and only one that is connected right now.
                grabProbePath()?.let { result = backend.probeGrab(it) }
            }
            results[capability] = result.ok
            dao.upsert(CapabilityProbe(capability.key, fingerprint, result.ok, clock()))
            log("probe", "${capability.key}: ${result.text}")
        }
        _capabilities.update { it.copy(results = results) }
        val caps = _capabilities.value
        log("probe_done", "tier ${caps.tier}: " + Capability.entries.joinToString { "${it.key}=${caps.can(it)}" })
    }
}
