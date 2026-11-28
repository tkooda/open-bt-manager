package com.ionecho.openbtmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.ionecho.openbtmanager.ui.device.DeviceScreen
import com.ionecho.openbtmanager.ui.rememberPermissionState
import com.ionecho.openbtmanager.ui.home.HomeScreen
import com.ionecho.openbtmanager.ui.settings.SettingsScreen
import com.ionecho.openbtmanager.ui.theme.OpenBtManagerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as OpenBtManagerApp).container
        setContent {
            OpenBtManagerTheme {
                AppRoot(container)
            }
        }
    }
}

/** Home, with the device screen and the global Settings screen on top of it. */
@Composable
private fun AppRoot(container: AppContainer) {
    var deviceAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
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
            DeviceScreen(container, address, onBack = { deviceAddress = null })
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
