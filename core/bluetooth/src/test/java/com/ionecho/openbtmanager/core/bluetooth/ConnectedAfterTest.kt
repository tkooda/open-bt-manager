package com.ionecho.openbtmanager.core.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectedAfterTest {
    private val a = "AA:BB:CC:DD:EE:01"
    private val b = "AA:BB:CC:DD:EE:02"

    @Test
    fun aclEventsAddAndRemove() {
        var set = connectedAfter(emptySet(), BtEvent.AclConnected(a))
        set = connectedAfter(set, BtEvent.AclConnected(b))
        assertEquals(setOf(a, b), set)
        assertEquals(setOf(b), connectedAfter(set, BtEvent.AclDisconnected(a)))
    }

    @Test
    fun adapterOffClearsAll() {
        assertEquals(emptySet<String>(), connectedAfter(setOf(a), BtEvent.AdapterStateChanged(AdapterState.TURNING_OFF)))
        assertEquals(setOf(a), connectedAfter(setOf(a), BtEvent.AdapterStateChanged(AdapterState.ON)))
    }

    @Test
    fun otherEventsKeepSet() {
        assertEquals(setOf(a), connectedAfter(setOf(a), BtEvent.BatteryLevelChanged(b, 50)))
    }
}
