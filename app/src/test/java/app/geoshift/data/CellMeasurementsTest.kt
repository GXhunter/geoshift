package app.geoshift.data

import app.geoshift.core.CellType
import app.geoshift.core.LatLon
import app.geoshift.core.SimConfig
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class CellMeasurementsTest {
    private val lte = ScannedCell("LTE", "460", "11", 321, 75, 82, 1850, -103, true,
        bandwidthKhz = 20000, timingAdvance = 0)

    @Test fun capturedMeasurementsSurviveBackupAndReplayConfig() {
        val env = EnvironmentRecord("demo", "测试", LatLon(31.0, 121.0), cells = listOf(lte))
        val json = SimConfig.JSON
        val export = Backup.exportEnvironments(listOf(env), setOf(env.id))
        val item = json.parseToJsonElement(export).jsonObject.getValue("environments").jsonArray.single()
        val restored = json.decodeFromString(EnvironmentRecord.serializer(), item.toString())
        assertEquals(env, restored)
        val spec = SimConfig.decode(SimConfig(cells = buildSimCells(restored.cells, 35)).encode()).cells.single()
        assertEquals(20000, spec.bandwidthKhz)
        assertEquals(0, spec.timingAdvance)
        assertEquals(listOf("BW 20 MHz","TA 0"), cellMeasurements(spec.type, true, spec.bandwidthKhz, spec.timingAdvance))
    }

    @Test fun missingAndInvalidReadingsStayUnavailable() {
        val old = SimConfig.JSON.decodeFromString(ScannedCell.serializer(), """{"type":"LTE","registered":true,"cid":1}""")
        for (c in listOf(old, lte.copy(bandwidthKhz = Int.MAX_VALUE, timingAdvance = Int.MAX_VALUE),
            lte.copy(bandwidthKhz = 0, timingAdvance = -1))) {
            val spec = c.toSpec()!!
            assertNull(spec.bandwidthKhz)
            assertNull(spec.timingAdvance)
            assertEquals(listOf("BW 未采集", "TA 未采集"), cellMeasurements(c.toSpec()!!.type, true, c.bandwidthKhz, c.timingAdvance))
        }
    }

    @Test fun nativeUnitsAndRangesAreNotInterchangeable() {
        assertEquals(listOf("BW 1.4 MHz", "TA 1282"), cellMeasurements(CellType.LTE, true, 1400, 1282))
        assertEquals(listOf("TA 42 μs"), cellMeasurements(CellType.NR, true, 20000, 42))
        assertEquals(listOf("TA 219"), cellMeasurements(CellType.GSM, true, null, 219))
        assertEquals(listOf("TA 未采集"), cellMeasurements(CellType.GSM, true, null, 220))
        assertTrue(cellMeasurements(CellType.WCDMA, true, 20000, 4).isEmpty())
    }

    @Test fun neighborsAndDuplicatePresets() {
        val second = lte.copy(cid = 456, dbm = -110, timingAdvance = 10)
        val cells = buildSimCells(listOf(lte, second), 35)
        assertNull(cells.last().timingAdvance)
        assertEquals(listOf("BW 20 MHz"), cellMeasurements(CellType.LTE, false, 20000, 10))
        val a = CellPreset("a", "A", lte.toSpec()!!)
        val b = CellPreset("b", "B", a.cell.copy(timingAdvance = 2, bandwidthKhz = 10000))
        assertThrows(UserError::class.java) { cellGroup(listOf(a,b), 35) }
    }
}
