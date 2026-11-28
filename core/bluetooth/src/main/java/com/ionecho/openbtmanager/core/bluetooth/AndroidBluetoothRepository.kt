package com.ionecho.openbtmanager.core.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

class AndroidBluetoothRepository(
    context: Context,
    scope: CoroutineScope,
) : BluetoothRepository {
    private val context = context.applicationContext
    private val manager: BluetoothManager? = this.context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // Exported: these protected broadcasts are sent by the Bluetooth app (uid 1002), which a non-exported receiver would never hear.
    @SuppressLint("InlinedApi")
    override val events: SharedFlow<BtEvent> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                parse(intent)?.let { trySend(it) }
            }
        }
        val filter = IntentFilter().apply { ACTIONS.forEach(::addAction) }
        this@AndroidBluetoothRepository.context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        awaitClose { this@AndroidBluetoothRepository.context.unregisterReceiver(receiver) }
    }.shareIn(scope, SharingStarted.Eagerly)

    override val adapterState: StateFlow<AdapterState> =
        merge(events.filter { it is BtEvent.AdapterStateChanged }, refreshes)
            .map { readAdapterState() }
            .stateIn(scope, SharingStarted.Eagerly, readAdapterState())

    override val bondedDevices: StateFlow<List<BtDeviceInfo>> =
        merge(
            events.filter {
                it is BtEvent.AdapterStateChanged || it is BtEvent.BondStateChanged ||
                    it is BtEvent.AclConnected || it is BtEvent.AclDisconnected
            },
            refreshes,
        )
            .map { readBonded() }
            .stateIn(scope, SharingStarted.Eagerly, readBonded())

    // Devices connected on public profiles (A2DP, headset), read from profile proxies.
    private val profileConnected = MutableSharedFlow<Set<String>>(replay = 4, extraBufferCapacity = 4)

    override val connectedAddresses: StateFlow<Set<String>> =
        merge(
            events.map { e -> { set: Set<String> -> connectedAfter(set, e) } },
            refreshes.map { { set: Set<String> -> set + readGattConnected() } },
            profileConnected.map { seed -> { set: Set<String> -> set + seed } },
        )
            .scan(readGattConnected()) { set, apply -> apply(set) }
            .stateIn(scope, SharingStarted.Eagerly, readGattConnected())

    init {
        readProfileConnected()
    }

    override fun hasConnectPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun refresh() {
        refreshes.tryEmit(Unit)
        readProfileConnected()
    }

    private fun readAdapterState(): AdapterState =
        adapter?.let { adapterStateOf(it.state) } ?: AdapterState.UNAVAILABLE

    @SuppressLint("MissingPermission")
    private fun readBonded(): List<BtDeviceInfo> {
        if (adapter == null || !hasConnectPermission()) return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().map { it.toInfo() }.sortedBy { it.address }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    private fun readGattConnected(): Set<String> {
        if (manager == null || !hasConnectPermission()) return emptySet()
        return try {
            manager.getConnectedDevices(BluetoothProfile.GATT).map { it.address }.toSet()
        } catch (_: SecurityException) {
            emptySet()
        }
    }

    /** Seeds classic links from the A2DP and headset proxies. The HID host proxy is not public. */
    @SuppressLint("MissingPermission")
    private fun readProfileConnected() {
        if (adapter == null || !hasConnectPermission()) return
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    val connected = try {
                        proxy.connectedDevices.map { it.address }.toSet()
                    } catch (_: SecurityException) {
                        emptySet()
                    }
                    adapter.closeProfileProxy(p, proxy)
                    profileConnected.tryEmit(connected)
                }

                override fun onServiceDisconnected(p: Int) = Unit
            }
            adapter.getProfileProxy(context, listener, profile)
        }
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toInfo(): BtDeviceInfo {
        val btClass = bluetoothClass
        return BtDeviceInfo(
            address = address,
            name = name,
            alias = alias,
            type = when (type) {
                BluetoothDevice.DEVICE_TYPE_CLASSIC -> DeviceType.CLASSIC
                BluetoothDevice.DEVICE_TYPE_LE -> DeviceType.LE
                BluetoothDevice.DEVICE_TYPE_DUAL -> DeviceType.DUAL
                else -> DeviceType.UNKNOWN
            },
            bondState = bondState,
            deviceClass = btClass?.deviceClass,
            majorDeviceClass = btClass?.majorDeviceClass,
            uuids = uuids.orEmpty().map { it.toString() },
        )
    }

    private fun parse(intent: Intent): BtEvent? {
        if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            return BtEvent.AdapterStateChanged(adapterStateOf(state))
        }
        val address = intent.device()?.address ?: return null
        return when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> BtEvent.AclConnected(address)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> BtEvent.AclDisconnected(address)
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> BtEvent.BondStateChanged(
                address,
                intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR),
                intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR),
            )
            ACTION_HID_HOST_CONNECTION -> profileEvent(intent, address, Profile.HID_HOST)
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> profileEvent(intent, address, Profile.A2DP)
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> profileEvent(intent, address, Profile.HEADSET)
            ACTION_BATTERY_LEVEL_CHANGED -> intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                .takeIf { it in 0..100 }
                ?.let { BtEvent.BatteryLevelChanged(address, it) }
            else -> null
        }
    }

    private fun profileEvent(intent: Intent, address: String, profile: Profile) =
        BtEvent.ProfileConnectionChanged(
            address,
            profile,
            intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1),
            intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1),
        )

    private fun Intent.device(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private companion object {
        const val ACTION_HID_HOST_CONNECTION = "android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED"
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

        val ACTIONS = listOf(
            BluetoothAdapter.ACTION_STATE_CHANGED,
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED,
            BluetoothDevice.ACTION_BOND_STATE_CHANGED,
            ACTION_HID_HOST_CONNECTION,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            ACTION_BATTERY_LEVEL_CHANGED,
        )

        fun adapterStateOf(state: Int) = when (state) {
            BluetoothAdapter.STATE_ON -> AdapterState.ON
            BluetoothAdapter.STATE_TURNING_ON -> AdapterState.TURNING_ON
            BluetoothAdapter.STATE_TURNING_OFF -> AdapterState.TURNING_OFF
            else -> AdapterState.OFF
        }
    }
}
