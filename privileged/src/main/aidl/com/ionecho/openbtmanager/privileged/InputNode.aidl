package com.ionecho.openbtmanager.privileged;

/** One /dev/input/eventN node. */
parcelable InputNode {
    String path;
    String name;
    int vendor;
    int product;
}
