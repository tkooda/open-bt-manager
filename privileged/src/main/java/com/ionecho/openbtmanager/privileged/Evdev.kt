package com.ionecho.openbtmanager.privileged

import android.annotation.SuppressLint

/**
 * JNI calls on /dev/input/eventN nodes. Load only in the privileged service process: the
 * app process cannot open these nodes. Errors are negative errno values.
 */
internal object Evdev {
    /** Loads the library once; [libraryDir] is the app's native library dir, a fallback path. */
    // The fallback path is this app's own extracted library dir, for class loaders without one.
    @SuppressLint("UnsafeDynamicallyLoadedCode")
    @Synchronized
    fun load(libraryDir: String?): String {
        loaded?.let { return it }
        val text = try {
            System.loadLibrary(LIBRARY)
            "ok"
        } catch (e: UnsatisfiedLinkError) {
            if (libraryDir == null) throw e
            System.load("$libraryDir/lib$LIBRARY.so")
            "ok: loaded from $libraryDir"
        }
        loaded = text
        return text
    }

    private var loaded: String? = null
    private const val LIBRARY = "obmevdev"

    /** Opens read-only and non-blocking; event times use CLOCK_MONOTONIC. Returns the fd. */
    @JvmStatic external fun nativeOpen(path: String): Int
    @JvmStatic external fun nativeGrab(fd: Int, grab: Boolean): Int
    @JvmStatic external fun nativeName(fd: Int): String?

    /** bustype, vendor, product, version. */
    @JvmStatic external fun nativeId(fd: Int): IntArray?

    /** Fills [out] with (time us, type, code, value) per event; returns the count, 0 on timeout. */
    @JvmStatic external fun nativeRead(fd: Int, out: LongArray, timeoutMs: Int): Int
    @JvmStatic external fun nativeClose(fd: Int)
}
