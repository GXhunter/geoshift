package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.core.RouteStage
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class HistoryFilesTest {
    @Test fun rotateReadAndClear() {
        val dir = Files.createTempDirectory("restore").toFile()
        try {
            val history = HistoryFiles(dir)
            val route = SavedRoute("a", "测试", listOf(LatLon(30.0, 110.0), LatLon(30.0, 111.0)),
                stages = listOf(RouteStage(50, 15.0, 10)))
            val data = Backup.V3(createdAt = 1, routes = listOf(route))
            repeat(7) { history.save(data.copy(createdAt = it.toLong())) }
            history.save(data.copy(createdAt = 10), true)
            assertEquals(listOf("6.gz","5.gz","4.gz","3.gz","2.gz"), history.list().map { it.name })
            val latest = BackupStreams.read { history.list().first().inputStream() }
            assertEquals(data.copy(createdAt = 6), latest)
            history.clear()
            assertTrue(history.list().isEmpty())
        } finally { dir.deleteRecursively() }
    }
}
