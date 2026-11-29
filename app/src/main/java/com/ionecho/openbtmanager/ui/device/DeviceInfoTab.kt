package com.ionecho.openbtmanager.ui.device

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.Transport
import com.ionecho.openbtmanager.feature.diagnostics.HINT_CATEGORY
import com.ionecho.openbtmanager.feature.diagnostics.Hint
import com.ionecho.openbtmanager.feature.diagnostics.HintInput
import com.ionecho.openbtmanager.feature.diagnostics.hints
import com.ionecho.openbtmanager.ui.copyToClipboard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

@Composable
fun DeviceInfoTab(
    container: AppContainer,
    address: String,
    info: BtDeviceInfo?,
    managed: ManagedDevice?,
    connected: Boolean,
    transport: Transport,
    canPrivilegedConnect: Boolean,
) {
    val dao = container.database.batterySampleDao()
    val samplesFlow = remember(address) { dao.observeForDevice(address) }
    val samples by samplesFlow.collectAsState(emptyList())
    val latest = samples.lastOrNull()
    val gattServices by container.gatt.services.collectAsState()
    val yes = stringResource(R.string.yes)
    val no = stringResource(R.string.no)
    fun Boolean.text() = if (this) yes else no
    val eventsFlow = remember(address) { container.database.eventDao().observeForDevice(address) }
    val events by eventsFlow.collectAsState(emptyList())
    val bindingsFlow = remember(address) { container.database.remapBindingDao().observeForDevice(address) }
    val bindings by bindingsFlow.collectAsState(emptyList())
    val caps by container.capabilities.capabilities.collectAsState()
    val accessibility by container.remapper.serviceRunning.collectAsState()
    val shown = hints(
        HintInput(
            managed, transport, info?.uuids.orEmpty(), canPrivilegedConnect, caps.canGrabInput,
            accessibility, bindings, events, System.currentTimeMillis(),
        ),
    )
    LogNewHints(container, address, shown, events.filter { it.category == HINT_CATEGORY }.map { it.type }.toSet())

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        shown.forEach { HintCard(it) }
        Field(R.string.field_address, address)
        Field(R.string.field_connected, connected.text())
        if (latest != null) {
            Field(R.string.field_battery, stringResource(R.string.battery_pct, latest.percent))
            Field(R.string.field_battery_time, TIME.format(Instant.ofEpochMilli(latest.timestamp).atZone(ZoneId.systemDefault())))
            Field(R.string.field_battery_source, latest.source)
        }
        if (info != null) {
            info.name?.let { Field(R.string.field_name, it) }
            info.alias?.let { Field(R.string.field_alias, it) }
            Field(R.string.field_device_type, info.type.name)
            Field(R.string.field_address_type, info.addressType.name)
            Field(R.string.field_bond_state, bondStateName(info.bondState))
            info.deviceClass?.let { Field(R.string.field_class, "0x%04X".format(it)) }
            info.majorDeviceClass?.let { Field(R.string.field_major_class, "0x%04X".format(it)) }
            if (info.uuids.isNotEmpty()) Field(R.string.field_uuids, info.uuids.joinToString("\n"))
        }
        gattServices[address]?.takeIf { it.isNotEmpty() }?.let { Field(R.string.field_gatt_services, it.joinToString("\n")) }
        if (managed != null) {
            Field(R.string.field_managed, managed.managed.text())
            Field(R.string.field_display_name, managed.displayName)
            Field(R.string.field_transport, managed.transport.name)
            Field(R.string.field_reconnect_mode, managed.reconnectMode.name)
            Field(R.string.field_keep_alive, if (managed.keepAlive == 0) stringResource(R.string.mode_off) else stringResource(R.string.keep_alive_every, managed.keepAlive))
            Field(
                R.string.field_battery_alert,
                if (managed.batteryAlertPct == 0) stringResource(R.string.mode_off) else stringResource(R.string.battery_pct, managed.batteryAlertPct),
            )
            managed.cdmAssociationId?.let { Field(R.string.field_cdm_association, it.toString()) }
            managed.inputDeviceName?.let { Field(R.string.field_input_device, it) }
            managed.vendorId?.let { Field(R.string.field_vendor_id, "0x%04X".format(it)) }
            managed.productId?.let { Field(R.string.field_product_id, "0x%04X".format(it)) }
        }
        BatteryChart(samples, System.currentTimeMillis())
    }
}

/** Logs each hint the first time it is raised for [address]: once per device in the event log. */
@Composable
private fun LogNewHints(container: AppContainer, address: String, shown: List<Hint>, logged: Set<String>) {
    val done = remember(address) { mutableSetOf<String>() }
    LaunchedEffect(address, shown.map { it.id }) {
        for (hint in shown) {
            if (hint.id in logged || !done.add(hint.id)) continue
            container.eventLogger.log(HINT_CATEGORY, hint.id, hint.text, address)
        }
    }
}

@Composable
private fun HintCard(hint: Hint) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Text(
            hint.text,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun Field(label: Int, value: String) {
    val context = LocalContext.current
    val labelText = stringResource(label)
    ListItem(
        onClick = { context.copyToClipboard(labelText, value) },
        overlineContent = { Text(labelText) },
    ) {
        Text(value)
    }
}

// Values of BluetoothDevice.BOND_*.
private fun bondStateName(state: Int) = when (state) {
    10 -> "NONE"
    11 -> "BONDING"
    12 -> "BONDED"
    else -> "UNKNOWN($state)"
}
