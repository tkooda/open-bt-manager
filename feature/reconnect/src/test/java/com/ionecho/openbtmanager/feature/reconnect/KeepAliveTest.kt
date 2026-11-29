package com.ionecho.openbtmanager.feature.reconnect

import com.ionecho.openbtmanager.core.bluetooth.BtEvent
import com.ionecho.openbtmanager.core.bluetooth.FakeBluetoothRepository
import com.ionecho.openbtmanager.core.data.ManagedDevice
import com.ionecho.openbtmanager.core.data.ReconnectMode
import com.ionecho.openbtmanager.core.data.Transport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeepAliveTest {
    private class Named(override val name: String) : ReconnectStrategy {
        val attempts = mutableListOf<Long>()
        var clock: () -> Long = { 0L }
        override suspend fun attempt(device: ManagedDevice, attempt: Int, interactive: Boolean): Outcome {
            attempts += clock()
            return Outcome.PENDING
        }
    }

    private fun device(
        transport: Transport = Transport.LE,
        mode: ReconnectMode = ReconnectMode.NOTIFY,
        keepAlive: Int = 5,
        managed: Boolean = true,
        manualAt: Long? = null,
    ) = ManagedDevice(
        ADDR, displayName = "Pad", transport = transport, managed = managed,
        reconnectMode = mode, keepAlive = keepAlive, manualDisconnectAt = manualAt,
    )

    @Test
    fun holdsWhileConnectedAndEndsWithReason() = runTest {
        val devices = MutableStateFlow(listOf(device(mode = ReconnectMode.OFF)))
        val connected = MutableStateFlow(emptySet<String>())
        val held = mutableListOf<String>()
        val ended = mutableListOf<Pair<String, Boolean>>()
        val logs = mutableListOf<String>()
        KeepAliveController(
            devices, connected, backgroundScope, { _, d, _ -> logs += d },
            hold = { held += it.address }, unhold = { a, c -> ended += a to c }, clock = { 1_000_000L },
        ).start()
        runCurrent()
        assertTrue(held.isEmpty())

        connected.value = setOf(ADDR)
        runCurrent()
        assertEquals(listOf(ADDR), held)

        connected.value = emptySet()
        runCurrent()
        assertEquals(listOf(ADDR to true), ended)
        assertTrue(logs.last().endsWith("link down"))

        connected.value = setOf(ADDR)
        runCurrent()
        devices.value = listOf(device(mode = ReconnectMode.AUTO, keepAlive = 0))
        runCurrent()
        assertEquals(ADDR to false, ended.last())
        assertTrue(logs.last().endsWith("keep-alive off"))
    }

    @Test
    fun holdsAgainEveryIntervalAndNeverWhenOff() = runTest {
        val devices = MutableStateFlow(listOf(device(keepAlive = 5)))
        val connected = MutableStateFlow(setOf(ADDR))
        val tick = MutableSharedFlow<Unit>(replay = 1).also { it.tryEmit(Unit) }
        var now = 0L
        var holds = 0
        KeepAliveController(
            devices, connected, backgroundScope, { _, _, _ -> },
            hold = { holds++ }, unhold = { _, _ -> }, clock = { now }, tick = tick,
        ).start()
        runCurrent()
        assertEquals(1, holds)

        now = 4 * 60_000L
        tick.tryEmit(Unit)
        runCurrent()
        assertEquals(1, holds)

        now = 5 * 60_000L
        tick.tryEmit(Unit)
        runCurrent()
        assertEquals(2, holds)

        devices.value = listOf(device(keepAlive = 0))
        runCurrent()
        now = 60 * 60_000L
        tick.tryEmit(Unit)
        runCurrent()
        assertEquals(2, holds)
    }

    @Test
    fun noHoldForClassicOrDuringManualHold() {
        assertTrue(holdsLink(device(), 0))
        assertTrue(holdsLink(device(transport = Transport.DUAL), 0))
        assertEquals(false, holdsLink(device(transport = Transport.CLASSIC), 0))
        assertEquals(false, holdsLink(device(managed = false), 0))
        assertEquals(false, holdsLink(device(keepAlive = 0), 0))
        assertEquals(false, holdsLink(device(manualAt = 1_000), 2_000))
        assertTrue(holdsLink(device(manualAt = 1_000), 1_000 + ReconnectEngine.HOLD_MS))
    }

    @Test
    fun chooserUsesPrivilegedAfterAclDropWithKeepAlive() {
        val gatt = Named("gatt")
        val notify = Named("notify")
        val privileged = Named("priv")
        val chooser = StrategyChooser(gatt, notify, privileged) { true }
        val classic = device(transport = Transport.CLASSIC)
        assertSame(privileged, chooser.choose(classic, Trigger.ACL_DISCONNECTED, false).strategy)
        assertSame(notify, chooser.choose(classic.copy(keepAlive = 0), Trigger.ACL_DISCONNECTED, false).strategy)
        assertNull(chooser.choose(classic, Trigger.BOOT, false).strategy)
    }

    @Test
    fun engineReconnectsClassicAtOnceEvenInModeOff() = runTest {
        val bt = FakeBluetoothRepository()
        val dao = FakeManagedDeviceDao()
        val privileged = Named("priv").also { s -> s.clock = { testScheduler.currentTime } }
        val logs = mutableListOf<String>()
        val engine = ReconnectEngine(
            bluetooth = bt,
            devices = dao,
            chooser = StrategyChooser(Named("gatt"), Named("notify"), privileged) { true },
            scope = backgroundScope,
            log = { type, detail, _ -> logs += "$type: $detail" },
            clock = { testScheduler.currentTime },
        )
        engine.start()
        dao.upsert(device(transport = Transport.CLASSIC, mode = ReconnectMode.OFF))
        runCurrent()
        bt.emit(BtEvent.AclDisconnected(ADDR))
        runCurrent()
        assertEquals(listOf(0L), privileged.attempts)
        assertTrue(logs.any { it.startsWith("keep_alive") })
    }

    @Test
    fun engineSkipsKeepAliveAfterManualDisconnect() = runTest {
        val bt = FakeBluetoothRepository()
        val dao = FakeManagedDeviceDao()
        val privileged = Named("priv")
        val engine = ReconnectEngine(
            bluetooth = bt,
            devices = dao,
            chooser = StrategyChooser(Named("gatt"), Named("notify"), privileged) { true },
            scope = backgroundScope,
            log = { _, _, _ -> },
            clock = { 10_000L },
        )
        dao.upsert(device(transport = Transport.CLASSIC, manualAt = 5_000L))
        engine.trigger(Trigger.ACL_DISCONNECTED, ADDR)
        runCurrent()
        assertTrue(privileged.attempts.isEmpty())
    }

    private companion object {
        const val ADDR = "AA:BB:CC:DD:EE:02"
    }
}
