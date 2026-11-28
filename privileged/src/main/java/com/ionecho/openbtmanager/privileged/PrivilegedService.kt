package com.ionecho.openbtmanager.privileged

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Shizuku user service. Shizuku starts it with app_process as shell (uid 2000) or root
 * (uid 0) and hands over a package context of the app (Shizuku 13+), or calls the no-arg
 * constructor on older servers. It never runs inside the app process.
 *
 * Bluetooth calls go through the public profile proxies, with the system API methods looked
 * up by reflection. The adapter is created from a context whose package is com.android.shell,
 * so the AttributionSource the Bluetooth stack checks carries this process's uid and a package
 * that resolves to it (app ops map uid 0 and 2000 to "root" and "com.android.shell").
 *
 * Written against the Android 12 to 16 framework sources; not verified on a device.
 */
@SuppressLint("MissingPermission", "PrivateApi", "DiscouragedPrivateApi")
class PrivilegedService @JvmOverloads constructor(private val packageContext: Context? = null) :
    IPrivilegedService.Stub() {

    private val bypass: String = try {
        // API 28+: lets reflection reach hidden members in this process.
        HiddenApiBypass.addHiddenApiExemptions("")
        "ok"
    } catch (e: Throwable) {
        describe(e)
    }
    private val context: Context? by lazy { shellContext() ?: packageContext }
    private val adapter: BluetoothAdapter? by lazy {
        context?.getSystemService(BluetoothManager::class.java)?.adapter
    }
    private val proxies = ConcurrentHashMap<Int, BluetoothProfile>()

    override fun destroy() {
        exitProcess(0)
    }

    override fun connectProfile(profile: Int, address: String): String = call {
        // connect(BluetoothDevice): system API on HidHost, A2dp and Headset (Android 12-16).
        val ok = invokeOnProxy(profile, "connect", device(address))
        "ok: ${profileName(profile)}.connect returned $ok"
    }

    override fun disconnectProfile(profile: Int, address: String): String = call {
        // disconnect(BluetoothDevice): system API on HidHost, A2dp and Headset (Android 12-16).
        val ok = invokeOnProxy(profile, "disconnect", device(address))
        "ok: ${profileName(profile)}.disconnect returned $ok"
    }

    override fun setConnectionPolicy(profile: Int, address: String, policy: Int): String = call {
        // setConnectionPolicy(BluetoothDevice, int): system API since Android 11. setPriority is
        // the older hidden name, kept as a fallback for builds that still carry it.
        val proxy = proxy(profile)
        val method = findMethod(proxy.javaClass, "setConnectionPolicy", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)
            ?: findMethod(proxy.javaClass, "setPriority", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)
            ?: error("no setConnectionPolicy or setPriority on ${proxy.javaClass.name}")
        val ok = unwrap { method.invoke(proxy, device(address), policy) }
        "ok: ${profileName(profile)}.${method.name}($policy) returned $ok"
    }

    override fun getBatteryLevel(address: String): String = call {
        // BluetoothDevice.getBatteryLevel(): hidden on Android 12, system API from Android 13.
        // Returns the value the stack cached from HFP/AVRCP/HID reports; no radio traffic.
        "ok ${batteryLevel(device(address))}"
    }

    override fun injectKey(keyCode: Int, action: Int, metaState: Int): String = call {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(
            now, now, action, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD,
        )
        val (manager, where) = inputManager()
        // injectInputEvent(InputEvent, int mode), mode 0 = INJECT_INPUT_EVENT_MODE_ASYNC.
        val method = findMethod(manager.javaClass, "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType!!)
            ?: error("no injectInputEvent on ${manager.javaClass.name}")
        val ok = unwrap { method.invoke(manager, event, 0) }
        "ok: $where.injectInputEvent(key=$keyCode action=$action meta=$metaState) returned $ok"
    }

    override fun dumpBluetooth(): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(name = "dump-bluetooth") {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                try {
                    val process = ProcessBuilder("dumpsys", "bluetooth_manager").redirectErrorStream(true).start()
                    process.inputStream.use { it.copyTo(out) }
                    val code = process.waitFor()
                    if (code != 0) out.write("\nerror: dumpsys exited with $code\n".toByteArray())
                } catch (e: Throwable) {
                    try {
                        out.write("error: ${describe(e)}\n".toByteArray())
                    } catch (_: Throwable) {
                        // Reader went away.
                    }
                }
            }
        }
        return read
    }

    override fun probe(capability: String): String = call {
        val uid = Process.myUid()
        when (Capability.ofKey(capability)) {
            Capability.CONNECT_HID_HOST -> probeProfile(ProfileId.HID_HOST)
            Capability.CONNECT_A2DP -> probeProfile(ProfileId.A2DP)
            Capability.CONNECT_HEADSET -> probeProfile(ProfileId.HEADSET)
            Capability.INJECT_KEYS -> {
                inputManager()
                checkPermission("android.permission.INJECT_EVENTS")
            }
            Capability.READ_SYSTEM_BATTERY -> "ok: getBatteryLevel returned ${batteryLevel(sampleDevice())}"
            Capability.DUMP_BLUETOOTH -> checkPermission("android.permission.DUMP")
            Capability.READ_RAW_INPUT, Capability.GRAB_INPUT ->
                if (uid == 0) "ok: uid 0" else "error: needs uid 0, running as uid $uid"
            null -> "error: unknown capability $capability"
        }
    }

    /** getConnectionPolicy(BluetoothDevice) needs BLUETOOTH_PRIVILEGED, like connect. */
    private fun probeProfile(profile: Int): String {
        val policy = invokeOnProxy(profile, "getConnectionPolicy", sampleDevice())
        return "ok: ${profileName(profile)}.getConnectionPolicy returned $policy (uid ${Process.myUid()}, bypass $bypass)"
    }

    private fun checkPermission(permission: String): String {
        val ctx = context ?: error("no context")
        val granted = ctx.checkPermission(permission, Process.myPid(), Process.myUid()) == PackageManager.PERMISSION_GRANTED
        return if (granted) "ok: $permission granted to uid ${Process.myUid()}" else "error: $permission not granted to uid ${Process.myUid()}"
    }

    /** A bonded device when there is one; the call only needs a device object. */
    private fun sampleDevice(): BluetoothDevice {
        val a = adapter ?: error("no Bluetooth adapter")
        return a.bondedDevices?.firstOrNull() ?: a.getRemoteDevice("00:00:00:00:00:00")
    }

    private fun device(address: String): BluetoothDevice {
        val a = adapter ?: error("no Bluetooth adapter")
        return a.getRemoteDevice(address)
    }

    private fun batteryLevel(device: BluetoothDevice): Any? {
        val method = findMethod(BluetoothDevice::class.java, "getBatteryLevel") ?: error("no BluetoothDevice.getBatteryLevel")
        return unwrap { method.invoke(device) }
    }

    private fun invokeOnProxy(profile: Int, name: String, device: BluetoothDevice): Any? {
        val proxy = proxy(profile)
        val method = findMethod(proxy.javaClass, name, BluetoothDevice::class.java)
            ?: error("no $name(BluetoothDevice) on ${proxy.javaClass.name}")
        return unwrap { method.invoke(proxy, device) }
    }

    /**
     * Profile proxy from BluetoothAdapter.getProfileProxy. Android 12 and 13 bind through
     * IBluetoothManager.bindBluetoothProfileService; Android 14+ asks the adapter binder. Both
     * deliver the callback on the main looper, which Shizuku keeps running in this process.
     */
    private fun proxy(profile: Int): BluetoothProfile {
        proxies[profile]?.let { return it }
        val a = adapter ?: error("no Bluetooth adapter")
        val ctx = context ?: error("no context")
        val latch = CountDownLatch(1)
        var got: BluetoothProfile? = null
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                got = proxy
                proxies[profile] = proxy
                latch.countDown()
            }

            override fun onServiceDisconnected(p: Int) {
                proxies.remove(profile)
            }
        }
        if (!a.getProfileProxy(ctx, listener, profile)) error("getProfileProxy(${profileName(profile)}) returned false")
        if (!latch.await(PROXY_TIMEOUT_S, TimeUnit.SECONDS)) error("no ${profileName(profile)} proxy after ${PROXY_TIMEOUT_S}s")
        return got ?: error("${profileName(profile)} proxy is null")
    }

    /**
     * InputManagerGlobal (Android 14+) or InputManager.getInstance (Android 12 and 13), both
     * hidden. Either has injectInputEvent(InputEvent, int).
     */
    private fun inputManager(): Pair<Any, String> {
        try {
            val global = Class.forName("android.hardware.input.InputManagerGlobal")
            val instance = global.getMethod("getInstance").invoke(null)
            if (instance != null) return instance to "InputManagerGlobal"
        } catch (_: ReflectiveOperationException) {
            // Below Android 14.
        }
        val manager = Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null)
            ?: error("InputManager.getInstance returned null")
        return manager to "InputManager"
    }

    /** ActivityThread.getSystemContext().createPackageContext("com.android.shell"). */
    private fun shellContext(): Context? = try {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("currentActivityThread").invoke(null) ?: at.getMethod("systemMain").invoke(null)
        val system = at.getMethod("getSystemContext").invoke(thread) as Context
        system.createPackageContext(SHELL_PACKAGE, 0)
    } catch (_: Throwable) {
        null
    }

    private inline fun call(block: () -> String): String = try {
        block()
    } catch (e: Throwable) {
        "error: ${describe(e)}"
    }

    private inline fun unwrap(block: () -> Any?): Any? = try {
        block()
    } catch (e: InvocationTargetException) {
        throw e.targetException ?: e
    }

    private companion object {
        const val SHELL_PACKAGE = "com.android.shell"
        const val PROXY_TIMEOUT_S = 5L

        fun findMethod(cls: Class<*>, name: String, vararg params: Class<*>): Method? = try {
            cls.getMethod(name, *params)
        } catch (_: NoSuchMethodException) {
            null
        }

        fun profileName(profile: Int) = when (profile) {
            ProfileId.HEADSET -> "Headset"
            ProfileId.A2DP -> "A2dp"
            ProfileId.HID_HOST -> "HidHost"
            else -> "profile$profile"
        }

        fun describe(e: Throwable) = "${e.javaClass.simpleName}: ${e.message}"
    }
}
