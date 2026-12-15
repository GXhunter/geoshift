package app.geoshift.data

import app.geoshift.core.CellQuality
import app.geoshift.core.CellSpec
import app.geoshift.core.CellType
import app.geoshift.core.RadioSignal
import app.geoshift.core.SimConfig
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RadioPlaybackTest {
    private val lte = CellSpec(cid = 123456L, pci = 32, channel = 1650, dbm = -100,
        timingAdvance = 15, quality = CellQuality(rsrq = -17, rssi = -88, cqi = 0))

    @Test fun capturedQualitySetsBaselineWithoutFreezingLiveReadings() {
        for (seed in listOf(0L, 15L, -22L)) {
            val trace = (0L..180_000L step 1000).map { RadioSignal.cellSample(lte, seed, it) }
            assertTrue(trace.all { abs(it.rsrq + 17) <= 4 && abs(it.rssi + 88) <= 6 })
            assertTrue(trace.map { it.rsrq }.distinct().size > 2)
            assertTrue(trace.map { it.rssi }.distinct().size > 2)
            assertTrue(trace.zipWithNext().all { (a,b) -> abs(a.rsrq - b.rsrq) <= 4 && abs(a.rssi - b.rssi) <= 5 })
            val nr = lte.copy(type = CellType.NR, quality = CellQuality(rsrq = -32))
            val nrValues = (0L..180_000L step 1000).map { RadioSignal.cellSample(nr, seed, it).rsrq }
            assertTrue(nrValues.all { it in -36..-28 })
            assertTrue(nrValues.distinct().size > 2)
        }
    }

    @Test fun idleAndActiveWindowsIncludeUnmeasuredZeroAndMaximumTa() {
        for (type in listOf(CellType.LTE, CellType.NR, CellType.GSM)) {
            val max = if (type == CellType.GSM) 219 else 1282
            for (base in listOf(null, 0, 15, max)) for (seed in 0L..10L) {
                val spec = lte.copy(type = type, timingAdvance = base)
                val trace = (0L..180_000L step 1000).map { RadioSignal.cellSample(spec, seed, it).timingAdvance }
                val active = trace.filterNotNull()
                assertTrue(active.all { it in 0..max })
                assertTrue(active.distinct().size >= 2)
                if (base != null) {
                    assertTrue(active.all { abs(it - base) <= 2 })
                    assertTrue(base in active)
                }
                assertTrue(trace.windowed(8).any { run -> run.all { it == null } })
                assertTrue(trace.dropWhile { it != null }.dropWhile { it == null }.isNotEmpty())
                assertTrue(trace.zipWithNext().all { (a,b) -> a == null || b == null || abs(a - b) <= 1 })
            }
        }
    }

    @Test fun neighborsAndUnsupportedTypesNeverGetTa() {
        for (spec in listOf(lte.copy(registered = false), lte.copy(type = CellType.CDMA),
            lte.copy(type = CellType.WCDMA))) {
            for (time in 0L..90_000L step 1000) assertNull(RadioSignal.cellSample(spec, 5L, time).timingAdvance)
        }
    }

    @Test fun playbackDoesNotRewriteHistoryOrShowMissingAsMeasured() {
        val spec = lte.copy(timingAdvance = null)
        val before = SimConfig(cells = listOf(spec)).encode()
        val trace = (0L..90_000L step 1000).map { RadioSignal.cellSample(spec, 23L, it) }
        val replay = trace.map { cellMeasurements(spec.type, true, null, null, spec.quality, it) }
        assertTrue(replay.any { "TA 空闲" in it })
        assertTrue(replay.any { values -> values.any { it.startsWith("TA ") && it.contains("模拟") } })
        assertTrue(replay.all { "TA 未采集" !in it })
        assertTrue("TA 未采集" in cellMeasurements(spec.type, true, null, null, spec.quality))
        assertEquals(before, SimConfig(cells = listOf(spec)).encode())
        assertEquals(trace.filterIndexed { i,_ -> i % 5 == 0 },
            (0L..90_000L step 5000).map { RadioSignal.cellSample(spec, 23L, it) })
    }
}
