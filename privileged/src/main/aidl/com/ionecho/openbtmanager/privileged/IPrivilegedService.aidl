package com.ionecho.openbtmanager.privileged;

import com.ionecho.openbtmanager.privileged.IInputCallback;
import com.ionecho.openbtmanager.privileged.InputNode;

/**
 * Runs in the Shizuku user service process (uid 2000 for adb, uid 0 for root). Every call
 * catches its own errors and returns a line starting with "ok" or "error" that the app logs
 * as is.
 */
interface IPrivilegedService {
    /** Called by Shizuku when the service is unbound. The transaction code is fixed by Shizuku. */
    void destroy() = 16777114;

    /** profile is a BluetoothProfile id: 1 headset, 2 A2DP, 4 HID host. */
    String connectProfile(int profile, String address) = 1;

    String disconnectProfile(int profile, String address) = 2;

    /** policy is a BluetoothProfile.CONNECTION_POLICY_* value. */
    String setConnectionPolicy(int profile, String address, int policy) = 3;

    /** The level the Bluetooth stack already holds: "ok <percent>", "ok -1" when unknown. */
    String getBatteryLevel(String address) = 4;

    String injectKey(int keyCode, int action, int metaState) = 5;

    /** Read end of a pipe that carries "dumpsys bluetooth_manager" output. */
    ParcelFileDescriptor dumpBluetooth() = 6;

    /** Harmless call that shows whether capability works in this process. */
    String probe(String capability) = 7;

    /** Every /dev/input/eventN node this process can open. Needs uid 0. */
    InputNode[] listInputDevices() = 8;

    /**
     * Opens [path], takes an exclusive grab (EVIOCGRAB) and sends its events to [callback]
     * until releaseInput, the device going away, or the callback dying. Needs uid 0.
     */
    String grabInput(String path, IInputCallback callback) = 9;

    String releaseInput(String path) = 10;

    /** Grabs [path] and releases it at once; ok when this process already holds the grab. */
    String probeGrab(String path) = 11;
}
