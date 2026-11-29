package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.bluetooth.AdapterState
import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.bluetooth.FakeBluetoothRepository
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectEngineTest {
    private class FakeStrategy(override val name: String, private val clock: () -> Long) : ReconnectStrategy {
        var outcome = Outcome.PENDING
        val attempts = mutableListOf<Pair<Long, Int>>()
        val released = mutableListOf<String>()
        var interactive: Boolean? = null

        override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome {
            attempts += clock() to attempt
            this.interactive = interactive
            return outcome
        }

        override fun release(address: String) {
            released += address
        }
    }

    private class Harness(scope: TestScope) {
        val clock = { scope.testScheduler.currentTime }
        val bt = FakeBluetoothRepository()
        val dao = FakeManagedDeviceDao()
        val gatt = FakeStrategy("gatt", clock)
        val notify = FakeStrategy("notify", clock)
        val gaveUp = mutableListOf<String>()
        val connected = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val engine = ReconnectEngine(
            bluetooth = bt,
            devices = dao,
            chooser = StrategyChooser(gatt, notify),
            scope = scope.backgroundScope,
            log = { type, detail, _ -> logs += "$type: $detail" },
            onGiveUp = { gaveUp += it.address },
            onConnected = { connected += it },
            clock = clock,
        )
    }

    private fun device(
        transport: Transport = Transport.LE,
        mode: ReconnectMode = ReconnectMode.AUTO,
        managed: Boolean = true,
    ) = ManagedDevice(ADDR, displayName = "Pad", transport = transport, managed = managed, reconnectMode = mode)

    @Test
    fun backoffSequenceThenGiveUp() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        settle()
        assertEquals(listOf(0L to 1, 2_000L to 2, 7_000L to 3, 22_000L to 4), h.gatt.attempts)
        assertEquals(listOf(ADDR), h.gaveUp)
        assertTrue(h.logs.any { it.startsWith("give_up") })
    }

    @Test
    fun reportsDeviceWhenItConnects() = runTest {
        val h = Harness(this)
        h.engine.start()
        settle()
        h.bt.connectedAddresses.value = setOf(ADDR)
        settle()
        h.bt.connectedAddresses.value = setOf(ADDR, "11:22:33:44:55:66")
        settle()
        assertEquals(listOf(ADDR, "11:22:33:44:55:66"), h.connected)
    }

    @Test
    fun stopsWhenConnected() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        advanceTimeBy(1_000)
        h.bt.connectedAddresses.value = setOf(ADDR)
        settle()
        assertEquals(1, h.gatt.attempts.size)
        assertTrue(h.gaveUp.isEmpty())
        assertTrue(h.logs.any { it.startsWith("success") })
    }

    @Test
    fun neverRunsWhileConnected() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.bt.connectedAddresses.value = setOf(ADDR)
        h.engine.trigger(Trigger.ACL_DISCONNECTED, ADDR)
        h.engine.userConnect(ADDR, null)
        settle()
        assertTrue(h.gatt.attempts.isEmpty())
    }

    @Test
    fun respectsManualDisconnectHold() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.userDisconnect(ADDR, Transport.LE)
        runCurrent()
        assertEquals(0L, h.dao.get(ADDR)?.manualDisconnectAt)
        assertEquals(listOf(ADDR), h.gatt.released)

        advanceTimeBy(60_000)
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        runCurrent()
        assertTrue(h.gatt.attempts.isEmpty())

        advanceTimeBy(ReconnectEngine.HOLD_MS)
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        runCurrent()
        assertEquals(1, h.gatt.attempts.size)
    }

    @Test
    fun userConnectClearsHold() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.userDisconnect(ADDR, Transport.LE)
        runCurrent()
        h.engine.userConnect(ADDR, null)
        runCurrent()
        assertEquals(1, h.gatt.attempts.size)
        assertNull(h.dao.get(ADDR)?.manualDisconnectAt)
    }

    @Test
    fun offModeIgnored() = runTest {
        val h = Harness(this)
        h.dao.upsert(device(mode = ReconnectMode.OFF))
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        h.engine.triggerAll(Trigger.BOOT)
        settle()
        assertTrue(h.gatt.attempts.isEmpty() && h.notify.attempts.isEmpty())
        assertTrue(h.logs.any { it.contains("reconnect mode OFF") })
    }

    @Test
    fun unmanagedIgnoredButUserConnectWorks() = runTest {
        val h = Harness(this)
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        runCurrent()
        assertTrue(h.gatt.attempts.isEmpty())
        h.engine.userConnect(ADDR, device(managed = false, mode = ReconnectMode.OFF))
        runCurrent()
        assertEquals(1, h.gatt.attempts.size)
    }

    @Test
    fun aclDisconnectAndBluetoothOnTrigger() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.start()
        runCurrent()
        h.bt.emit(BtEvent.AclDisconnected(ADDR))
        runCurrent()
        assertEquals(1, h.gatt.attempts.size)
        settle()

        h.bt.emit(BtEvent.AdapterStateChanged(AdapterState.ON))
        runCurrent()
        assertEquals(5, h.gatt.attempts.size)
        assertTrue(h.logs.any { it.startsWith("trigger: BT_ON") })
    }

    @Test
    fun duplicateTriggerWhileRunningIgnored() = runTest {
        val h = Harness(this)
        h.dao.upsert(device())
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        runCurrent()
        h.engine.trigger(Trigger.BT_ON, ADDR)
        advanceTimeBy(1_000)
        assertEquals(1, h.gatt.attempts.size)
        assertTrue(h.logs.any { it.contains("already running") })
    }

    @Test
    fun classicUsesNotifyAndStopsWhenHandedToUser() = runTest {
        val h = Harness(this)
        h.notify.outcome = Outcome.HANDED_TO_USER
        h.dao.upsert(device(transport = Transport.CLASSIC, mode = ReconnectMode.NOTIFY))
        h.engine.triggerAll(Trigger.BOOT)
        settle()
        assertTrue(h.notify.attempts.isEmpty())
        h.engine.trigger(Trigger.ACL_DISCONNECTED, ADDR)
        settle()
        assertEquals(1, h.notify.attempts.size)
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        settle()
        assertEquals(2, h.notify.attempts.size)
        assertEquals(false, h.notify.interactive)
        assertTrue(h.gatt.attempts.isEmpty())
        assertTrue(h.gaveUp.isEmpty())

        h.engine.userConnect(ADDR, null)
        settle()
        assertEquals(true, h.notify.interactive)
    }

    @Test
    fun leNotifyModeUsesNotifyButUserConnectUsesGatt() = runTest {
        val h = Harness(this)
        h.notify.outcome = Outcome.HANDED_TO_USER
        h.dao.upsert(device(mode = ReconnectMode.NOTIFY))
        h.engine.trigger(Trigger.PRESENCE_APPEARED, ADDR)
        runCurrent()
        assertEquals(1, h.notify.attempts.size)
        h.engine.userConnect(ADDR, null)
        runCurrent()
        assertEquals(1, h.gatt.attempts.size)
    }

    /** Runs past the whole backoff. advanceUntilIdle does not wait for backgroundScope work. */
    private fun TestScope.settle() {
        advanceTimeBy(100_000)
        runCurrent()
    }

    private companion object {
        const val ADDR = "AA:BB:CC:DD:EE:01"
    }
}
