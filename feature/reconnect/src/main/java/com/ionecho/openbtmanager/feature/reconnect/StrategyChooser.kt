package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport

/** [strategy] is null when nothing should be done for this trigger. */
data class Choice(val strategy: ReconnectStrategy?, val reason: String)

/**
 * Picks the strategy for one reconnect run. Tier 0: LE and dual devices use [gatt] in Auto
 * mode or on a user connect; everything else uses [notify], which only acts on presence and
 * user connect (other triggers do not mean the device is nearby). Classic devices use
 * [privileged] first, on a user connect or in Auto mode, when [canPrivileged] says a profile
 * of the device can be connected, and also after an ACL drop when keep-alive is on.
 */
class StrategyChooser(
    private val gatt: ReconnectStrategy,
    private val notify: ReconnectStrategy,
    private val privileged: ReconnectStrategy? = null,
    private val canPrivileged: (ManagedDevice) -> Boolean = { false },
) {
    val all: List<ReconnectStrategy> get() = listOfNotNull(privileged, gatt, notify)

    fun choose(device: ManagedDevice, trigger: Trigger, interactive: Boolean): Choice {
        val le = device.transport != Transport.CLASSIC
        val keepAlive = keepAliveReconnects(device, trigger)
        val wanted = trigger == Trigger.USER_CONNECT || device.reconnectMode == ReconnectMode.AUTO || keepAlive
        val why = when {
            trigger == Trigger.USER_CONNECT -> "user connect"
            device.reconnectMode == ReconnectMode.AUTO -> "AUTO mode"
            else -> "keep-alive"
        }
        return when {
            privileged != null && !le && wanted && canPrivileged(device) ->
                Choice(privileged, "classic device, $why: privileged profile connect")
            le && trigger == Trigger.USER_CONNECT ->
                Choice(gatt, "${device.transport} device, user connect: GATT autoConnect over LE")
            le && device.reconnectMode == ReconnectMode.AUTO ->
                Choice(gatt, "${device.transport} device in AUTO mode: GATT autoConnect over LE (Tier 0)")
            trigger == Trigger.USER_CONNECT && interactive ->
                Choice(notify, "classic device, user connect at Tier 0: open system Bluetooth settings")
            !le && trigger == Trigger.ACL_DISCONNECTED && device.reconnectMode == ReconnectMode.NOTIFY ->
                Choice(notify, "classic device in NOTIFY mode dropped: tap-to-connect notification")
            trigger != Trigger.PRESENCE_APPEARED && trigger != Trigger.USER_CONNECT ->
                Choice(null, "${device.transport} device in ${device.reconnectMode} mode at Tier 0: waiting for presence")
            le ->
                Choice(notify, "${device.transport} device in ${device.reconnectMode} mode: tap-to-connect notification")
            device.reconnectMode == ReconnectMode.AUTO ->
                Choice(notify, "classic AUTO needs Shizuku; Tier 0 falls back to a tap-to-connect notification")
            else ->
                Choice(notify, "classic device at Tier 0: tap-to-connect notification")
        }
    }
}
