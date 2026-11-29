package com.ionecho.openbtmanager.ui.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.PressType
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.feature.remap.MotionCode
import com.ionecho.openbtmanager.feature.remap.RemapAction
import com.ionecho.openbtmanager.feature.remap.inputLabel
import com.ionecho.openbtmanager.ui.SectionHeader
import com.ionecho.openbtmanager.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CATEGORY = "settings"

/** An app with a launcher entry. */
private data class LauncherApp(val packageName: String, val label: String)

private enum class Pick { PRESS, ACTION, SCOPE, APP, KEY }

/**
 * Button remaps of the device at [address]: service state, one row per binding, and
 * "Add button" ([onAddButton] opens the capture screen). Greyed out unless [enabled].
 */
@Composable
fun ButtonsSection(container: AppContainer, address: String, enabled: Boolean, onAddButton: () -> Unit) {
    val context = LocalContext.current
    val dao = container.database.remapBindingDao()
    val bindingsFlow = remember(address) { dao.observeForDevice(address) }
    val bindings by bindingsFlow.collectAsState(emptyList())
    val running by container.remapper.serviceRunning.collectAsState()
    val caps by container.capabilities.capabilities.collectAsState()
    val apps by produceState(emptyList<LauncherApp>()) { value = withContext(Dispatchers.IO) { launcherApps(context) } }
    var disclosure by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Pair<RemapBinding, Pick>?>(null) }

    fun save(binding: RemapBinding, type: String, detail: String) {
        container.eventLogger.log(CATEGORY, type, "${inputLabel(binding.inputKind, binding.code)}: $detail", address)
        container.appScope.launch { dao.upsert(binding) }
    }

    SectionHeader(stringResource(R.string.buttons))
    ListItem(
        modifier = Modifier.clickable(enabled = enabled) {
            if (running) openAccessibilitySettings(context) else disclosure = true
        },
        supportingContent = { Text(stringResource(if (running) R.string.remap_service_on else R.string.remap_service_off)) },
    ) {
        Text(stringResource(R.string.remap_service))
    }
    for (binding in bindings) {
        BindingRow(
            binding = binding,
            enabled = enabled,
            needsRoot = binding.inputKind == InputKind.MOTION && !caps.canGrabInput,
            actionText = actionText(binding, apps),
            scopeText = binding.appPackage?.let { pkg -> apps.firstOrNull { it.packageName == pkg }?.label ?: pkg }
                ?: stringResource(R.string.scope_all_apps),
            onPick = { picking = binding to it },
            onEnabled = { on -> save(binding.copy(enabled = on), "remap_enabled", if (on) "on" else "off") },
            onDelete = {
                container.eventLogger.log(CATEGORY, "remap_delete", inputLabel(binding.inputKind, binding.code), address)
                container.appScope.launch { dao.delete(binding) }
            },
        )
    }
    OutlinedButton(
        onClick = onAddButton,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.add_button))
    }

    if (disclosure) {
        AlertDialog(
            onDismissRequest = { disclosure = false },
            title = { Text(stringResource(R.string.remap_service)) },
            text = { Text(stringResource(R.string.remap_disclosure), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    disclosure = false
                    container.eventLogger.log(CATEGORY, "remap_service", "user opened Accessibility settings", address)
                    openAccessibilitySettings(context)
                }) { Text(stringResource(R.string.open_settings)) }
            },
            dismissButton = { TextButton(onClick = { disclosure = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    val (binding, pick) = picking ?: return
    val close = { picking = null }
    when (pick) {
        Pick.PRESS -> ChoiceDialog(
            title = stringResource(R.string.press_type),
            options = PressType.entries.map { pressLabel(it) },
            onDismiss = close,
        ) { i ->
            val type = PressType.entries[i]
            save(binding.copy(pressType = type), "remap_press", type.name.lowercase())
            close()
        }
        Pick.ACTION -> {
            val actions = RemapAction.entries.filter { it != RemapAction.SEND_KEY || caps.canInjectKeys || binding.actionType == it.key }
            ChoiceDialog(
                title = stringResource(R.string.action),
                options = actions.map { stringResource(it.label) },
                onDismiss = close,
            ) { i ->
                when (val action = actions[i]) {
                    RemapAction.LAUNCH_APP -> picking = binding to Pick.APP
                    RemapAction.SEND_KEY -> picking = binding to Pick.KEY
                    else -> {
                        save(binding.copy(actionType = action.key, actionArg = null), "remap_action", action.key)
                        close()
                    }
                }
            }
        }
        Pick.SCOPE -> ChoiceDialog(
            title = stringResource(R.string.app_scope),
            options = listOf(stringResource(R.string.scope_all_apps)) + apps.map { it.label },
            onDismiss = close,
        ) { i ->
            val pkg = if (i == 0) null else apps[i - 1].packageName
            save(binding.copy(appPackage = pkg), "remap_scope", pkg ?: "all apps")
            close()
        }
        Pick.APP -> ChoiceDialog(
            title = stringResource(R.string.action_app),
            options = apps.map { it.label },
            onDismiss = close,
        ) { i ->
            val pkg = apps[i].packageName
            save(binding.copy(actionType = RemapAction.LAUNCH_APP.key, actionArg = pkg), "remap_action", "launch_app $pkg")
            close()
        }
        Pick.KEY -> ChoiceDialog(
            title = stringResource(R.string.action_key),
            options = keyCodes.map { KeyEvent.keyCodeToString(it) },
            filterable = true,
            onDismiss = close,
        ) { i ->
            val code = keyCodes[i]
            save(binding.copy(actionType = RemapAction.SEND_KEY.key, actionArg = code.toString()), "remap_action", "send_key $code")
            close()
        }
    }
}

private val keyCodes: List<Int> = (1..KeyEvent.getMaxKeyCode()).toList()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BindingRow(
    binding: RemapBinding,
    enabled: Boolean,
    needsRoot: Boolean,
    actionText: String,
    scopeText: String,
    onPick: (Pick) -> Unit,
    onEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val hasPress = binding.inputKind == InputKind.KEY || MotionCode.isButton(binding.code)
    ListItem(
        supportingContent = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPress) {
                    AssistChip(onClick = { onPick(Pick.PRESS) }, enabled = enabled, label = { Text(pressLabel(binding.pressType)) })
                }
                AssistChip(onClick = { onPick(Pick.ACTION) }, enabled = enabled, label = { Text(actionText) })
                AssistChip(onClick = { onPick(Pick.SCOPE) }, enabled = enabled, label = { Text(scopeText) })
                if (needsRoot) {
                    AssistChip(
                        onClick = { context.toast(R.string.needs_root_note) },
                        enabled = enabled,
                        label = { Text(stringResource(R.string.needs_root)) },
                    )
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = binding.enabled, onCheckedChange = onEnabled, enabled = enabled)
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.delete))
                }
            }
        },
    ) {
        Text(inputLabel(binding.inputKind, binding.code))
    }
}

