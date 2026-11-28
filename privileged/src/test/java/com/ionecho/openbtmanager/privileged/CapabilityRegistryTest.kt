package com.ionecho.openbtmanager.privileged

import com.ionecho.openbtmanager.core.data.CapabilityProbe
import com.ionecho.openbtmanager.core.data.CapabilityProbeDao
import java.io.OutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CapabilityRegistryTest {
    private class FakeDao : CapabilityProbeDao {
        val rows = LinkedHashMap<Pair<String, String>, CapabilityProbe>()
        override fun observeFor(fingerprint: String): Flow<List<CapabilityProbe>> = flowOf(rows.values.filter { it.buildFingerprint == fingerprint })
        override suspend fun getFor(fingerprint: String) = rows.values.filter { it.buildFingerprint == fingerprint }
        override suspend fun upsert(probe: CapabilityProbe) {
            rows[probe.capability to probe.buildFingerprint] = probe
        }
        override suspend fun clear() = rows.clear()
    }

    private class FakeBackend(private val works: Set<Capability>, private val grabWorks: Boolean = true) : PrivilegedBackend {
        override val state = MutableStateFlow<BackendState>(BackendState.NotRunning)
        val probed = mutableListOf<Capability>()
        override fun start() = Unit
        override fun refresh() = Unit
        override fun requestPermission() = Unit
        private fun no() = PrivResult.error("fake")
        override suspend fun connectProfile(profile: Int, address: String) = no()
        override suspend fun disconnectProfile(profile: Int, address: String) = no()
        override suspend fun setConnectionPolicy(profile: Int, address: String, policy: Int) = no()
        override suspend fun getBatteryLevel(address: String) = no()
        override suspend fun injectKey(keyCode: Int, action: Int, metaState: Int) = no()
        override suspend fun dumpBluetooth(out: OutputStream) = no()
        override suspend fun probe(capability: Capability): PrivResult {
            probed += capability
            return if (capability in works) PrivResult(true, "ok") else no()
        }
        val grabProbed = mutableListOf<String>()
        override suspend fun listInputDevices(): Result<List<InputNode>> = Result.success(emptyList())
        override suspend fun grabInput(path: String, listener: InputListener) = no()
        override suspend fun releaseInput(path: String) = no()
        override suspend fun probeGrab(path: String): PrivResult {
            grabProbed += path
            return if (grabWorks) PrivResult(true, "ok") else no()
        }
    }

    private fun TestScope.registry(dao: FakeDao, backend: FakeBackend, fingerprint: String, grabPath: String? = null) =
        CapabilityRegistry(backend, dao, fingerprint, backgroundScope, { _, _ -> }, { grabPath }, clock = { 1L }).also {
            it.start()
            runCurrent()
        }

    @Test
    fun cachedRowsForThisBuildApplyOnceReady() = runTest {
        val dao = FakeDao()
        dao.upsert(CapabilityProbe("hid_host", "build-a", true, 0))
        val backend = FakeBackend(works = setOf(Capability.CONNECT_HID_HOST))
        val reg = registry(dao, backend, "build-a")
        assertEquals(true, reg.capabilities.value.results[Capability.CONNECT_HID_HOST])
        // Not usable while the backend is down.
        assertFalse(reg.capabilities.value.canConnectHidHost)
        assertTrue(backend.probed.isEmpty())
    }

    @Test
    fun rowsFromAnotherBuildAreIgnoredAndReplaced() = runTest {
        val dao = FakeDao()
        dao.upsert(CapabilityProbe("hid_host", "build-a", true, 0))
        dao.upsert(CapabilityProbe("a2dp", "build-a", true, 0))
        val backend = FakeBackend(works = setOf(Capability.CONNECT_A2DP))
        val reg = registry(dao, backend, "build-b")
        assertTrue(reg.capabilities.value.results.isEmpty())

        backend.state.value = BackendState.Ready(2000)
        runCurrent()

        assertEquals(Capability.entries.toList(), backend.probed)
        assertTrue(dao.rows.values.all { it.buildFingerprint == "build-b" })
        assertEquals(Capability.entries.size, dao.rows.size)
        val caps = reg.capabilities.value
        assertTrue(caps.canConnectA2dp)
        assertFalse(caps.canConnectHidHost)
        assertEquals(1, caps.tier)
    }

    @Test
    fun rawInputNeedsRoot() = runTest {
        val backend = FakeBackend(works = Capability.entries.toSet())
        val reg = registry(FakeDao(), backend, "x")
        backend.state.value = BackendState.Ready(2000)
        runCurrent()
        assertFalse(reg.capabilities.value.canGrabInput)
        assertFalse(reg.capabilities.value.canReadRawInput)
        backend.state.value = BackendState.Ready(0)
        runCurrent()
        assertTrue(reg.capabilities.value.canGrabInput)
        assertEquals(2, reg.capabilities.value.tier)
    }

    @Test
    fun grabProbeUsesConnectedManagedDeviceWhenThere() = runTest {
        val backend = FakeBackend(works = Capability.entries.toSet(), grabWorks = false)
        val reg = registry(FakeDao(), backend, "x", grabPath = "/dev/input/event7")
        backend.state.value = BackendState.Ready(0)
        runCurrent()
        assertEquals(listOf("/dev/input/event7"), backend.grabProbed)
        assertTrue(reg.capabilities.value.canReadRawInput)
        assertFalse(reg.capabilities.value.canGrabInput)
    }

    @Test
    fun grabProbeWithoutDeviceUsesOpenResult() = runTest {
        val backend = FakeBackend(works = Capability.entries.toSet(), grabWorks = false)
        val reg = registry(FakeDao(), backend, "x")
        backend.state.value = BackendState.Ready(0)
        runCurrent()
        assertTrue(backend.grabProbed.isEmpty())
        assertTrue(reg.capabilities.value.canGrabInput)
    }
}
