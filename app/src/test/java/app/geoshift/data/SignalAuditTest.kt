package app.geoshift.data

import app.geoshift.core.*
import app.geoshift.ui.components.formatEnvironmentDetails
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SignalAuditTest {
    private val lte = ScannedCell("LTE", "460", "01", 100, 8, 9, 1850, -93, true,
        bandwidthKhz = 20000, timingAdvance = 0, quality = CellQuality(-10, 125, -67, 0))

    @Test fun missingSignalIsNotStrongerThanARealMeasurement() {
        val missing = lte.copy(dbm = Int.MAX_VALUE)
        val other = lte.copy(cid = 102, dbm = -108)
        assertNull(missing.measuredDbm)
        assertEquals(102L, buildSimCells(listOf(missing, other), 35).first().cid)
        val text = formatEnvironmentDetails(EnvironmentRecord("a", "A", LatLon(0.0, 0.0), cells = listOf(missing)))
        assertTrue("信号强度未采集" in text)
        assertFalse("2147483647" in text || "-85 dBm" in text)
    }

    @Test fun complementaryReportsPreserveZeroAndDoNotMixRoles() {
        val strong = lte.copy(dbm = -87, timingAdvance = null, quality = CellQuality(cqi = 0))
        val weak = lte.copy(bandwidthKhz = null, quality = lte.quality!!.copy(cqi = 5))
        val result = consolidateCells(listOf(weak, strong)).single()
        assertEquals(lte.copy(dbm = -87), result)
        assertEquals(result.toSpec(), buildSimCells(listOf(weak, strong), 35).single())
        assertNull(consolidateCells(listOf(strong, weak.copy(registered = false))).single().timingAdvance)
        assertNull(consolidateCells(listOf(strong.copy(cid = null), weak.copy(cid = null))).single().timingAdvance)
    }

    @Test fun legacyOperatorCodesRetainMinimumWidths() {
        assertEquals("00", legacyNetworkCode(0, 2))
        assertEquals("01", legacyNetworkCode(1, 2))
        assertEquals("001", legacyNetworkCode(1, 3))
        assertEquals("123", legacyNetworkCode(123, 2))
        assertEquals("", legacyNetworkCode(Int.MAX_VALUE, 2))
    }

    @Test fun signalUnitsAndUnavailableValues() {
        assertEquals(120, CellQuality.lteSnrTenths(120, 29))
        assertEquals(120, CellQuality.lteSnrTenths(12, 30))
        assertNull(CellQuality.lteSnrTenths(Int.MAX_VALUE, 35))
        assertEquals(125, lte.quality!!.lteSnr(29))
        assertEquals(13, lte.quality.lteSnr(30))
        assertNull(CellQuality(99, 500, -999, 99).validated(CellType.LTE))
        assertNull(lte.quality.validated(CellType.GSM))
        assertEquals(CellQuality(-40, -230), CellQuality(-40, -230, -80, 5).validated(CellType.NR))
    }

    @Test fun capturedQualitySurvivesExportAndConfig() {
        val nr = lte.copy(type = "NR", cid = 201, bandwidthKhz = null, quality = CellQuality(-12, 80))
        val env = EnvironmentRecord("demo", "测试", LatLon(31.0, 121.0), cells = listOf(lte, nr),
            gnss = GnssProfile(meanCn0 = 22.5, maxCn0 = 38.5))
        val json = SimConfig.JSON
        val export = Backup.exportEnvironments(listOf(env), setOf(env.id))
        val item = json.parseToJsonElement(export).jsonObject.getValue("environments").jsonArray.single()
        val saved = json.decodeFromString(EnvironmentRecord.serializer(), item.toString())
        assertEquals(env, saved)
        val cells = SimConfig.decode(SimConfig(cells = buildSimCells(saved.cells, 35)).encode()).cells
        assertEquals(listOf(lte.quality, nr.quality), cells.map { it.quality })
        val text = formatEnvironmentDetails(saved)
        for (field in listOf("RSSNR 12.5 dB", "RSSI -67 dBm", "CQI 0", "SS-SINR 8 dB", "峰值 38.5 dB-Hz"))
            assertTrue(text, field in text)
    }

    @Test fun wifiLengthCountsSpacesAndBothCentersAreVisible() {
        val mac = "02:22:33:44:55:66"
        val ap = ScannedWifi(" Lab ", mac, -55, 5180, WifiRadio(width = 4, center0 = 5210, center1 = 5530))
        assertTrue("5210 / 5530 MHz" in ap.summary())
        assertThrows(UserError::class.java) { Validate.wifi(" " + "x".repeat(32), mac) }
        Validate.wifi(" " + "x".repeat(31), mac)
    }

    @Test fun failedScanIsDistinguishedFromAnEmptyScanWithoutLeakingDetails() {
        assertEquals("", scanFailureNote(null, null))
        val note = scanFailureNote(IllegalStateException("private subscription value"), UserError("请开启 Wi-Fi。"))
        assertTrue(note.contains("基站 未采集"))
        assertTrue(note.contains("请开启 Wi-Fi"))
        assertFalse(note.contains("private"))
        val env = EnvironmentRecord("demo", "测试", LatLon(31.0, 121.0), cells = listOf(lte), note = note)
        val restored = SimConfig.JSON.decodeFromString(EnvironmentRecord.serializer(),
            SimConfig.JSON.encodeToString(EnvironmentRecord.serializer(), env))
        assertTrue(formatEnvironmentDetails(restored).contains(note))
        assertEquals(env.cells, restored.cells)
    }
}
