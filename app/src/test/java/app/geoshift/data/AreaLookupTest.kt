package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.data.net.AreaLookup
import org.junit.Assert.*
import org.junit.Test

class AreaLookupTest {
    private val point = LatLon(20.0, 40.0)

    @Test fun cellsUseEncodedKeyBoundsAndNearestValidPrimary() {
        val result = AreaLookup.query(point, false, "", "a&b") { url, auth ->
            assertNull(auth)
            assertTrue(url.startsWith("https://opencellid.org/cell/getInArea?key=a%26b&"))
            val box = url.substringAfter("BBOX=").substringBefore("&").split(",").map { it.toDouble() }
            assertTrue(point.lat in box[0]..box[2] && point.lon in box[1]..box[3])
            """{"cells":[
              {"lat":20.003,"lon":40,"mcc":460,"mnc":1,"cellid":13,"radio":"UMTS","lac":2},
              {"lat":20,"lon":40,"mcc":460,"mnc":0,"cellid":42,"radio":"LTE","tac":4},
              {"lat":20,"lon":40,"mcc":460,"mnc":0,"cellid":42,"radio":"LTE","tac":4},
              {"lat":20,"lon":40,"mcc":460,"mnc":0,"cellid":-1,"radio":"LTE","tac":4},
              {"lat":22,"lon":40,"mcc":460,"mnc":1,"cellid":12,"radio":"GSM","lac":3}
            ]}"""
        }
        val cells = buildSimCells(result.cells, 35)
        assertEquals(listOf(42L, 13L), cells.map { it.cid })
        assertEquals("00", cells.first().mnc)
        assertEquals(listOf(true, false), cells.map { it.registered })
    }

    @Test fun wifiUsesHeaderOnlyAndFiltersInvalidAndDuplicateRecords() {
        val result = AreaLookup.query(point, true, "user", "secret") { url, auth ->
            assertTrue(url.startsWith("https://api.wigle.net/api/v2/network/search?"))
            assertFalse(url.contains("secret"))
            assertEquals("Basic dXNlcjpzZWNyZXQ=", auth)
            """{"success":true,"results":[
             {"trilat":20,"trilong":40,"ssid":"lab","netid":"AA:BB:CC:DD:EE:FF","frequency":5180},
             {"trilat":20,"trilong":40,"netid":"aa:bb:cc:dd:ee:ff"},
             {"trilat":20,"trilong":40,"netid":"bad"}
            ]}"""
        }
        assertEquals(5180, buildSimWifiScan(result.wifi).single().frequency)
    }

    @Test fun unsupportedNrDoesNotDisplaceLtePrimaryOnAndroidNine() {
        val result = AreaLookup.query(point, false, "", "key", 28) { _, _ ->
            """{"cells":[
            {"lat":20,"lon":40,"mcc":460,"mnc":0,"cellid":1,"radio":"NR","tac":1},
            {"lat":20.001,"lon":40,"mcc":460,"mnc":0,"cellid":2,"radio":"LTE","tac":2}]}"""
        }
        assertTrue(result.cells.single().registered)
        assertEquals("LTE", result.cells.single().type)
    }

    @Test fun emptyResponseAndServiceErrorsStayDistinct() {
        assertTrue(AreaLookup.query(point, false, "", "key") { _, _ -> """{"cells":[]}""" }.cells.isEmpty())
        for (wifi in listOf(false, true)) {
            val error = runCatching { AreaLookup.query(point, wifi, "name", "secret") { _, _ ->
                """{"success":false,"error":"secret","results":[],"cells":[]}"""
            } }.exceptionOrNull()
            assertTrue(error is UserError)
            assertFalse(error!!.message.orEmpty().contains("secret"))
        }
    }
}
