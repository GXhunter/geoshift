package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.data.Backup.only
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class BackupStreamsTest {
    private val point = LatLon(31.23,121.47)
    private fun encode(data: Backup.V3, gzip: Boolean) = ByteArrayOutputStream().also {
        BackupStreams.write(data, it, gzip)
    }.toByteArray()

    @Test fun largeBackupsRoundTripAndTruncationIsDetected() {
        val wifi = List(8) { ScannedWifi("Test$it", "02:00:00:00:00:0$it", -68, 2412) }
        val original = Backup.V3(environments = List(5000) { EnvironmentRecord("r$it", "测试$it", point, wifi = wifi) })
        val plain = encode(original, false)
        assertTrue(plain.size > 4 * 1024 * 1024)
        assertEquals(original, BackupStreams.read { plain.inputStream() })
        val zipped = encode(original, true)
        assertTrue(zipped.size < plain.size)
        assertEquals(original, BackupStreams.read { zipped.inputStream() })
        assertThrows(UserError::class.java) { BackupStreams.read { zipped.inputStream(0, zipped.size - 6) } }
    }

    @Test fun versionsAndSelection() {
        val source = Backup.V3(places = listOf(SavedPlace("a","位置",point)), environmentFolders = listOf("环境"))
        assertEquals(source.copy(environmentFolders = emptyList()), source.only(setOf(RecordKind.PLACES)))
        assertEquals(3, BackupStreams.read { """{"version":1,"format":"portal-rebuild"}""".byteInputStream() }.version)
        for (invalid in listOf("{}", """{"format":"geoshift","version":99}""", "bad")) {
            assertThrows(UserError::class.java) { BackupStreams.read { invalid.byteInputStream() } }
        }
    }

    @Test fun failedWriteLeavesOldRowsPublished() {
        val storage = object : RecordStorage<SavedPlace> {
            override fun readAll() = emptyList<SavedPlace>()
            override fun writeAll(list: List<SavedPlace>) { error("disk full") }
        }
        val records = RecordList(storage)
        assertThrows(IllegalStateException::class.java) { records.put(SavedPlace("a", "位置", point)) }
        assertTrue(records.items.value.isEmpty())
    }

    @Test fun mergeKeepsNewestAndDifferentTags() {
        val item = SavedPlace("a", "地点", point, createdAt = 1)
        assertEquals(setOf("a"), duplicates(listOf(item, item.copy(id = "b", createdAt = 2),
            item.copy(id = "c", tags = listOf("工作")))))
    }

    @Test fun portablePreferencesExcludeSensitiveFields() {
        val prefs = PortableSettings.from(Settings(searchHistory = listOf("private"), joystickOpacity = 60))
        val data = Backup.V3(preferences = prefs)
        assertFalse(String(encode(data, false)).contains("private"))
        assertEquals(60, prefs.applyTo(Settings()).joystickOpacity)
        assertFalse(prefs.applyTo(Settings()).privacyAccepted)
    }
}
