package com.ionecho.openbtmanager.feature.remap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.ionecho.openbtmanager.core.data.RemapBinding
import com.ionecho.openbtmanager.privileged.PrivilegedBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Performs binding actions for the accessibility [service]. Every result is logged:
 * type, detail, address. Call on the main thread; [close] when the service goes away.
 */
class ActionRunner(
    private val service: AccessibilityService,
    private val privileged: PrivilegedBackend,
    private val canInjectKeys: () -> Boolean,
    private val scope: CoroutineScope,
    private val log: (String, String, String?) -> Unit,
) {
    private val audio = service.getSystemService(AudioManager::class.java)
    private val camera = service.getSystemService(CameraManager::class.java)
    private val torchOn = HashMap<String, Boolean>()
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchOn[cameraId] = enabled
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            torchOn.remove(cameraId)
        }
    }

    init {
        camera?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
    }

    fun close() {
        camera?.unregisterTorchCallback(torchCallback)
    }

    fun run(binding: RemapBinding) {
        val address = binding.deviceAddress
        val name = binding.actionType + (binding.actionArg?.let { " $it" } ?: "")
        val action = RemapAction.ofKey(binding.actionType)
        if (action == RemapAction.SEND_KEY) {
            sendKey(binding.actionArg, name, address)
            return
        }
        val result = try {
            perform(action, binding.actionArg, name, address)
        } catch (e: RuntimeException) {
            "error: ${e.javaClass.simpleName}: ${e.message}"
        }
        log("action", "$name: $result", address)
    }

    private fun perform(action: RemapAction?, arg: String?, name: String, address: String): String = when (action) {
        null -> "error: unknown action"
        RemapAction.NOTHING -> "ok: suppressed"
        RemapAction.PLAY_PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        RemapAction.NEXT -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
        RemapAction.PREVIOUS -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        RemapAction.VOLUME_UP -> volume(AudioManager.ADJUST_RAISE)
        RemapAction.VOLUME_DOWN -> volume(AudioManager.ADJUST_LOWER)
        RemapAction.BACK -> global(AccessibilityService.GLOBAL_ACTION_BACK)
        RemapAction.HOME -> global(AccessibilityService.GLOBAL_ACTION_HOME)
        RemapAction.RECENTS -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
        RemapAction.NOTIFICATIONS -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        RemapAction.QUICK_SETTINGS -> global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
        RemapAction.SCREENSHOT -> global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        RemapAction.LOCK_SCREEN -> global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        RemapAction.SWIPE_UP -> gesture(0.5f, 0.75f, 0.5f, 0.25f, SWIPE_MS, name, address)
        RemapAction.SWIPE_DOWN -> gesture(0.5f, 0.25f, 0.5f, 0.75f, SWIPE_MS, name, address)
        RemapAction.SWIPE_LEFT -> gesture(0.8f, 0.5f, 0.2f, 0.5f, SWIPE_MS, name, address)
        RemapAction.SWIPE_RIGHT -> gesture(0.2f, 0.5f, 0.8f, 0.5f, SWIPE_MS, name, address)
        RemapAction.TAP_CENTER -> gesture(0.5f, 0.5f, 0.5f, 0.5f, TAP_MS, name, address)
        RemapAction.LAUNCH_APP -> launch(arg)
        RemapAction.FLASHLIGHT -> torch()
        RemapAction.SEND_KEY -> "error: not handled here"
    }

    private fun media(code: Int): String {
        val audio = audio ?: return "error: no AudioManager"
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        return "ok: dispatched ${KeyEvent.keyCodeToString(code)}"
    }

    private fun volume(direction: Int): String {
        val audio = audio ?: return "error: no AudioManager"
        audio.adjustSuggestedStreamVolume(direction, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
        return "ok: adjusted suggested stream"
    }

    private fun global(id: Int): String =
        if (service.performGlobalAction(id)) "ok" else "error: performGlobalAction($id) returned false"

    private fun gesture(x0: Float, y0: Float, x1: Float, y1: Float, durationMs: Long, name: String, address: String): String {
        val metrics = service.resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val path = Path().apply {
            moveTo(x0 * w, y0 * h)
            if (x0 != x1 || y0 != y1) lineTo(x1 * w, y1 * h)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                log("action", "$name: gesture completed", address)
            }

            override fun onCancelled(gestureDescription: GestureDescription) {
                log("action", "$name: error: gesture cancelled", address)
            }
        }
        return if (service.dispatchGesture(gesture, callback, null)) {
            "ok: gesture dispatched on ${w}x$h"
        } else {
            "error: dispatchGesture returned false"
        }
    }

    private fun launch(pkg: String?): String {
        if (pkg == null) return "error: no app chosen"
        val intent = service.packageManager.getLaunchIntentForPackage(pkg) ?: return "error: no launch intent for $pkg"
        service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "ok: started $pkg"
    }

    private fun torch(): String {
        val camera = camera ?: return "error: no CameraManager"
        return try {
            val ids = camera.cameraIdList.filter {
                camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            val id = ids.firstOrNull {
                camera.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids.firstOrNull() ?: return "error: no camera with a flash"
            val on = torchOn[id] != true
            camera.setTorchMode(id, on)
            "ok: torch ${if (on) "on" else "off"} (camera $id)"
        } catch (e: CameraAccessException) {
            "error: CameraAccessException: ${e.message}"
        }
    }

    private fun sendKey(arg: String?, name: String, address: String) {
        val code = arg?.toIntOrNull()
        when {
            code == null -> log("action", "$name: error: no keycode chosen", address)
            !canInjectKeys() -> log("action", "$name: error: key injection not available", address)
            else -> scope.launch {
                val down = privileged.injectKey(code, KeyEvent.ACTION_DOWN, 0)
                val up = privileged.injectKey(code, KeyEvent.ACTION_UP, 0)
                log("action", "$name (${KeyEvent.keyCodeToString(code)}): down ${down.text}; up ${up.text}", address)
            }
        }
    }

    private companion object {
        const val SWIPE_MS = 250L
        const val TAP_MS = 50L
    }
}