/** List of [options]; [onChoose] gets the index into [options]. */
@Composable
private fun ChoiceDialog(
    title: String,
    options: List<String>,
    onDismiss: () -> Unit,
    filterable: Boolean = false,
    onChoose: (Int) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val shown = options.indices.filter { filter.isBlank() || options[it].contains(filter.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (filterable) {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        label = { Text(stringResource(R.string.filter)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(shown) { i ->
                        Text(
                            options[i],
                            modifier = Modifier.fillMaxWidth().clickable { onChoose(i) }.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun pressLabel(type: PressType): String = stringResource(
    when (type) {
        PressType.SHORT -> R.string.press_short
        PressType.LONG -> R.string.press_long
        PressType.DOUBLE -> R.string.press_double
    },
)

@Composable
private fun actionText(binding: RemapBinding, apps: List<LauncherApp>): String {
    val action = RemapAction.ofKey(binding.actionType) ?: return binding.actionType
    val label = stringResource(action.label)
    val arg = binding.actionArg ?: return label
    return when (action) {
        RemapAction.LAUNCH_APP -> "$label: ${apps.firstOrNull { it.packageName == arg }?.label ?: arg}"
        RemapAction.SEND_KEY -> "$label: ${arg.toIntOrNull()?.let { KeyEvent.keyCodeToString(it) } ?: arg}"
        else -> label
    }
}

private fun launcherApps(context: Context): List<LauncherApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { LauncherApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

private fun openAccessibilitySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        context.toast(R.string.no_settings)
    }
}
