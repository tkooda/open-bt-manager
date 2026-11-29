package com.ionecho.openbtmanager.ui.log

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.data.EventEntry
import com.ionecho.openbtmanager.feature.diagnostics.LogTone
import com.ionecho.openbtmanager.feature.diagnostics.classifyLogTokens
import com.ionecho.openbtmanager.feature.diagnostics.formatLogLine
import com.ionecho.openbtmanager.feature.diagnostics.logFileName
import com.ionecho.openbtmanager.ui.home.deviceLabels
import com.ionecho.openbtmanager.ui.theme.successColor
import com.ionecho.openbtmanager.ui.theme.warningColor
import com.ionecho.openbtmanager.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LogLine(val id: Long, val text: String)

/**
 * Live event log with a filter box, a transient clear and save to a file. The clear
 * lives only while this view is shown.
 */
@Composable
fun LogView(container: AppContainer, events: Flow<List<EventEntry>>, filterKey: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val entries by events.collectAsState(emptyList())
    val filter = container.filterTexts[filterKey].orEmpty()
    var clearedThrough by remember { mutableLongStateOf(Long.MIN_VALUE) }
    val bonded by container.bluetooth.bondedDevices.collectAsState()
    val managedFlow = remember { container.database.managedDeviceDao().observeAll() }
    val managed by managedFlow.collectAsState(emptyList())
    val labels = remember(bonded, managed) { deviceLabels(bonded, managed) }
    val all = remember(entries, labels) {
        entries.map { LogLine(it.id, formatLogLine(it, deviceLabel = it.deviceAddress?.let(labels::get))) }
    }
    val shown = remember(all, filter, clearedThrough) {
        all.filter { it.id > clearedThrough && (filter.isEmpty() || it.text.contains(filter, ignoreCase = true)) }
    }
    var pendingSave by remember { mutableStateOf<List<String>>(emptyList()) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val lines = pendingSave
            container.appScope.launch { save(context.applicationContext, container, uri, lines) }
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = filter,
                onValueChange = { container.filterTexts[filterKey] = it },
                placeholder = { Text(stringResource(R.string.filter)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { clearedThrough = all.lastOrNull()?.id ?: clearedThrough }) {
                Icon(painterResource(R.drawable.ic_clear_all), contentDescription = stringResource(R.string.clear_log))
            }
            IconButton(onClick = {
                val ok = runCatching {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("log", logExportText(shown.map { it.text })))
                }.isSuccess
                context.toast(if (ok) R.string.log_copied else R.string.log_copy_failed)
            }) {
                Icon(painterResource(R.drawable.ic_copy), contentDescription = stringResource(R.string.copy_log))
            }
            IconButton(onClick = {
                pendingSave = shown.map { it.text }
                saver.launch(logFileName(System.currentTimeMillis()))
            }) {
                Icon(painterResource(R.drawable.ic_save), contentDescription = stringResource(R.string.save_log))
            }
        }
        LogLines(shown)
    }
}

@Composable
private fun LogLines(lines: List<LogLine>) {
    val state = rememberLazyListState()
    var previousCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(lines.size) {
        val lastVisible = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (lines.isNotEmpty() && (previousCount == 0 || lastVisible >= previousCount - 1)) {
            state.scrollToItem(lines.lastIndex)
        }
        previousCount = lines.size
    }
    val error = MaterialTheme.colorScheme.error
    val success = successColor()
    val warn = warningColor()
    SelectionContainer {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            items(lines, key = { it.id }) { line ->
                Text(
                    colorize(line.text, error, success, warn),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun colorize(text: String, error: Color, success: Color, warn: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        for (t in classifyLogTokens(text)) {
            val color = when (t.tone) {
                LogTone.ERROR -> error
                LogTone.SUCCESS -> success
                LogTone.WARN -> warn
            }
            addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), t.start, t.end)
        }
    }

private fun logExportText(lines: List<String>): String = lines.joinToString("") { "$it\n" }

private suspend fun save(context: Context, container: AppContainer, uri: Uri, lines: List<String>) {
    val text = logExportText(lines)
    val result = withContext(Dispatchers.IO) {
        runCatching {
            val out = context.contentResolver.openOutputStream(uri) ?: error("no output stream")
            out.use { it.write(text.toByteArray()) }
        }
    }
    result.fold(
        onSuccess = { container.eventLogger.log("ui", "log_save", "ok, ${lines.size} lines") },
        onFailure = { container.eventLogger.log("ui", "log_save", "failed: ${it.javaClass.simpleName}") },
    )
    withContext(Dispatchers.Main) {
        context.toast(if (result.isSuccess) R.string.log_saved else R.string.log_save_failed)
    }
}
