package com.ionecho.openbtmanager.ui.device

import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.data.InputKind
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.PressType
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.feature.remap.MotionCode
import com.ionecho.openbtmanager.feature.remap.RemapAction
import com.ionecho.openbtmanager.feature.remap.hasInputIdentity
import com.ionecho.openbtmanager.feature.remap.inputLabel
import com.ionecho.openbtmanager.feature.remap.matchesInput
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * Full-screen "Press a button" capture. Records one key or motion input from the managed
 * device's InputDevice (from any external device while that is not yet known, and learns
 * it), stores a new binding and closes.
 */
@Composable
fun CaptureScreen(container: AppContainer, address: String, managed: ManagedDevice?, onDone: () -> Unit) {
    val window = LocalActivity.current?.window
    val current by rememberUpdatedState(managed)
    val done by rememberUpdatedState(onDone)
    BackHandler(onBack = onDone)
    DisposableEffect(window) {
        val capture = InputCapture({ current }) { kind, code, device ->
            save(container, address, current, kind, code, device)
            done()
        }
        container.remapper.capturing = true
        val original = window?.callback
        if (window != null && original != null) window.callback = CaptureCallback(original, capture)
        onDispose {
            if (window != null && original != null) window.callback = original
            container.remapper.capturing = false
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.capture_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(stringResource(R.string.capture_note), textAlign = TextAlign.Center)
            TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) }
        }
    }
}

private fun save(container: AppContainer, address: String, managed: ManagedDevice?, kind: InputKind, code: Int, device: InputDevice) {
    val detail = String.format(
        Locale.ROOT,
        "%s from '%s' vendor=0x%04x product=0x%04x",
        inputLabel(kind, code), device.name, device.vendorId, device.productId,
    )
    container.eventLogger.log("settings", "remap_add", detail, address)
    container.appScope.launch {
        if (managed != null && !managed.hasInputIdentity) {
            container.database.managedDeviceDao().setInputDevice(address, device.name, device.vendorId, device.productId)
            container.eventLogger.log("settings", "input_device", "learned '${device.name}' from button capture", address)
        }
        container.database.remapBindingDao().upsert(
            RemapBinding(
                deviceAddress = address,
                inputKind = kind,
                code = code,
                pressType = PressType.SHORT,
                actionType = RemapAction.NOTHING.key,
            ),
        )
    }
}

/** Hands key and generic motion events to [capture] before the activity sees them. */
private class CaptureCallback(private val original: Window.Callback, private val capture: InputCapture) :
    Window.Callback by original {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        capture.onEvent(event) || original.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        capture.onEvent(event) || original.dispatchGenericMotionEvent(event)
}

/**
 * Takes events from the device only. A key or mouse button is recorded on release so its
 * up event cannot reach the screen behind; a scroll at once; movement once it adds up to
 * [MOVE_PX], so a small nudge while pressing a button does not count.
 */
private class InputCapture(
    private val managed: () -> ManagedDevice?,
    private val onCaptured: (InputKind, Int, InputDevice) -> Unit,
) {
    private var pendingKey: Int? = null
    private var pendingButton: Int? = null
    private var moved = 0f
    private var finished = false

    fun onEvent(event: InputEvent): Boolean {
        val device = event.device ?: return false
        if (finished || !accepts(device)) return false
        when (event) {
            is KeyEvent -> key(event, device)
            is MotionEvent -> motion(event, device)
        }
        return true
    }

    private fun accepts(device: InputDevice): Boolean {
        val m = managed()
        return if (m != null && m.hasInputIdentity) {
            m.matchesInput(device.name, device.vendorId, device.productId)
        } else {
            device.isExternal && !device.isVirtual
        }
    }

    private fun key(event: KeyEvent, device: InputDevice) {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) pendingKey = event.keyCode
            KeyEvent.ACTION_UP -> if (pendingKey == event.keyCode) finish(InputKind.KEY, event.keyCode, device)
        }
    }

    private fun motion(event: MotionEvent, device: InputDevice) {
        when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> MotionCode.ofScroll(
                event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
            )?.let { finish(InputKind.MOTION, it, device) }
            MotionEvent.ACTION_BUTTON_PRESS -> pendingButton = MotionCode.ofButton(event.actionButton)
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                val code = MotionCode.ofButton(event.actionButton)
                if (code != null && code == pendingButton) finish(InputKind.MOTION, code, device)
            }
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                moved += abs(event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)) + abs(event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y))
                if (moved >= MOVE_PX) finish(InputKind.MOTION, MotionCode.MOUSE_MOVE, device)
            }
        }
    }

    private fun finish(kind: InputKind, code: Int, device: InputDevice) {
        finished = true
        onCaptured(kind, code, device)
    }

    private companion object {
        const val MOVE_PX = 300f
    }
}
