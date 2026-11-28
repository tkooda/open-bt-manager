package com.ionecho.openbtmanager.core.bluetooth

enum class AdapterState { OFF, TURNING_ON, ON, TURNING_OFF, UNAVAILABLE }

enum class DeviceType { CLASSIC, LE, DUAL, UNKNOWN }

enum class AddressType { PUBLIC, RANDOM_STATIC, RANDOM_RESOLVABLE, RANDOM_NON_RESOLVABLE, UNKNOWN }

enum class Profile { HID_HOST, A2DP, HEADSET }

data class BtDeviceInfo(
    val address: String,
    val name: String?,
    val alias: String?,
    val type: DeviceType,
    /** One of BluetoothDevice.BOND_NONE / BOND_BONDING / BOND_BONDED. */
    val bondState: Int,
    /** BluetoothClass.getDeviceClass(), or null when unknown. */
    val deviceClass: Int?,
    /** BluetoothClass.getMajorDeviceClass(), or null when unknown. */
    val majorDeviceClass: Int?,
    val uuids: List<String>,
) {
    val addressType: AddressType get() = addressTypeOf(address, type)
}

sealed interface BtEvent {
    data class AdapterStateChanged(val state: AdapterState) : BtEvent
    data class AclConnected(val address: String) : BtEvent
    data class AclDisconnected(val address: String) : BtEvent
    data class BondStateChanged(val address: String, val state: Int, val previous: Int) : BtEvent

    /** [state] and [previous] are BluetoothProfile.STATE_* values. */
    data class ProfileConnectionChanged(
        val address: String,
        val profile: Profile,
        val state: Int,
        val previous: Int,
    ) : BtEvent

    data class BatteryLevelChanged(val address: String, val percent: Int) : BtEvent
}

/** Applies [event] to a set of connected addresses. Bluetooth turning off drops all links. */
fun connectedAfter(connected: Set<String>, event: BtEvent): Set<String> = when (event) {
    is BtEvent.AclConnected -> connected + event.address
    is BtEvent.AclDisconnected -> connected - event.address
    is BtEvent.AdapterStateChanged -> if (event.state == AdapterState.ON) connected else emptySet()
    else -> connected
}

/**
 * Classifies a MAC address. BR/EDR and dual-mode devices always use a public address.
 * For LE devices the random sub-type is read from the top two bits of the first octet
 * (11 static, 01 resolvable, 00 non-resolvable). The reserved pattern 10 can only be public.
 * Android reports the identity address for bonded devices, so a public LE address whose
 * top bits happen to be 11 is reported as RANDOM_STATIC.
 */
fun addressTypeOf(address: String, type: DeviceType): AddressType {
    if (!ADDRESS_REGEX.matches(address)) return AddressType.UNKNOWN
    if (type == DeviceType.CLASSIC || type == DeviceType.DUAL) return AddressType.PUBLIC
    return when (address.substring(0, 2).toInt(16) shr 6) {
        0b11 -> AddressType.RANDOM_STATIC
        0b01 -> AddressType.RANDOM_RESOLVABLE
        0b00 -> AddressType.RANDOM_NON_RESOLVABLE
        else -> AddressType.PUBLIC
    }
}

private val ADDRESS_REGEX = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")
