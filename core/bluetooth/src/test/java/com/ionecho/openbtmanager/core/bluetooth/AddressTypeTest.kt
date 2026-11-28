package com.ionecho.openbtmanager.core.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressTypeTest {
    @Test
    fun classicAndDualArePublic() {
        assertEquals(AddressType.PUBLIC, addressTypeOf("C0:11:22:33:44:55", DeviceType.CLASSIC))
        assertEquals(AddressType.PUBLIC, addressTypeOf("40:11:22:33:44:55", DeviceType.DUAL))
    }

    @Test
    fun leUsesTopTwoBits() {
        assertEquals(AddressType.RANDOM_STATIC, addressTypeOf("C0:11:22:33:44:55", DeviceType.LE))
        assertEquals(AddressType.RANDOM_STATIC, addressTypeOf("ff:11:22:33:44:55", DeviceType.LE))
        assertEquals(AddressType.RANDOM_RESOLVABLE, addressTypeOf("7F:11:22:33:44:55", DeviceType.LE))
        assertEquals(AddressType.RANDOM_NON_RESOLVABLE, addressTypeOf("3F:11:22:33:44:55", DeviceType.LE))
        assertEquals(AddressType.PUBLIC, addressTypeOf("80:11:22:33:44:55", DeviceType.LE))
        assertEquals(AddressType.RANDOM_STATIC, addressTypeOf("C0:11:22:33:44:55", DeviceType.UNKNOWN))
    }

    @Test
    fun invalidIsUnknown() {
        assertEquals(AddressType.UNKNOWN, addressTypeOf("", DeviceType.LE))
        assertEquals(AddressType.UNKNOWN, addressTypeOf("C0:11:22:33:44", DeviceType.CLASSIC))
        assertEquals(AddressType.UNKNOWN, addressTypeOf("G0:11:22:33:44:55", DeviceType.LE))
    }
}
