package app.geoshift.data

import android.app.Activity
import android.app.Instrumentation
import android.content.ContextWrapper
import android.os.Bundle
import app.geoshift.core.LatLon
import java.io.File

/** Uses a disposable store under cache, never the installed user's data. */
class StoreChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    private fun checkAreaSecrets(root: File) {
        val alias = "geoshift.test.${System.nanoTime()}"
        val settings = Settings(privacyAccepted = true, backend = Backend.XPOSED)
        fun reopen(s: Settings = settings) = AutoArea(AreaSecrets(root, alias)).apply { restore(s) }
        try {
            val auto = reopen()
            auto.configure(false, true, key = "test-cell-secret")
            auto.configure(true, true, "test-account", "test-wifi-secret")
            val cell = File(root, "opencellid.enc")
            check("test-cell-secret" !in cell.readText())
            check(reopen().enabled.value == setOf(false, true))
            check(AreaSecrets(root, alias).read(true) == ("test-account" to "test-wifi-secret"))
            reopen().configure(true, false)
            check(reopen().enabled.value == setOf(false))
            reopen().configure(true, true, "user", "token")
            cell.writeBytes(File(root, "wigle.enc").readBytes())
            check(reopen().enabled.value == setOf(true))
            storageWarning.value = ""
            reopen(settings.copy(privacyAccepted = false))
            check(reopen().enabled.value.isEmpty())
            reopen().configure(false, true, key = "test")
            reopen(settings.copy(backend = Backend.MOCK))
            check(reopen().enabled.value.isEmpty())
        } finally {
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }

    override fun onStart() {
        val root = File(targetContext.cacheDir, "migration-${System.nanoTime()}")
        val context = object : ContextWrapper(targetContext) {
            override fun getNoBackupFilesDir(): File = root
            override fun getFilesDir(): File = root
        }
        try {
            val dir = File(root, "store").apply { mkdirs() }
            checkAreaSecrets(root)
            val legacy = File(dir, "environments.json")
            legacy.writeText("""[{"id":"a","name":"旧环境","position":{"lat":30.0,"lon":120.0},"createdAt":10}]""")
            File(dir, "routes-meta.json").writeText("""[{"id":"r","name":"旧路线"}]""")
            val route = File(dir, "routes/r.json")
            route.parentFile!!.mkdirs()
            route.writeText("""{"id":"r","name":"旧路线","points":[{"lat":30.0,"lon":120.0},{"lat":30.1,"lon":120.1}],"createdAt":10}""")
            val store = Store(context).apply { awaitReady() }
            check(store.routes.find("r").points.size == 2)
            val old = store.environments.find("a")
            check(old.name == "旧环境" && !legacy.exists())
            val place = SavedPlace("b", "测试", LatLon(30.0,120.0))
            val failed = runCatching {
                store.transaction {
                    store.places.put(place)
                    store.environments.remove(setOf("a"))
                    error("rollback")
                }
            }
            check(failed.exceptionOrNull()?.message == "rollback")
            check(store.places.items.value.isEmpty() && store.environments.find("a") == old)
            store.transaction {
                store.database.recycle("ENVIRONMENTS", setOf("a"))
                store.environments.remove(setOf("a"))
            }
            check(store.trashCount.value == 1)
            val reopened = Store(context).apply { awaitReady() }
            check(reopened.places.items.value.isEmpty() && reopened.environments.items.value.isEmpty())
            reopened.transaction {
                check(Backup.import(reopened, Backup.trash(reopened)) == 1)
                reopened.database.purge()
            }
            check(reopened.trashCount.value == 0 && reopened.environments.find("a") == old)
            val rows = List(5000) { old.copy(id = "f$it", name = "环境$it") }
            reopened.environments.clear()
            reopened.environments.putAll(rows)
            reopened.environments.putPruning(old) { setOf("f4999") }
            val last = Store(context).apply { awaitReady() }
            check(last.environments.items.value == listOf(old) + rows.dropLast(1))
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "PASS area-secrets migration rollback trash restart 5000 pruning") })
        } catch (e: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", e.stackTraceToString()) })
        } finally { root.deleteRecursively() }
    }
}
