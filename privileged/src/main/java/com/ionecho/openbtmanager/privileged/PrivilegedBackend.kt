package com.ionecho.openbtmanager.privileged

import java.io.OutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface BackendState {
    data object NotInstalled : BackendState
    data object NotRunning : BackendState
    data object NoPermission : BackendState

    /** The privileged service is bound and runs as [uid] (0 root, 2000 shell). */
    data class Ready(val uid: Int) : BackendState
}

/** Receives the events of one grabbed input node, on a binder thread. */
interface InputListener {
    /** Raw events, four longs each: time in microseconds (uptime clock), type, code, value. */
    fun onEvents(events: LongArray)

    /** The grab ended on the service side, e.g. the device went away. */
    fun onClosed(reason: String)
}

/** Privileged calls. Every call returns the service's result line, or an error when not ready. */
interface PrivilegedBackend {
    val state: StateFlow<BackendState>

    /** Starts following the backend. Safe to call with nothing installed. */
    fun start()

    /** Re-reads the backend state, e.g. when a screen resumes. */
    fun refresh()

    /** Asks the user for permission to use the backend. */
    fun requestPermission()

    suspend fun connectProfile(profile: Int, address: String): PrivResult
    suspend fun disconnectProfile(profile: Int, address: String): PrivResult
    suspend fun setConnectionPolicy(profile: Int, address: String, policy: Int): PrivResult
    suspend fun getBatteryLevel(address: String): PrivResult
    suspend fun injectKey(keyCode: Int, action: Int, metaState: Int): PrivResult

    /** Copies the Bluetooth dump into [out]. */
    suspend fun dumpBluetooth(out: OutputStream): PrivResult
    suspend fun probe(capability: Capability): PrivResult

    /** Input nodes the service can open (root only). */
    suspend fun listInputDevices(): Result<List<InputNode>>

    /** Takes an exclusive grab on the input node at [path] and sends its events to [listener]. */
    suspend fun grabInput(path: String, listener: InputListener): PrivResult
    suspend fun releaseInput(path: String): PrivResult

    /** Grabs and releases [path] at once. */
    suspend fun probeGrab(path: String): PrivResult
}

/** Backend with nothing behind it: every call fails. */
class NoopBackend(initial: BackendState = BackendState.NotInstalled) : PrivilegedBackend {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<BackendState> = _state.asStateFlow()

    override fun start() = Unit
    override fun refresh() = Unit
    override fun requestPermission() = Unit

    private fun none() = PrivResult.error("no privileged backend")

    override suspend fun connectProfile(profile: Int, address: String) = none()
    override suspend fun disconnectProfile(profile: Int, address: String) = none()
    override suspend fun setConnectionPolicy(profile: Int, address: String, policy: Int) = none()
    override suspend fun getBatteryLevel(address: String) = none()
    override suspend fun injectKey(keyCode: Int, action: Int, metaState: Int) = none()
    override suspend fun dumpBluetooth(out: OutputStream) = none()
    override suspend fun probe(capability: Capability) = none()
    override suspend fun listInputDevices(): Result<List<InputNode>> = Result.failure(IllegalStateException("no privileged backend"))
    override suspend fun grabInput(path: String, listener: InputListener) = none()
    override suspend fun releaseInput(path: String) = none()
    override suspend fun probeGrab(path: String) = none()
}
