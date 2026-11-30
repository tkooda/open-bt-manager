package com.ionecho.openbtmanager.ui.device

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.bluetooth.BtDeviceInfo
import com.ionecho.openbtmanager.core.bluetooth.DeviceType
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.feature.reconnect.KEEP_ALIVE_CHOICES
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import com.ionecho.openbtmanager.feature.diagnostics.idleDropMs
import com.ionecho.openbtmanager.ui.SectionHeader
import com.ionecho.openbtmanager.ui.SwitchRow
import com.ionecho.openbtmanager.ui.label
import com.ionecho.openbtmanager.ui.toast
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val CATEGORY = "settings"
private const val SHIZUKU_MARKET_URI = "market://details?id=moe.shizuku.privileged.api"

/**
 * Manage button, then per-device settings. Settings are greyed out until the device is
 * managed and are kept when it is unmanaged. [autoReconnectAvailable] enables Auto mode.
 * [onAddButton] opens the button capture screen.
 */
@Composable
fun DeviceSettingsTab(
    container: AppContainer,
    address: String,
    info: BtDeviceInfo?,
    managed: ManagedDevice?,
    autoReconnectAvailable: Boolean,
    privilegedReady: Boolean,
    onAddButton: () -> Unit,
) {
    val context = LocalContext.current
    val dao = container.database.managedDeviceDao()
    val scope = container.appScope
    val isManaged = managed?.managed == true
    val shown = managed ?: ManagedDevice(address, displayName = "", transport = Transport.CLASSIC)
    val eventsFlow = remember(address) { container.database.eventDao().observeForDevice(address) }
    val events by eventsFlow.collectAsState(emptyList())
    val dropMs = remember(events) { idleDropMs(events) }

    fun update(type: String, detail: String, change: (ManagedDevice) -> ManagedDevice) {
        val current = managed ?: return
        container.eventLogger.log(CATEGORY, type, detail, address)
        scope.launch { dao.upsert(change(current)) }
    }

    val associationDialog = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        container.coordinator.onAssociationDialogResult(address, it.resultCode == Activity.RESULT_OK)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Button(
            onClick = {
                scope.launch {
                    when {
                        isManaged -> dao.setManaged(address, false)
                        managed != null -> dao.setManaged(address, true)
                        else -> dao.upsert(
                            ManagedDevice(
                                address = address,
                                displayName = info?.label() ?: address,
                                transport = transportOf(info?.type),
                            ),
                        )
                    }
                    if (!isManaged) {
                        container.coordinator.associate(address) {
                            try {
                                associationDialog.launch(IntentSenderRequest.Builder(it).build())
                            } catch (e: IllegalStateException) {
                                container.eventLogger.log(CATEGORY, "association_dialog", "failed: ${e.message}", address)
                            }
                        }
                    }
                }
                container.eventLogger.log(CATEGORY, if (isManaged) "unmanage" else "manage", "", address)
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            Text(stringResource(if (isManaged) R.string.unmanage_device else R.string.manage_device))
        }

        Column(Modifier.alpha(if (isManaged) 1f else 0.38f)) {
            SectionHeader(stringResource(R.string.reconnect_mode))
            Column(Modifier.selectableGroup()) {
                ModeRow(
                    title = stringResource(R.string.mode_auto),
                    note = stringResource(R.string.mode_auto_note),
                    selected = shown.reconnectMode == ReconnectMode.AUTO,
                    enabled = isManaged && autoReconnectAvailable,
                    onSelect = { update("reconnect_mode", "auto") { it.copy(reconnectMode = ReconnectMode.AUTO) } },
                    chip = when {
                        autoReconnectAvailable -> null
                        privilegedReady -> ({ UnavailableChip() })
                        else -> ({ ShizukuChip(context) })
                    },
                )
                ModeRow(
                    title = stringResource(R.string.mode_notify),
                    note = stringResource(R.string.mode_notify_note),
                    selected = shown.reconnectMode == ReconnectMode.NOTIFY,
                    enabled = isManaged,
                    onSelect = { update("reconnect_mode", "notify") { it.copy(reconnectMode = ReconnectMode.NOTIFY) } },
                )
                ModeRow(
                    title = stringResource(R.string.mode_off),
                    note = stringResource(R.string.mode_off_note),
                    selected = shown.reconnectMode == ReconnectMode.OFF,
                    enabled = isManaged,
                    onSelect = { update("reconnect_mode", "off") { it.copy(reconnectMode = ReconnectMode.OFF) } },
                )
            }

            if (shown.transport == Transport.CLASSIC) {
                SwitchRow(
                    title = stringResource(R.string.keep_alive),
                    note = stringResource(R.string.keep_alive_note_classic),
                    checked = shown.keepAlive > 0,
                    onCheckedChange = { on ->
                        update("keep_alive", if (on) "on" else "off") { it.copy(keepAlive = if (on) KEEP_ALIVE_CHOICES[1] else 0) }
                    },
                    enabled = isManaged,
                )
            } else {
                val keepSlider = remember(shown.keepAlive) {
                    val index = KEEP_ALIVE_CHOICES.indexOf(shown.keepAlive).coerceAtLeast(0)
                    SliderState(index.toFloat(), KEEP_ALIVE_CHOICES.size - 2, 0f..(KEEP_ALIVE_CHOICES.size - 1).toFloat())
                }
                val keepMin = KEEP_ALIVE_CHOICES[keepSlider.value.roundToInt()]
                SectionHeader(
                    if (keepMin == 0) stringResource(R.string.keep_alive_off) else stringResource(R.string.keep_alive_every, keepMin),
                )
                Text(
                    if (keepMin == 0) {
                        stringResource(R.string.keep_alive_note_ble_off)
                    } else {
                        stringResource(R.string.keep_alive_note_ble_every, keepMin)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Slider(
                    state = keepSlider,
                    onValueChange = { keepSlider.value = it },
                    onValueChangeFinished = {
                        val value = KEEP_ALIVE_CHOICES[keepSlider.value.roundToInt()]
                        update("keep_alive", if (value == 0) "off" else "$value min") { it.copy(keepAlive = value) }
                    },
                    enabled = isManaged,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (dropMs != null) {
                Text(
                    stringResource(R.string.keep_alive_measured, ((dropMs + 500) / 1000).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            val slider = remember(shown.batteryAlertPct) {
                SliderState(shown.batteryAlertPct.toFloat(), 19, 0f..100f)
            }
            SectionHeader(
                slider.value.roundToInt().let { pct ->
                    if (pct == 0) stringResource(R.string.battery_alert_off) else stringResource(R.string.battery_alert, pct)
                },
            )
            Slider(
                state = slider,
                onValueChange = { slider.value = it },
                onValueChangeFinished = {
                    val value = slider.value.roundToInt()
                    update("battery_alert", if (value == 0) "off" else "$value%") { it.copy(batteryAlertPct = value) }
                },
                enabled = isManaged,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            ButtonsSection(container, address, enabled = isManaged, onAddButton = onAddButton)
        }
    }
}

@Composable
private fun ModeRow(
    title: String,
    note: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    chip: (@Composable () -> Unit)? = null,
) {
    ListItem(
        selected = selected,
        onClick = onSelect,
        enabled = enabled,
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        supportingContent = { Text(note) },
        trailingContent = chip,
    ) {
        Text(title)
    }
}

@Composable
private fun UnavailableChip() {
    AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(R.string.not_available_shizuku)) })
}

@Composable
private fun ShizukuChip(context: Context) {
    AssistChip(
        onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, SHIZUKU_MARKET_URI.toUri()))
            } catch (_: ActivityNotFoundException) {
                context.toast(R.string.no_store)
            }
        },
        label = { Text(stringResource(R.string.needs_shizuku)) },
    )
}

/** Transport for a new managed device. Unknown types are treated as classic. */
fun transportOf(type: DeviceType?): Transport = when (type) {
    DeviceType.LE -> Transport.LE
    DeviceType.DUAL -> Transport.DUAL
    else -> Transport.CLASSIC
}
