package app.geoshift.xposed

import app.geoshift.core.CellSpec
import app.geoshift.core.CellType
import org.junit.Assert.*
import org.junit.Test

class PhoneSignalTest {
    private val lte = CellSpec(type = CellType.LTE, cid = 1, dbm = -85)
    private val nr = lte.copy(type = CellType.NR)

    @Test fun preserveSystemAndStatusBarAcrossUsers() {
        for (uid in listOf(1000, 1001, 101000, 101001, 10123, 110123)) {
            assertTrue(PhoneRecipients.keepDeviceState(uid) { 10123 })
        }
        assertTrue(PhoneRecipients.keepDeviceState(-1, "com.android.systemui") { null })
        assertFalse(PhoneRecipients.keepDeviceState(10124) { 10123 })
        assertFalse(PhoneRecipients.keepDeviceState(110124) { null })
        assertFalse(PhoneRecipients.keepDeviceState(-1) { error("unknown owner") })
    }

    @Test fun unknownSignalListenerDoesNotBypassCellIdentityScope() {
        assertTrue(PhoneRecipients.keepDeviceState(-1, signalOnly = true))
        assertFalse(PhoneRecipients.keepDeviceState(-1, signalOnly = false))
        assertFalse(PhoneRecipients.keepDeviceState(-1, "example.app", signalOnly = true))
    }

    private class Signal {
        var mLte: Int = -1
        var mNr: Int = -1
        fun updateLevel() { mLte = 0 }
    }

    @Test fun keepComputedLevelsIncludingLegitimateZero() {
        for (bars in 0..4) {
            val out = Fakes.assembleSignal(Signal::class.java, lte, nr) { if (it == nr) 2 else bars } as Signal
            assertEquals(bars, out.mLte)
            assertEquals(2, out.mNr)
        }
    }

    @Test fun secondaryFailureLeavesLteAnchorIntact() {
        val out = Fakes.assembleSignal(Signal::class.java, lte, nr) {
            if (it == nr) error("NR unavailable")
            3
        } as Signal
        assertEquals(3, out.mLte)
        assertEquals(-1, out.mNr)
    }

    @Test fun failedPrimaryCannotPublishAnEmptyObject() {
        assertThrows(IllegalStateException::class.java) {
            Fakes.assembleSignal(Signal::class.java, lte, nr) { error("missing primary") }
        }
        assertThrows(NoSuchMethodException::class.java) {
            Fakes.assembleSignal(Any::class.java, nr, null) { 2 }
        }
    }
}
