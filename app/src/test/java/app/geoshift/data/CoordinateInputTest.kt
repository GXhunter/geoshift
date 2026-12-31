package app.geoshift.data

import app.geoshift.core.LatLon
import org.junit.Assert.*
import org.junit.Test

class CoordinateInputTest {
    @Test fun acceptsSignedLatitudeFirstAndCommonSeparators() {
        assertEquals(LatLon(-31.23, 121.47), parseCoordinatePair(" -31.23， 121.47 "))
        assertEquals(LatLon(90.0, -180.0), parseCoordinatePair("90 -180"))
        assertEquals(LatLon(0.0, 0.0), parseCoordinatePair("0,0"))
    }

    @Test fun invalidInputCannotBecomeAMapTarget() {
        for (text in listOf("", "31,", "NaN,0", "91,0", "0,-180.1", "121.47,31.23", "1,2,3")) {
            assertFalse(text, parseCoordinatePair(text)?.valid == true)
        }
    }
}
