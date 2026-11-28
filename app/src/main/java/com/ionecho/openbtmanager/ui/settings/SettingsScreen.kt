package com.ionecho.openbtmanager.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.BuildConfig
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.data.GlobalSettings
import com.ionecho.openbtmanager.ui.SectionHeader
import com.ionecho.openbtmanager.ui.SwitchRow
import kotlinx.coroutines.launch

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

            SectionHeader(stringResource(R.string.settings_privileges))
            PrivilegesSection()

            SectionHeader(stringResource(R.string.settings_about))
            ListItem { Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME)) }
            ListItem { Text(stringResource(R.string.about_license)) }
            ListItem { SelectionContainer { Text(stringResource(R.string.about_source)) } }
            ListItem { Text(stringResource(R.string.about_privacy)) }
        }
    }
}

/** Shizuku and root status with per-capability probe results. Not wired yet. */
@Composable
fun PrivilegesSection() {
    ListItem { Text(stringResource(R.string.shizuku_not_detected)) }
}
