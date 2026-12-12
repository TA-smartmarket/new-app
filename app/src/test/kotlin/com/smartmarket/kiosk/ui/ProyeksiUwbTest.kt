package com.smartmarket.kiosk.ui

import org.junit.Assert.*
import org.junit.Test

class ProyeksiUwbTest {
    @Test fun originAndYAxisAreApplied() {
        assertEquals(2f to 6f, proyeksiUwb(12f, 23f, 6f, 9f, 10f, 20f))
        assertEquals(0f to 9f, proyeksiUwb(10f, 20f, 6f, 9f, 10f, 20f))
    }
    @Test fun invalidOrOutOfBoundsCoordinatesAreRejected() {
        assertNull(proyeksiUwb(17f, 23f, 6f, 9f, 10f, 20f))
        assertNull(proyeksiUwb(Float.NaN, 0f, 6f, 9f, 0f, 0f))
        assertNull(proyeksiUwb(0f, 0f, 0f, 9f, 0f, 0f))
    }
}
