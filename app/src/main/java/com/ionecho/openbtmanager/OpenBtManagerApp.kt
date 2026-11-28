package com.ionecho.openbtmanager

import android.app.Application

class OpenBtManagerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.btEventCollector.start(container.appScope)
        container.notifier.ensureChannels()
        container.batteryNotifier.ensureChannel()
        container.privileged.start()
        container.capabilities.start()
        container.battery.start()
        container.reconnect.start()
        container.inputWatcher.start()
        container.coordinator.start()
        container.keepAlive.start()
        container.inputGrabber.start()
    }
}
