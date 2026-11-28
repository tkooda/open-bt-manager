package com.ionecho.openbtmanager.ui.device

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.ui.label
import com.ionecho.openbtmanager.ui.log.LogView
import com.ionecho.openbtmanager.ui.openBluetoothSettings
import kotlinx.coroutines.launch

private const val CATEGORY = "connect"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceScreen(container: AppContainer, address: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val bonded by container.bluetooth.bondedDevices.collectAsState()
    val connectedSet by container.bluetooth.connectedAddresses.collectAsState()
    val managedFlow = remember(address) { container.database.managedDeviceDao().observe(address) }
    val managed by managedFlow.collectAsState(null)
    val info = bonded.firstOrNull { it.address == address }
    val connected = address in connectedSet
    val name = info?.label() ?: managed?.displayName ?: address
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, modifier = Modifier.basicMarquee()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = {
                        if (connected) {
                            onDisconnect(container, address)
                        } else {
                            container.eventLogger.log(CATEGORY, "user_connect", "opening system Bluetooth settings", address)
                            if (!context.openBluetoothSettings()) {
                                container.eventLogger.log(CATEGORY, "user_connect", "failed: no Bluetooth settings screen", address)
                            }
                        }
                    }) {
                        Text(stringResource(if (connected) R.string.disconnect else R.string.connect))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_info)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_settings)) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.tab_log)) })
            }
            when (tab) {
                0 -> DeviceInfoTab(container, address, info, managed, connected)
                1 -> DeviceSettingsTab(container, address, info, managed, autoReconnectAvailable = false)
                else -> {
                    val events = remember(address) { container.database.eventDao().observeForDevice(address) }
                    LogView(container, events)
                }
            }
        }
    }
}

/**
 * Records a manual disconnect so reconnect logic can hold off. No link is torn down yet;
 * that needs a privileged tier.
 */
private fun onDisconnect(container: AppContainer, address: String) {
    container.appScope.launch {
        container.database.managedDeviceDao().setManualDisconnectAt(address, System.currentTimeMillis())
    }
    container.eventLogger.log(CATEGORY, "manual_disconnect", "manual disconnect", address)
}
