package com.ionecho.openbtmanager.privileged

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.io.File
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
    // Set once a creation path succeeds; a failed attempt is retried on the next use.
    @Volatile private var adapterOrNull: BluetoothAdapter? = null
    private val mainline: String by lazy { initMainline() }
    private val proxies = ConcurrentHashMap<Int, BluetoothProfile>()
    private val grabs = ConcurrentHashMap<String, Grab>()
    private val evdev: String by lazy {
        try {
            Evdev.load(packageContext?.applicationInfo?.nativeLibraryDir)
        } catch (e: Throwable) {
            "error: ${describe(e)}"
        }
    }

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
            Capability.READ_RAW_INPUT, Capability.GRAB_INPUT -> probeOpen()
            null -> "error: unknown capability $capability"
        }
    }

    override fun listInputDevices(): Array<InputNode> {
        requireEvdev()
        return eventNodes().mapNotNull { file ->
            val fd = Evdev.nativeOpen(file.path)
            if (fd < 0) return@mapNotNull null
            try {
                val id = Evdev.nativeId(fd)
                InputNode().apply {
                    path = file.path
                    name = Evdev.nativeName(fd).orEmpty()
                    vendor = id?.get(1) ?: 0
                    product = id?.get(2) ?: 0
                }
            } finally {
                Evdev.nativeClose(fd)
            }
        }.toTypedArray()
    }

    override fun grabInput(path: String, callback: IInputCallback): String = call {
        requireEvdev()
        requireEventNode(path)
        if (grabs.containsKey(path)) error("$path is already grabbed")
        val fd = Evdev.nativeOpen(path)
        if (fd < 0) error("open $path: errno ${-fd}")
        val grabbed = Evdev.nativeGrab(fd, true)
        if (grabbed < 0) {
            Evdev.nativeClose(fd)
            error("EVIOCGRAB $path: errno ${-grabbed}")
        }
        val name = Evdev.nativeName(fd)
        val grab = Grab(path, fd, callback)
        grabs[path] = grab
        try {
            callback.asBinder().linkToDeath(grab, 0)
        } catch (e: Throwable) {
            grabs.remove(path)
            Evdev.nativeGrab(fd, false)
            Evdev.nativeClose(fd)
            throw e
        }
        grab.start()
        "ok: grabbed $path ($name)"
    }

    override fun releaseInput(path: String): String = call {
        val grab = grabs[path] ?: error("$path is not grabbed")
        grab.stop()
        grab.join(RELEASE_WAIT_MS)
        "ok: released $path"
    }

    override fun probeGrab(path: String): String = call {
        requireEvdev()
        requireEventNode(path)
        if (grabs.containsKey(path)) return@call "ok: $path already grabbed by this service"
        val fd = Evdev.nativeOpen(path)
        if (fd < 0) error("open $path: errno ${-fd}")
        try {
            val grabbed = Evdev.nativeGrab(fd, true)
            if (grabbed < 0) error("EVIOCGRAB $path: errno ${-grabbed}")
            Evdev.nativeGrab(fd, false)
            "ok: EVIOCGRAB and release on $path"
        } finally {
            Evdev.nativeClose(fd)
        }
    }

    /** Opens the first input node read-only: shows that raw input can be read and grabbed. */
    private fun probeOpen(): String {
        requireEvdev()
        val nodes = eventNodes()
        if (nodes.isEmpty()) error("no $INPUT_DIR/event* nodes visible")
        val fd = Evdev.nativeOpen(nodes[0].path)
        if (fd < 0) error("open ${nodes[0].path}: errno ${-fd}")
        Evdev.nativeClose(fd)
        return "ok: opened ${nodes[0].path} read-only as uid 0"
    }

    private fun requireEvdev() {
        val uid = Process.myUid()
        if (uid != 0) error("needs uid 0, running as uid $uid")
        if (!evdev.startsWith("ok")) error("native library: $evdev")
    }

    private fun requireEventNode(path: String) {
        if (!EVENT_NODE.matches(path)) error("not an input event node: $path")
    }

    private fun eventNodes(): List<File> =
        File(INPUT_DIR).listFiles { f -> EVENT_NODE.matches(f.path) }.orEmpty()
            .sortedBy { it.name.removePrefix("event").toInt() }

    /** One exclusive grab. Its thread reads events until stopped, then releases and closes. */
    private inner class Grab(val path: String, val fd: Int, val callback: IInputCallback) : IBinder.DeathRecipient {
        @Volatile private var running = true
        private val reader = Thread(::loop, "grab-${path.substringAfterLast('/')}")

        fun start() = reader.start()

        fun stop() {
            running = false
        }

        fun join(ms: Long) = reader.join(ms)

        override fun binderDied() = stop()

        private fun loop() {
            val buffer = LongArray(EVENTS_PER_READ * 4)
            var reason: String? = null
            while (running) {
                val n = Evdev.nativeRead(fd, buffer, POLL_MS)
                if (n < 0) {
                    reason = if (n == -ENODEV) "device gone" else "read error errno ${-n}"
                    break
                }
                if (n == 0) continue
                try {
                    callback.onEvents(buffer.copyOf(n * 4))
                } catch (_: Throwable) {
                    // Callback process died; binderDied stops the loop too.
                    break
                }
            }
            Evdev.nativeGrab(fd, false)
            Evdev.nativeClose(fd)
            grabs.remove(path, this)
            try {
                callback.asBinder().unlinkToDeath(this, 0)
            } catch (_: Throwable) {
                // Already dead.
            }
            if (reason != null) {
                try {
                    callback.onClosed("$path: $reason")
                } catch (_: Throwable) {
                    // Callback process died.
                }
            }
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
        val a = adapter()
        return a.bondedDevices?.firstOrNull() ?: a.getRemoteDevice("00:00:00:00:00:00")
    }

    private fun device(address: String): BluetoothDevice {
        val a = adapter()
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
        val a = adapter()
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
     * The adapter is built from the wrapper's AttributionSource directly, since BluetoothManager
     * reads the AttributionSource of the ContextImpl behind any wrapper (hidden API, Android 12+).
     * Profile proxies and remote devices take the adapter's source. On Android 13+ createAdapter
     * needs the BluetoothServiceManager that ActivityThread.initializeMainlineModules sets in app
     * processes; app_process does not run it, so it is run here first.
     */
    @Synchronized
    private fun adapter(): BluetoothAdapter {
        adapterOrNull?.let { return it }
        val tried = mutableListOf("mainline $mainline")
        val ctx = context ?: error("no Bluetooth adapter: no context (${tried.joinToString("; ")})")
        val source = ctx.attributionSource
        val a = attempt(tried, "createAdapter") {
            BluetoothAdapter::class.java.getMethod("createAdapter", AttributionSource::class.java)
                .invoke(null, source) as BluetoothAdapter?
        } ?: attempt(tried, "BluetoothManager") {
            ctx.getSystemService(BluetoothManager::class.java)?.adapter
        } ?: attempt(tried, "constructor") {
            // BluetoothAdapter(IBluetoothManager, AttributionSource), package-private (12-16).
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, BLUETOOTH_MANAGER_SERVICE) as IBinder? ?: error("no $BLUETOOTH_MANAGER_SERVICE binder")
            val manager = Class.forName("android.bluetooth.IBluetoothManager\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val ctor = BluetoothAdapter::class.java.getDeclaredConstructor(
                Class.forName("android.bluetooth.IBluetoothManager"), AttributionSource::class.java,
            )
            ctor.isAccessible = true
            ctor.newInstance(manager, source)
        }
        val made = a ?: error("no Bluetooth adapter (${tried.joinToString("; ")})")
        adapterOrNull = made
        return made
    }

    /** Runs one creation path; records a null result or the error in [tried]. */
    private inline fun attempt(tried: MutableList<String>, name: String, block: () -> BluetoothAdapter?): BluetoothAdapter? =
        try {
            block().also { if (it == null) tried += "$name null" }
        } catch (e: Throwable) {
            tried += "$name ${describe(if (e is InvocationTargetException) e.targetException ?: e else e)}"
            null
        }

    /**
     * Sets BluetoothFrameworkInitializer's service manager (Android 13+) if no one has, through
     * ActivityThread.initializeMainlineModules, or directly when that stops early. Returns what
     * happened, for the error text.
     */
    private fun initMainline(): String {
        val init = try {
            Class.forName("android.bluetooth.BluetoothFrameworkInitializer")
        } catch (_: ClassNotFoundException) {
            return "not needed"
        }
        fun isSet() = init.getMethod("getBluetoothServiceManager").invoke(null) != null
        return try {
            if (isSet()) return "already set"
            val result = try {
                Class.forName("android.app.ActivityThread").getMethod("initializeMainlineModules").invoke(null)
                "initializeMainlineModules ok"
            } catch (e: Throwable) {
                "initializeMainlineModules ${describe(if (e is InvocationTargetException) e.targetException ?: e else e)}"
            }
            if (isSet()) return result
            val managerClass = Class.forName("android.os.BluetoothServiceManager")
            init.getMethod("setBluetoothServiceManager", managerClass).invoke(null, managerClass.getConstructor().newInstance())
            "$result, set directly"
        } catch (e: Throwable) {
            "error ${describe(if (e is InvocationTargetException) e.targetException ?: e else e)}"
        }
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

    /**
     * ActivityThread.getSystemContext().createPackageContext("com.android.shell"), wrapped so
     * its op package and AttributionSource name this uid's package. The package context keeps
     * the system context's op package ("android"), which app ops reject for uid 2000.
     */
    private fun shellContext(): Context? = try {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("currentActivityThread").invoke(null) ?: at.getMethod("systemMain").invoke(null)
        val system = at.getMethod("getSystemContext").invoke(thread) as Context
        ShellContext(system.createPackageContext(SHELL_PACKAGE, 0))
    } catch (_: Throwable) {
        null
    }

    private class ShellContext(base: Context) : ContextWrapper(base) {
        // App ops resolve uid 0 and 2000 to these package names.
        private val opPackage = if (Process.myUid() == 0) ROOT_PACKAGE else SHELL_PACKAGE

        override fun getPackageName(): String = SHELL_PACKAGE

        override fun getOpPackageName(): String = opPackage

        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(opPackage).build()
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
        const val ROOT_PACKAGE = "root"
        const val BLUETOOTH_MANAGER_SERVICE = "bluetooth_manager"
        const val PROXY_TIMEOUT_S = 5L
        const val INPUT_DIR = "/dev/input"
        val EVENT_NODE = Regex("/dev/input/event[0-9]+")
        const val EVENTS_PER_READ = 64
        const val POLL_MS = 250
        const val RELEASE_WAIT_MS = 1_000L
        const val ENODEV = 19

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
