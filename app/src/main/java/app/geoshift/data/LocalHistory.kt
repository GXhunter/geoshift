package app.geoshift.data

import androidx.core.content.edit

import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Private, rotating restore points. Publish only after a full read-back succeeds. */
internal class HistoryFiles(private val dir: File) {
    @Synchronized fun list() = dir.listFiles().orEmpty().filter {
        it.isFile && it.name.endsWith(".gz") && it.nameWithoutExtension.toLongOrNull() != null
    }.sortedByDescending { it.nameWithoutExtension.toLong() }

    @Synchronized fun save(data: Backup.V3, skipUnchanged: Boolean = false) {
        dir.mkdirs()
        val previous = list().firstOrNull()
        if (previous != null && skipUnchanged) {
            val old = runCatching { BackupStreams.read { previous.inputStream() } }.getOrNull()
            if (old?.copy(createdAt = data.createdAt) == data) return
        }
        val tmp = File(dir, "pending")
        try {
            tmp.outputStream().use { BackupStreams.write(data, it) }
            if (BackupStreams.read { tmp.inputStream() } != data) fail("本机备份校验失败")
            val stamp = maxOf(data.createdAt, (previous?.nameWithoutExtension?.toLong() ?: -1L) + 1)
            if (!tmp.renameTo(File(dir, "$stamp.gz"))) fail("本机备份保存失败")
            list().drop(5).forEach { if (!it.delete()) fail("旧备份清理失败") }
        } finally { tmp.delete() }
    }

    @Synchronized fun clear() {
        for (file in list() + File(dir, "pending")) {
            if (file.exists() && !file.delete()) fail("本机备份清理失败")
        }
    }
}

internal class LocalHistory(private val engine: Geoshift) {
    private val files = HistoryFiles(File(engine.app.noBackupFilesDir, "local-history"))
    private val prefs = engine.app.getSharedPreferences("backups", 0)
    val enabled = MutableStateFlow(prefs.getBoolean("local", false))
    val entries = MutableStateFlow<List<File>>(emptyList())

    suspend fun watch() {
        val store = engine.store
        store.awaitReady()
        entries.value = files.list()
        merge(store.places.items, store.routes.items, store.wifiPresets.items, store.cellPresets.items,
            store.environments.items, store.environmentFolders, store.settings.map(PortableSettings::from).distinctUntilChanged(), enabled)
            .collectLatest {
                if (!enabled.value) return@collectLatest
                delay(5000)
                try { save(true) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { store.log("本机自动备份失败，请检查可用空间和数据大小。") }
            }
    }

    @Synchronized fun toggle(on: Boolean) {
        prefs.edit { putBoolean("local", on) }
        enabled.value = on
    }

    @Synchronized fun save(auto: Boolean = false) {
        if (auto && !enabled.value) return
        files.save(Backup.snapshot(engine.store), auto)
        entries.value = files.list()
    }

    @Synchronized fun read(file: File): Backup.V3 {
        if (file !in files.list()) fail("该备份已过期")
        return BackupStreams.read { file.inputStream() }
    }

    @Synchronized fun clear() {
        toggle(false)
        files.clear()
        entries.value = emptyList()
    }
}
