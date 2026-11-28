package com.ionecho.openbtmanager

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.ionecho.openbtmanager.feature.reconnect.ReconnectNotifier
import com.ionecho.openbtmanager.ui.device.DEVICE_TAB_LOG
import com.ionecho.openbtmanager.ui.device.DeviceScreen
import com.ionecho.openbtmanager.ui.rememberPermissionState
import com.ionecho.openbtmanager.ui.home.HomeScreen
import com.ionecho.openbtmanager.ui.settings.SettingsScreen
import com.ionecho.openbtmanager.ui.theme.OpenBtManagerTheme

class MainActivity : ComponentActivity() {
    /** Device whose Log tab a notification asked to open; consumed by [AppRoot]. */
    private val logLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as OpenBtManagerApp).container
        if (savedInstanceState == null) readLink(intent)
        setContent {
            OpenBtManagerTheme {
                AppRoot(container, logLink.value) { logLink.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readLink(intent)
    }

    private fun readLink(intent: Intent?) {
        val address = intent?.getStringExtra(ReconnectNotifier.EXTRA_DEVICE_ADDRESS) ?: return
        if (intent.getStringExtra(ReconnectNotifier.EXTRA_DEVICE_TAB) == ReconnectNotifier.TAB_LOG) logLink.value = address
    }
}

/** Home, with the device screen and the global Settings screen on top of it. */
@Composable
private fun AppRoot(container: AppContainer, logLink: String?, onLinkConsumed: () -> Unit) {
    var deviceAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var logTabFor by rememberSaveable { mutableStateOf<String?>(null) }
    var linkCount by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(logLink) {
        if (logLink != null) {
            showSettings = false
            deviceAddress = logLink
            logTabFor = logLink
            linkCount++
            onLinkConsumed()
        }
    }
    var homeTab by rememberSaveable { mutableIntStateOf(0) }
    val permissions = rememberPermissionState(container)
    val address = deviceAddress
    when {
        showSettings -> {
            BackHandler { showSettings = false }
            SettingsScreen(container, onBack = { showSettings = false })
        }
        address != null -> {
            BackHandler { deviceAddress = null }
            key(address, linkCount) {
                DeviceScreen(
                    container,
                    address,
                    onBack = { deviceAddress = null },
                    initialTab = if (address == logTabFor) DEVICE_TAB_LOG else 0,
                )
            }
        }
        else -> HomeScreen(
            container,
            permissions,
            tab = homeTab,
            onTabChange = { homeTab = it },
            onOpenDevice = { deviceAddress = it },
            onOpenSettings = { showSettings = true },
        )
    }
}
