package com.ionecho.openbtmanager

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import android.os.Build
import android.service.quicksettings.TileService
import com.ionecho.openbtmanager.core.bluetooth.AndroidBluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.data.AppDatabase
import com.ionecho.openbtmanager.core.data.GlobalSettings
import com.ionecho.openbtmanager.core.data.SettingsRepository
import com.ionecho.openbtmanager.battery.LowestBatteryTileService
import com.ionecho.openbtmanager.feature.battery.BatteryMonitor
import com.ionecho.openbtmanager.feature.battery.BatteryNotifier
import com.ionecho.openbtmanager.feature.diagnostics.BtEventCollector
import com.ionecho.openbtmanager.feature.diagnostics.EventLogger
import com.ionecho.openbtmanager.feature.reconnect.CompanionPresence
import com.ionecho.openbtmanager.feature.reconnect.GattStrategy
import com.ionecho.openbtmanager.feature.reconnect.InputDeviceWatcher
import com.ionecho.openbtmanager.feature.reconnect.KeepAliveController
import com.ionecho.openbtmanager.feature.reconnect.NotifyStrategy
import com.ionecho.openbtmanager.feature.reconnect.PrivilegedProfileStrategy
import com.ionecho.openbtmanager.feature.reconnect.ReconnectEngine
import com.ionecho.openbtmanager.feature.reconnect.ReconnectNotifier
import com.ionecho.openbtmanager.feature.reconnect.ScanFallback
import com.ionecho.openbtmanager.feature.reconnect.StrategyChooser
import com.ionecho.openbtmanager.feature.reconnect.Trigger
import com.ionecho.openbtmanager.feature.remap.InputGrabber
import com.ionecho.openbtmanager.feature.remap.Remapper
import com.ionecho.openbtmanager.privileged.CapabilityRegistry
import com.ionecho.openbtmanager.privileged.PrivilegedBackend
import com.ionecho.openbtmanager.privileged.ShizukuBackend
import com.ionecho.openbtmanager.reconnect.ReconnectCoordinator
import com.ionecho.openbtmanager.reconnect.ScanResultReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** Process-wide dependencies. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Filter box text by screen key; kept while the app process lives. */
    val filterTexts = mutableStateMapOf<String, String>()
    val database: AppDatabase = AppDatabase.build(context)
    val settings = SettingsRepository(context)
    val settingsState = settings.settings.stateIn(appScope, SharingStarted.Eagerly, GlobalSettings())
    val bluetooth: BluetoothRepository = AndroidBluetoothRepository(context, appScope)
    val eventLogger = EventLogger(database.eventDao(), appScope)
    val btEventCollector = BtEventCollector(bluetooth, eventLogger)

    /** Log line in the reconnect category: type, detail, address. */
    val reconnectLog: (String, String, String?) -> Unit = { type, detail, address ->
        eventLogger.log(RECONNECT_CATEGORY, type, detail, address)
    }
    /** Log line in the privileged category, tagged with the current tier: type, detail. */
    val privilegedLog: (String, String) -> Unit = { type, detail ->
        eventLogger.log(PRIVILEGED_CATEGORY, type, detail, null, capabilities.capabilities.value.tier)
    }
    val privileged: PrivilegedBackend = ShizukuBackend(context, privilegedLog)
    val capabilities: CapabilityRegistry = CapabilityRegistry(
        privileged, database.capabilityProbeDao(), Build.FINGERPRINT, appScope, privilegedLog,
        grabProbePath = { inputGrabber.probePath() },
    )
    val batteryLog: (String, String, String?) -> Unit = { type, detail, address ->
        eventLogger.log(BatteryMonitor.CATEGORY, type, detail, address)
    }
    val batteryNotifier = BatteryNotifier(context, { settingsState.value.notificationsEnabled }, batteryLog)
    val battery = BatteryMonitor(
        context = context,
        bluetooth = bluetooth,
        devices = database.managedDeviceDao(),
        samples = database.batterySampleDao(),
        notifier = batteryNotifier,
        scope = appScope,
        log = batteryLog,
        onSample = { TileService.requestListeningState(context, ComponentName(context, LowestBatteryTileService::class.java)) },
        systemLevel = { address ->
            if (!capabilities.capabilities.value.canReadSystemBattery) {
                null
            } else {
                val result = privileged.getBatteryLevel(address)
                batteryLog("battery_read", "stack cached level on profile connect: ${result.text}", address)
                result.intValue?.takeIf { it in 0..100 }
            }
        },
    )
    val gatt = GattStrategy(context, reconnectLog, battery::onGattValue)
    val privilegedProfile = PrivilegedProfileStrategy(privileged, capabilities.capabilities, bluetooth, reconnectLog)
    val notifier = ReconnectNotifier(context, { settingsState.value.notificationsEnabled }, reconnectLog)
    val reconnect = ReconnectEngine(
        bluetooth = bluetooth,
        devices = database.managedDeviceDao(),
        chooser = StrategyChooser(
            gatt = gatt,
            notify = NotifyStrategy(context, notifier, reconnectLog),
            privileged = privilegedProfile,
            canPrivileged = privilegedProfile::canConnect,
        ),
        scope = appScope,
        log = reconnectLog,
        onGiveUp = { notifier.failure(it) },
        onConnected = notifier::cancelReconnect,
    )
    val keepAlive = KeepAliveController(
        devices = database.managedDeviceDao().observeAll(),
        connected = bluetooth.connectedAddresses,
        scope = appScope,
        log = reconnectLog,
        hold = gatt::hold,
        unhold = gatt::unhold,
    )
    val presence = CompanionPresence(context, reconnectLog)
    val scanFallback = ScanFallback(context, ScanResultReceiver::class.java, reconnectLog, onHit = {
        reconnect.trigger(Trigger.PRESENCE_APPEARED, it)
    })
    val inputWatcher = InputDeviceWatcher(context, database.managedDeviceDao(), bluetooth, reconnect, appScope, reconnectLog)
    val coordinator = ReconnectCoordinator(context, this)

    /** Log line in the remap category: type, detail, address. */
    val remapLog: (String, String, String?) -> Unit = { type, detail, address ->
        eventLogger.log(REMAP_CATEGORY, type, detail, address, capabilities.capabilities.value.tier)
    }
    val remapper = Remapper(database.remapBindingDao().observeAll(), database.managedDeviceDao().observeAll(), appScope, remapLog)
    val inputGrabber: InputGrabber = InputGrabber(
        backend = privileged,
        capabilities = capabilities.capabilities,
        devices = database.managedDeviceDao().observeAll(),
        bindings = database.remapBindingDao().observeAll(),
        connected = bluetooth.connectedAddresses,
        remapper = remapper,
        scope = appScope,
        log = remapLog,
    )

    companion object {
        const val RECONNECT_CATEGORY = "reconnect"
        const val PRIVILEGED_CATEGORY = "privileged"
        const val REMAP_CATEGORY = "remap"
    }
}
