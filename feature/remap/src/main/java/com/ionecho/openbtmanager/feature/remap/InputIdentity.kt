package com.ionecho.openbtmanager.feature.remap

import com.ionecho.openbtmanager.core.data.ManagedDevice

/** True once the device's InputDevice name has been learned. */
val ManagedDevice.hasInputIdentity: Boolean get() = inputDeviceName != null

/**
 * True when an InputDevice with this [name], [vendorId] and [productId] is this managed
 * device: the learned name must be equal, and learned non-zero ids must be equal too.
 */
fun ManagedDevice.matchesInput(name: String?, vendorId: Int, productId: Int): Boolean {
    val learned = inputDeviceName ?: return false
    if (name != learned) return false
    if (this.vendorId != null && this.vendorId != 0 && this.vendorId != vendorId) return false
    if (this.productId != null && this.productId != 0 && this.productId != productId) return false
    return true
}
