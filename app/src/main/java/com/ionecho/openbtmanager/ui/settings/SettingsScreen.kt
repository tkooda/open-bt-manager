package com.ionecho.openbtmanager.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.BuildConfig
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.data.GlobalSettings
import com.ionecho.openbtmanager.feature.diagnostics.logFileName
import com.ionecho.openbtmanager.feature.reconnect.ReconnectNotifier
import com.ionecho.openbtmanager.privileged.BackendState
import com.ionecho.openbtmanager.privileged.Capability
import com.ionecho.openbtmanager.privileged.PrivResult
import com.ionecho.openbtmanager.privileged.ShizukuBackend
import com.ionecho.openbtmanager.ui.SectionHeader
import com.ionecho.openbtmanager.ui.SwitchRow
import com.ionecho.openbtmanager.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val settings by container.settings.settings.collectAsState(GlobalSettings())
    val scope = container.appScope
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_notifications))
            SwitchRow(
                title = stringResource(R.string.settings_notifications_enabled),
                checked = settings.notificationsEnabled,
                onCheckedChange = {
                    container.eventLogger.log("settings", "notifications", if (it) "on" else "off")
                    scope.launch { container.settings.setNotificationsEnabled(it) }
                },
            )

            SectionHeader(stringResource(R.string.settings_reconnect))
            SwitchRow(
                title = stringResource(R.string.settings_scan_fallback),
                note = stringResource(R.string.settings_scan_fallback_note),
                checked = settings.scanFallback,
                onCheckedChange = {
                    container.eventLogger.log("settings", "scan_fallback", if (it) "on" else "off")
                    scope.launch { container.settings.setScanFallback(it) }
                },
            )

            SwitchRow(
                title = stringResource(R.string.settings_keep_running),
                note = stringResource(R.string.settings_keep_running_note),
                checked = settings.keepRunning,
                onCheckedChange = {
                    container.eventLogger.log("settings", "keep_running", if (it) "on" else "off")
                    scope.launch { container.settings.setKeepRunning(it) }
                },
            )
            val context = LocalContext.current
            Text(
                stringResource(R.string.settings_keep_running_notification_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            TextButton(
                onClick = { openKeeperNotificationSettings(context) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.settings_keep_running_open)) }

            SectionHeader(stringResource(R.string.settings_privileges))
            PrivilegesSection(container)

            SectionHeader(stringResource(R.string.settings_about))
            ListItem { Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME)) }
            ListItem { Text(stringResource(R.string.about_license)) }
            ListItem { SelectionContainer { Text(stringResource(R.string.about_source)) } }
            ListItem { Text(stringResource(R.string.about_privacy)) }
        }
    }
}

/** Opens the system settings page of the keeper notification channel. */
private fun openKeeperNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, ReconnectNotifier.CHANNEL_STATUS)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.toast(R.string.no_settings)
    }
}

/** Opens the Wireless debugging toggle in Developer options, or plain Developer options if that fails. */
private fun openWirelessDebuggingSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless"),
        )
    } catch (_: RuntimeException) {
        try {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            context.toast(R.string.no_settings)
        }
    }
}

/** Shizuku status with an action, tier, per-capability probe results, Re-probe and Bluetooth dump. */
@Composable
fun PrivilegesSection(container: AppContainer) {
    val context = LocalContext.current
    val state by container.privileged.state.collectAsState()
    val caps by container.capabilities.capabilities.collectAsState()
    var wirelessDebugging by remember { mutableStateOf(false) }
    var reprobing by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        container.privileged.refresh()
        wirelessDebugging = Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        onPauseOrDispose { }
    }
    val dumpSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) container.appScope.launch { saveDump(context.applicationContext, container, uri) }
    }

    val (status, action) = when (val s = state) {
        BackendState.NotInstalled -> stringResource(R.string.shizuku_not_installed) to R.string.shizuku_install
        BackendState.NotRunning -> stringResource(R.string.shizuku_not_running) to R.string.shizuku_start
        BackendState.NoPermission -> stringResource(R.string.shizuku_no_permission) to R.string.shizuku_grant
        is BackendState.Ready -> stringResource(R.string.shizuku_ready, s.uid) to null
    }
    if (wirelessDebugging && state is BackendState.Ready) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.wireless_debugging_banner)) },
            modifier = Modifier.clickable { openWirelessDebuggingSettings(context) },
        )
    }
    ListItem(
        headlineContent = { Text(status) },
        trailingContent = action?.let {
            {
                TextButton(onClick = { shizukuAction(context, container, state) }) { Text(stringResource(it)) }
            }
        },
    )
    val accessMethod = when (caps.tier) {
        0 -> R.string.privileges_access_standard
        1 -> R.string.privileges_access_shizuku
        else -> R.string.privileges_access_root
    }
    ListItem(headlineContent = { Text(stringResource(accessMethod)) })
    for (capability in Capability.entries) {
        val probed = caps.results[capability]
        val result = when {
            probed == null -> R.string.probe_none
            caps.can(capability) -> R.string.probe_works
            probed -> R.string.probe_inactive
            else -> R.string.probe_fails
        }
        ListItem(
            headlineContent = { Text(capability.key) },
            trailingContent = { Text(stringResource(result)) },
        )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            reprobing = true
            val job = container.capabilities.reprobe()
            container.appScope.launch {
                job.join()
                withContext(Dispatchers.Main) {
                    reprobing = false
                    context.toast(R.string.checks_done)
                }
            }
        }, enabled = caps.ready && !reprobing) {
            if (reprobing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(R.string.reprobe))
        }
        if (caps.canDumpBluetooth) {
            OutlinedButton(onClick = {
                container.eventLogger.log("ui", "bluetooth_dump", "user tapped Capture Bluetooth dump")
                dumpSaver.launch(logFileName(System.currentTimeMillis()).removeSuffix(".log") + "-bluetooth.txt")
            }) {
                Text(stringResource(R.string.capture_bt_dump))
            }
        }
    }
}

private fun shizukuAction(context: Context, container: AppContainer, state: BackendState) {
    val pkg = ShizukuBackend.SHIZUKU_PACKAGE
    when (state) {
        BackendState.NotInstalled -> {
            container.eventLogger.log("ui", "shizuku_install", "opening store page for $pkg")
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri()))
            } catch (_: ActivityNotFoundException) {
                context.toast(R.string.no_store)
            }
        }
        BackendState.NotRunning -> {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            container.eventLogger.log("ui", "shizuku_start", if (launch != null) "opening the Shizuku app" else "failed: no launch intent for $pkg")
            if (launch != null) context.startActivity(launch)
        }
        BackendState.NoPermission -> container.privileged.requestPermission()
        is BackendState.Ready -> Unit
    }
}

private suspend fun saveDump(context: Context, container: AppContainer, uri: Uri) {
    val result = withContext(Dispatchers.IO) {
        try {
            val out = context.contentResolver.openOutputStream(uri) ?: error("no output stream")
            out.use { container.privileged.dumpBluetooth(it) }
        } catch (e: Exception) {
            PrivResult.error("${e.javaClass.simpleName}: ${e.message}")
        }
    }
    container.eventLogger.log("ui", "bluetooth_dump", "save: ${result.text}")
    withContext(Dispatchers.Main) {
        context.toast(if (result.ok) R.string.bt_dump_saved else R.string.bt_dump_failed)
    }
}
