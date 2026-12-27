package app.geoshift.xposed

import android.net.NetworkCapabilities
import app.geoshift.xposed.system.connectivityUidIndex
import org.junit.Assert.*
import org.junit.Test

class WifiRecipientTest {
    private val signature = arrayOf<Class<*>>(
        NetworkCapabilities::class.java, Boolean::class.java, Int::class.java, Int::class.java,
        String::class.java, String::class.java,
    )

    @Test fun highPidDoesNotTurnSettingsIntoAnApp() {
        val args = arrayOf<Any?>(null, false, 24567, 1000, "com.oplus.wirelesssettings", null)
        val uid = args[connectivityUidIndex(signature)!!] as Int
        assertEquals(1000, uid)
        assertTrue(PhoneRecipients.keepDeviceState(uid) { error("system uid") })
    }

    @Test fun trailingVendorFlagsDoNotOverrideRecipient() {
        val index = connectivityUidIndex(signature + Int::class.java)!!
        for (uid in listOf(10237, 110237, 10238, 110238)) {
            val args = arrayOf<Any?>(null, true, 123, uid, "example", null, 65536)
            val actual = args[index] as Int
            assertEquals(uid, actual)
            assertEquals(uid % 100000 == 10237, PhoneRecipients.keepDeviceState(actual) { 10237 })
        }
    }

    @Test fun unknownOverloadsDoNotGuessFromIntegerValues() {
        assertNull(connectivityUidIndex(emptyArray()))
        for (i in signature.indices) {
            assertNull(connectivityUidIndex(signature.copyOf().apply { this[i] = Long::class.java }))
        }
    }
}
