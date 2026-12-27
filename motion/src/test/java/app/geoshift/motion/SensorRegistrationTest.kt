package app.geoshift.motion

import org.junit.Assert.*
import org.junit.Test

class SensorRegistrationTest {
    @Test fun onlyNewHandleIsTrackedEvenWhenHandlesAreReused() {
        assertEquals(0, addedHandle(emptySet(), setOf(0)))
        assertEquals(19, addedHandle(setOf(5, 400), setOf(400, 19, 5)))
        assertEquals(5, addedHandle(setOf(19), setOf(5, 19)))
    }

    @Test fun unchangedInvalidOrAmbiguousRegistrationsAreNotAssigned() {
        assertNull(addedHandle(setOf(3), setOf(3)))
        assertNull(addedHandle(setOf(3), emptySet()))
        assertNull(addedHandle(emptySet(), setOf(-1)))
        assertNull(addedHandle(setOf(3), setOf(3, 5, 7)))
    }
}
