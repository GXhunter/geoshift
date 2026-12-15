package app.geoshift.data

import app.geoshift.core.RadioSignal
import app.geoshift.core.SimConfig
import app.geoshift.core.WifiRadio
import org.junit.Assert.*
import org.junit.Test

class WifiPlanTest {
    private val mac = "2c:70:4f:01:80:60"
    private fun ap(plan: WifiPlan) = ScannedWifi("2F", mac, -34, plan.frequency, plan.radio())

    @Test fun centersFollowBondedBlocks() {
        fun check(ch: Int, width: Int, freq: Int, center: Int, start: Int, end: Int) {
            val p = WifiPlan(ch, width)
            assertEquals(listOf(freq, center, start, end), listOf(p.frequency, p.center, p.start, p.end))
            assertEquals(if (width == 20) 0 else center, p.radio().center0)
            assertEquals(0, p.radio().center1)
        }
        check(1, 40, 2412, 2422, 2402, 2442)
        check(13, 40, 2472, 2462, 2442, 2482)
        check(36, 80, 5180, 5210, 5170, 5250)
        check(48, 160, 5240, 5250, 5170, 5330)
        check(153, 40, 5765, 5755, 5735, 5775)
        check(161, 80, 5805, 5775, 5735, 5815)
        check(165, 20, 5825, 5825, 5815, 5835)
    }

    @Test fun transitionsAndInvalidCombinations() {
        val p = WifiPlan(36, 160, 5)
        assertEquals(20, p.tune(channel = 165).width)
        assertEquals(80, p.tune(channel = 149).width)
        assertEquals(40, p.tune(standard = 4).width)
        assertEquals(WifiPlan(6, 40, 6), p.tune(channel = 6))
        for (invalid in listOf(WifiPlan(14), WifiPlan(165, 40), WifiPlan(1, 80),
            WifiPlan(6, 20, 5), WifiPlan(36, 80, 4), WifiPlan(149, 160))) {
            assertThrows(UserError::class.java) { invalid.radio() }
        }
    }

    @Test fun allChannelOptionsRoundTrip() {
        for (b in WifiBand.entries) for (ch in b.channels) for (standard in b.standards) {
            val p = WifiPlan(channel = ch, standard = standard)
            for (width in p.widths) {
                val plan = p.tune(width = width)
                assertEquals(listOf(20, 40, 80, 160).indexOf(width), plan.radio().width)
                assertEquals(plan, WifiPlan.from(ap(plan)))
                assertTrue(plan.frequency in plan.start + 10..plan.end - 10)
            }
        }
        val lower = WifiPlan(6, 40, lowerExtension = true)
        assertEquals(2427, lower.center)
        assertEquals(lower, WifiPlan.from(ap(lower)))
    }

    @Test fun securityAndWpsRoundTrip() {
        val mixed = WifiPlan(wps = true).toggle(WifiAuth.WPA)
        val modern = mixed.toggle(WifiAuth.WPA3)
        assertEquals(setOf(WifiAuth.WPA2, WifiAuth.WPA3), modern.auth)
        assertTrue(modern.radio().capabilities!!.contains("PSK+SAE"))
        val sae = modern.toggle(WifiAuth.WPA2)
        assertFalse(sae.wps)
        val open = sae.toggle(WifiAuth.WPA3)
        assertEquals("[ESS]", open.radio().capabilities)
        for (plan in listOf(mixed, modern, sae, open, mixed.toggle(WifiAuth.WPA2))) {
            assertEquals(plan, WifiPlan.from(ap(plan)))
        }
        assertThrows(UserError::class.java) { sae.copy(wps = true).radio() }
        assertThrows(UserError::class.java) { mixed.copy(auth = WifiAuth.entries.toSet()).radio() }
    }

    @Test fun preserveNonTemplateScans() {
        val enterprise = WifiRadio("[RSN-EAP-CCMP][ESS]", 2, 5210, standard = 6)
        for (scan in listOf(ScannedWifi("2F", mac, -34, 5180, enterprise), ScannedWifi("2F", mac, -34, 5955))) {
            assertNull(WifiPlan.from(scan))
            assertEquals(scan, editedWifi(scan, scan.ssid, mac, scan.frequency, scan.radio?.modeLabel(), -34))
        }
    }

    @Test fun savedPresetPlaysWithVaryingSignal() {
        val scan = ap(WifiPlan(36, 80, 5))
        val spec = WifiPreset("id", "2F", "2F", mac, scan = scan).spec
        val restored = SimConfig.decode(SimConfig(wifi = spec).encode()).wifi!!
        assertEquals(scan.radio, restored.radio)
        val values = (0L..120L).map { RadioSignal.wifiRssi(restored, 7L, it * 1000L) }
        assertTrue(values.min() < -34 && values.max() > -34)
        assertEquals(-34, restored.rssi)
    }
}
