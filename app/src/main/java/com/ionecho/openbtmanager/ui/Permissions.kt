package com.ionecho.openbtmanager.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ionecho.openbtmanager.AppContainer

val RUNTIME_PERMISSIONS: List<String> = buildList {
    add(Manifest.permission.BLUETOOTH_CONNECT)
    add(Manifest.permission.BLUETOOTH_SCAN)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}

fun missingPermissions(context: Context): List<String> =
    RUNTIME_PERMISSIONS.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

class PermissionState(
    val missing: List<String>,
    /** Requests the missing permissions, or opens app settings when the system will not ask again. */
    val fix: () -> Unit,
    /** True when [fix] opens app settings. */
    val blocked: Boolean,
)

/** Asks once per launch for missing permissions and tracks grants made in system settings. */
@Composable
fun rememberPermissionState(container: AppContainer): PermissionState {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var missing by remember { mutableStateOf(missingPermissions(context)) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }

    fun update() {
        val now = missingPermissions(context)
        if (now != missing) {
            missing = now
            container.bluetooth.refresh()
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        container.eventLogger.log(
            "ui",
            "permissions",
            result.entries.joinToString(" ") {
                "${it.key.substringAfterLast('.')}=${if (it.value) "granted" else "denied"}"
            },
        )
        val now = missingPermissions(context)
        blocked = now.any { activity?.shouldShowRequestPermissionRationale(it) == false }
        missing = now
        container.bluetooth.refresh()
    }

    LaunchedEffect(Unit) {
        if (!asked && missing.isNotEmpty()) {
            asked = true
            launcher.launch(missing.toTypedArray())
        }
    }
    LifecycleResumeEffect(Unit) {
        update()
        onPauseOrDispose { }
    }

    return PermissionState(
        missing = missing,
        blocked = blocked,
        fix = {
            if (blocked) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            } else {
                launcher.launch(missing.toTypedArray())
            }
        },
    )
}
