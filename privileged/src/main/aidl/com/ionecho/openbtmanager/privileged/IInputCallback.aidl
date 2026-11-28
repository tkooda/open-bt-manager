package com.ionecho.openbtmanager.privileged;

/** Implemented in the app; receives events of one grabbed input node. */
oneway interface IInputCallback {
    /**
     * One batch of raw events, four longs each: time in microseconds on the
     * SystemClock.uptimeMillis clock, type, code, value. A frame (up to SYN_REPORT) may
     * span two batches.
     */
    void onEvents(in long[] events) = 1;

    /** The grab ended without releaseInput, e.g. the device went away. */
    void onClosed(String reason) = 2;
}
