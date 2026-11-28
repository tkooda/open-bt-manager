package com.ionecho.openbtmanager.ui.device

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.data.ManagedDevice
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
) {
    val dao = container.database.batterySampleDao()
    val samplesFlow = remember(address) { dao.observeForDevice(address) }
    val samples by samplesFlow.collectAsState(emptyList())
    val latest = samples.lastOrNull()
    val gattServices by container.gatt.services.collectAsState()
    val yes = stringResource(R.string.yes)
    val no = stringResource(R.string.no)
    fun Boolean.text() = if (this) yes else no

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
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
            Field(R.string.field_keep_alive, managed.keepAlive.text())
            Field(R.string.field_battery_alert, stringResource(R.string.battery_pct, managed.batteryAlertPct))
            managed.cdmAssociationId?.let { Field(R.string.field_cdm_association, it.toString()) }
            managed.inputDeviceName?.let { Field(R.string.field_input_device, it) }
            managed.vendorId?.let { Field(R.string.field_vendor_id, "0x%04X".format(it)) }
            managed.productId?.let { Field(R.string.field_product_id, "0x%04X".format(it)) }
        }
        BatteryChart(samples, System.currentTimeMillis())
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
