package com.ionecho.openbtmanager.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * Backend through Shizuku: binds [PrivilegedService] as a Shizuku user service once Shizuku
 * runs and the app holds its permission. Every Shizuku call is guarded, so nothing breaks
 * when Shizuku is missing or stops.
 */
class ShizukuBackend(
    context: Context,
    /** Writes one log line: type, detail. */
    private val log: (String, String) -> Unit,
) : PrivilegedBackend {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow<BackendState>(BackendState.NotInstalled)
    override val state: StateFlow<BackendState> = _state.asStateFlow()
    private val service = MutableStateFlow<IPrivilegedService?>(null)
    private var binding = false

    private val args by lazy {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        } catch (_: PackageManager.NameNotFoundException) {
            1
        }
        Shizuku.UserServiceArgs(ComponentName(context.packageName, PrivilegedService::class.java.name))
            .daemon(false)
            .processNameSuffix("privileged")
            .debuggable(debuggable)
            .version(version)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            if (binder == null || !binder.pingBinder()) {
                log("service_bind", "user service connected with a dead binder")
                return
            }
            service.value = IPrivilegedService.Stub.asInterface(binder)
            val uid = guard(-1) { Shizuku.getUid() }
            log("service_bind", "user service connected, Shizuku uid $uid")
            update()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binding = false
            service.value = null
            log("service_bind", "user service disconnected")
            update()
        }
    }

    override fun start() {
        guard(Unit) {
            Shizuku.addBinderReceivedListenerSticky {
                log("shizuku_binder", "binder received, Shizuku version ${guard(-1) { Shizuku.getVersion() }}")
                update()
            }
            Shizuku.addBinderDeadListener {
                log("shizuku_binder", "binder died")
                service.value = null
                binding = false
                update()
            }
            Shizuku.addRequestPermissionResultListener { _, result ->
                log("shizuku_permission", if (result == PackageManager.PERMISSION_GRANTED) "granted" else "denied")
                update()
            }
        }
        update()
    }

    override fun refresh() = update()

    override fun requestPermission() {
        val text = guard("error: Shizuku not running") {
            when {
                !Shizuku.pingBinder() -> "error: Shizuku not running"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "already granted"
                Shizuku.shouldShowRequestPermissionRationale() -> "error: denied with \"do not ask again\"; allow the app in the Shizuku app"
                else -> {
                    Shizuku.requestPermission(PERMISSION_REQUEST)
                    "asked"
                }
            }
        }
        log("shizuku_permission", "request: $text")
    }

    /** Works out the state and binds the service when it is missing. */
    private fun update() {
        main.post {
            val next = compute()
            if (next != _state.value) {
                log("state", "${_state.value} -> $next")
                _state.value = next
            }
        }
    }

    private fun compute(): BackendState {
        val running = guard(false) { Shizuku.pingBinder() }
        if (!running) {
            service.value = null
            return if (installed()) BackendState.NotRunning else BackendState.NotInstalled
        }
        val granted = guard(false) { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
        if (!granted) return BackendState.NoPermission
        val bound = service.value
        if (bound != null && bound.asBinder().pingBinder()) {
            return BackendState.Ready(guard(-1) { Shizuku.getUid() })
        }
        if (!binding) {
            binding = true
            val text = guard("error") {
                Shizuku.bindUserService(args, connection)
                "ok"
            }
            log("service_bind", "bindUserService: $text")
            if (text != "ok") binding = false
        }
        // Permission is granted; Ready follows when the service connects.
        return BackendState.NoPermission
    }

    private fun installed(): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private suspend fun <T> withService(what: String, block: (IPrivilegedService) -> T): Result<T> {
        if (_state.value is BackendState.NotInstalled || _state.value is BackendState.NotRunning) {
            return Result.failure(IllegalStateException("$what: Shizuku ${_state.value}"))
        }
        val s = withTimeoutOrNull(BIND_TIMEOUT_MS) { service.filterNotNull().first() }
            ?: return Result.failure(IllegalStateException("$what: privileged service not bound"))
        return withContext(Dispatchers.IO) {
            try {
                Result.success(block(s))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private suspend fun callText(what: String, block: (IPrivilegedService) -> String?): PrivResult =
        withService(what, block).fold(
            onSuccess = { PrivResult.of(it) },
            onFailure = { PrivResult.error("${it.javaClass.simpleName}: ${it.message}") },
        )

    override suspend fun connectProfile(profile: Int, address: String) =
        callText("connectProfile") { it.connectProfile(profile, address) }

    override suspend fun disconnectProfile(profile: Int, address: String) =
        callText("disconnectProfile") { it.disconnectProfile(profile, address) }

    override suspend fun setConnectionPolicy(profile: Int, address: String, policy: Int) =
        callText("setConnectionPolicy") { it.setConnectionPolicy(profile, address, policy) }

    override suspend fun getBatteryLevel(address: String) =
        callText("getBatteryLevel") { it.getBatteryLevel(address) }

    override suspend fun injectKey(keyCode: Int, action: Int, metaState: Int) =
        callText("injectKey") { it.injectKey(keyCode, action, metaState) }

    override suspend fun probe(capability: Capability) =
        callText("probe") { it.probe(capability.key) }

    override suspend fun listInputDevices(): Result<List<InputNode>> =
        withService("listInputDevices") { it.listInputDevices()?.toList().orEmpty() }

    override suspend fun grabInput(path: String, listener: InputListener): PrivResult {
        val callback = object : IInputCallback.Stub() {
            override fun onEvents(events: LongArray?) {
                if (events != null) listener.onEvents(events)
            }

            override fun onClosed(reason: String?) = listener.onClosed(reason.orEmpty())
        }
        return callText("grabInput") { it.grabInput(path, callback) }
    }

    override suspend fun releaseInput(path: String) =
        callText("releaseInput") { it.releaseInput(path) }

    override suspend fun probeGrab(path: String) =
        callText("probeGrab") { it.probeGrab(path) }

    override suspend fun dumpBluetooth(out: OutputStream): PrivResult =
        withService("dumpBluetooth") { s ->
            val pfd = s.dumpBluetooth() ?: error("null pipe")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.copyTo(out) }
        }.fold(
            onSuccess = { PrivResult(true, "ok: $it bytes") },
            onFailure = { PrivResult.error("${it.javaClass.simpleName}: ${it.message}") },
        )

    private inline fun <T> guard(fallback: T, block: () -> T): T = try {
        block()
    } catch (_: Throwable) {
        // Shizuku throws when its binder is missing or dead.
        fallback
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val PERMISSION_REQUEST = 1
        private const val BIND_TIMEOUT_MS = 5_000L
    }
}
