package com.ionecho.openbtmanager.ui.home

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.bluetooth.AdapterState
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.data.BatterySampleDao
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.ui.PermissionState
import com.ionecho.openbtmanager.ui.label
import com.ionecho.openbtmanager.ui.log.LogView
import com.ionecho.openbtmanager.ui.openBluetoothSettings
import com.ionecho.openbtmanager.ui.theme.successColor

/** One row of the Devices list. */
data class DeviceRowData(val address: String, val name: String?)

/**
 * Splits devices into the managed section (managed rows, named from the bonded list when
 * paired) and the other paired devices. Each address appears in exactly one section.
 */
fun deviceSections(
    bonded: List<BtDeviceInfo>,
    managed: List<ManagedDevice>,
): Pair<List<DeviceRowData>, List<DeviceRowData>> {
    val byAddress = bonded.associateBy { it.address }
    val managedRows = managed.filter { it.managed }
        .map { DeviceRowData(it.address, byAddress[it.address]?.let(::aliasAndName) ?: it.displayName) }
    val managedSet = managedRows.map { it.address }.toSet()
    val others = bonded.filter { it.address !in managedSet }.map { DeviceRowData(it.address, aliasAndName(it)) }
    return managedRows.sortedBy { it.name?.lowercase() ?: "" } to
        others.sortedBy { it.name?.lowercase() ?: "" }
}

/** Display string per address, as shown in the device list; devices without a name are left out. */
fun deviceLabels(bonded: List<BtDeviceInfo>, managed: List<ManagedDevice>): Map<String, String> {
    val (managedRows, otherRows) = deviceSections(bonded, managed)
    return (managedRows + otherRows).mapNotNull { row -> row.name?.let { row.address to it } }.toMap()
}

/** "Alias (Name)", or just one string when the alias is empty or equals the name. */
fun aliasAndName(info: BtDeviceInfo): String? {
    val alias = info.alias?.takeIf { it.isNotEmpty() }
    val name = info.name?.takeIf { it.isNotEmpty() }
    return if (alias != null && name != null && alias != name) "$alias ($name)" else alias ?: name
}

/** True when the filter is blank or is a case-insensitive part of the row name or address. */
fun matchesFilter(row: DeviceRowData, filter: String): Boolean {
    val f = filter.trim()
    return f.isEmpty() || row.address.contains(f, ignoreCase = true) ||
        row.name?.contains(f, ignoreCase = true) == true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    permissions: PermissionState,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onOpenDevice: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.ic_app_mark), contentDescription = null, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.app_name), maxLines = 1)
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { onTabChange(0) }, text = { Text(stringResource(R.string.tab_devices)) })
                Tab(selected = tab == 1, onClick = { onTabChange(1) }, text = { Text(stringResource(R.string.tab_device_logs)) })
            }
            when (tab) {
                0 -> DevicesTab(container, permissions, onOpenDevice)
                else -> {
                    val events = remember { container.database.eventDao().observeAll() }
                    LogView(container, events, "logs")
                }
            }
        }
    }
}

@Composable
private fun DevicesTab(container: AppContainer, permissions: PermissionState, onOpenDevice: (String) -> Unit) {
    val context = LocalContext.current
    val adapterState by container.bluetooth.adapterState.collectAsState()
    val bonded by container.bluetooth.bondedDevices.collectAsState()
    val connected by container.bluetooth.connectedAddresses.collectAsState()
    val managedFlow = remember { container.database.managedDeviceDao().observeAll() }
    val managed by managedFlow.collectAsState(emptyList())
    val filter = container.filterTexts["devices"].orEmpty()
    val (allManaged, allOther) = deviceSections(bonded, managed)
    val managedRows = allManaged.filter { matchesFilter(it, filter) }
    val otherRows = allOther.filter { matchesFilter(it, filter) }
    val batteryDao = container.database.batterySampleDao()

    Column(Modifier.fillMaxSize()) {
    OutlinedTextField(
        value = filter,
        onValueChange = { container.filterTexts["devices"] = it },
        placeholder = { Text(stringResource(R.string.filter)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
    )
    LazyColumn(Modifier.fillMaxSize()) {
        if (permissions.missing.isNotEmpty()) {
            item {
                Banner(
                    text = stringResource(R.string.banner_permissions),
                    action = stringResource(if (permissions.blocked) R.string.banner_open_app_settings else R.string.banner_grant),
                    onAction = permissions.fix,
                )
            }
        }
        if (adapterState == AdapterState.OFF || adapterState == AdapterState.TURNING_OFF) {
            item {
                Banner(
                    text = stringResource(R.string.banner_bt_off),
                    action = stringResource(R.string.banner_bt_on),
                    onAction = { requestBluetoothOn(context) },
                )
            }
        }
        if (filter.isBlank() || managedRows.isNotEmpty()) {
            section(R.string.section_managed, managedRows, connected, batteryDao, onOpenDevice)
        }
        if (filter.isBlank() || otherRows.isNotEmpty()) {
            section(R.string.section_other, otherRows, connected, batteryDao, onOpenDevice)
        }
    }
    }
}

private fun LazyListScope.section(
    title: Int,
    rows: List<DeviceRowData>,
    connected: Set<String>,
    batteryDao: BatterySampleDao,
    onOpenDevice: (String) -> Unit,
) {
    item(key = "header-$title") {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    if (rows.isEmpty()) {
        item(key = "empty-$title") {
            Text(
                stringResource(R.string.no_devices),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
    items(rows, key = { it.address }) { row ->
        DeviceRow(row, row.address in connected, batteryDao, onClick = { onOpenDevice(row.address) })
    }
}

@Composable
private fun DeviceRow(row: DeviceRowData, connected: Boolean, batteryDao: BatterySampleDao, onClick: () -> Unit) {
    val latestFlow = remember(row.address) { batteryDao.observeLatest(row.address) }
    val latest by latestFlow.collectAsState(null)
    ListItem(
        onClick = onClick,
        supportingContent = { Text(row.address) },
        leadingContent = {
            val color = if (connected) successColor() else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(10.dp).background(color, CircleShape))
        },
        trailingContent = latest?.let { { Text(stringResource(R.string.battery_pct, it.percent)) } },
    ) {
        Text(row.name ?: stringResource(R.string.unknown_device), maxLines = 1)
    }
}

@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** Asks the system to turn Bluetooth on; falls back to Bluetooth settings. */
private fun requestBluetoothOn(context: Context) {
    val canAsk = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    if (canAsk) {
        try {
            context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    context.openBluetoothSettings()
}
