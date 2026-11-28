package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.bluetooth.BluetoothRepository
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.bluetooth.Profile
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.privileged.Capabilities
import com.ionecho.openbtmanager.privileged.PrivilegedBackend
import com.ionecho.openbtmanager.privileged.ProfileId
import kotlinx.coroutines.flow.StateFlow

/**
 * Tier 1/2 classic connect: for each profile the device offers and the backend can drive,
 * sets the connection policy to allowed and calls the profile's connect. Results are logged
 * as the service returns them.
 */
class PrivilegedProfileStrategy(
    private val backend: PrivilegedBackend,
    private val capabilities: StateFlow<Capabilities>,
    private val bluetooth: BluetoothRepository,
    private val log: (String, String, String?) -> Unit,
) : ReconnectStrategy {
    override val name = "privileged_profile"

    /** Profiles of [address] the backend can connect right now. */
    fun capableProfiles(address: String): List<Profile> =
        capableProfiles(bluetooth.bondedDevices.value.firstOrNull { it.address == address }, capabilities.value)

    fun canConnect(device: ManagedDevice): Boolean = capableProfiles(device.address).isNotEmpty()

    override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome {
        val address = device.address
        val profiles = capableProfiles(address)
        if (profiles.isEmpty()) {
            log("priv_connect", "no profile this device offers can be connected at tier ${capabilities.value.tier}", address)
            return Outcome.FAILED
        }
        var anyOk = false
        for (profile in profiles) {
            val id = profile.id()
            val policy = backend.setConnectionPolicy(id, address, ProfileId.POLICY_ALLOWED)
            log("priv_policy", "$profile setConnectionPolicy(ALLOWED): ${policy.text}", address)
            val connect = backend.connectProfile(id, address)
            log("priv_connect", "$profile connect: ${connect.text}", address)
            if (connect.ok && connect.text.endsWith("true")) anyOk = true
        }
        return if (anyOk) Outcome.PENDING else Outcome.FAILED
    }

    override suspend fun disconnect(address: String): Boolean {
        val profiles = capableProfiles(address)
        if (profiles.isEmpty()) return false
        var anyOk = false
        for (profile in profiles) {
            val result = backend.disconnectProfile(profile.id(), address)
            log("priv_disconnect", "$profile disconnect: ${result.text}", address)
            if (result.ok) anyOk = true
        }
        return anyOk
    }
}

/** Profiles [info] offers that [caps] can connect, from its UUIDs or, without UUIDs, its class. */
fun capableProfiles(info: BtDeviceInfo?, caps: Capabilities): List<Profile> =
    profilesOf(info).filter { caps.canConnect(it) }

fun Capabilities.canConnect(profile: Profile): Boolean = when (profile) {
    Profile.HID_HOST -> canConnectHidHost
    Profile.A2DP -> canConnectA2dp
    Profile.HEADSET -> canConnectHeadset
}

/** Classic profiles a device offers. */
fun profilesOf(info: BtDeviceInfo?): List<Profile> {
    if (info == null) return emptyList()
    val shorts = info.uuids.mapNotNull { shortUuid(it) }.toSet()
    if (shorts.isNotEmpty()) {
        return buildList {
            if (UUID_HID in shorts) add(Profile.HID_HOST)
            if (UUID_A2DP_SINK in shorts) add(Profile.A2DP)
            if (UUID_HEADSET in shorts || UUID_HANDSFREE in shorts) add(Profile.HEADSET)
        }
    }
    return when (info.majorDeviceClass) {
        MAJOR_PERIPHERAL -> listOf(Profile.HID_HOST)
        MAJOR_AUDIO_VIDEO -> listOf(Profile.A2DP, Profile.HEADSET)
        else -> emptyList()
    }
}

private fun Profile.id() = when (this) {
    Profile.HID_HOST -> ProfileId.HID_HOST
    Profile.A2DP -> ProfileId.A2DP
    Profile.HEADSET -> ProfileId.HEADSET
}

/** 16-bit value of a Bluetooth base UUID, or null for other UUIDs. */
private fun shortUuid(uuid: String): Int? {
    val u = uuid.lowercase()
    if (u.length != 36 || !u.startsWith("0000") || !u.endsWith(BASE_SUFFIX)) return null
    return u.substring(4, 8).toIntOrNull(16)
}

private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"
private const val UUID_HID = 0x1124
private const val UUID_A2DP_SINK = 0x110B
private const val UUID_HEADSET = 0x1108
private const val UUID_HANDSFREE = 0x111E
private const val MAJOR_PERIPHERAL = 0x0500
private const val MAJOR_AUDIO_VIDEO = 0x0400
