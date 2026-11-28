package com.ionecho.openbtmanager.remap

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.ionecho.openbtmanager.AppContainer
import com.ionecho.openbtmanager.OpenBtManagerApp
import com.ionecho.openbtmanager.feature.remap.ActionRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Filters key events from managed devices and runs their button actions. Idle (no key
 * filter, no window events) while no managed device has an enabled binding.
 */
class RemapAccessibilityService : AccessibilityService() {
    private val container: AppContainer get() = (application as OpenBtManagerApp).container
    private var runner: ActionRunner? = null
    private var job: Job? = null

    override fun onServiceConnected() {
        val c = container
        val runner = ActionRunner(this, c.privileged, { c.capabilities.capabilities.value.canInjectKeys }, c.appScope, c.remapLog)
        this.runner = runner
        c.remapper.attach(runner)
        c.remapLog("service", "accessibility service connected", null)
        job = c.appScope.launch(Dispatchers.Main) {
            c.remapper.active.collect { setActive(it) }
        }
    }

    private fun setActive(active: Boolean) {
        val info = serviceInfo ?: return
        info.flags = if (active) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        }
        info.eventTypes = if (active) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        serviceInfo = info
        container.remapLog("service", if (active) "key filter on" else "idle: no enabled bindings", null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        event.packageName?.toString()?.let { container.remapper.foregroundPackage = it }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = container.remapper.onKeyEvent(event)

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        job?.cancel()
        container.remapper.detach()
        runner?.close()
        runner = null
        container.remapLog("service", "accessibility service stopped", null)
        super.onDestroy()
    }
}
