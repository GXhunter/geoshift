package app.geoshift.data

import android.database.sqlite.SQLiteDatabase
import app.geoshift.core.SimConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/** All record mutations run on an IO worker. Publish snapshots only after SQLite commits. */
internal class RecordDatabase(private val dir: File) {
    private lateinit var db: SQLiteDatabase
    private var pending: MutableList<() -> Unit>? = null
    val trashCount = MutableStateFlow(0)
    private val strings = ListSerializer(String.serializer())
    private val json = kotlinx.serialization.json.Json(SimConfig.JSON) { encodeDefaults = true }

    fun open(migrate: () -> Unit) {
        // The default handler may delete a corrupt database. Keep it available for recovery.
        db = SQLiteDatabase.openOrCreateDatabase(File(dir, "records.db").path, null) { _ ->
            storageWarning.value = "记录库已损坏，原文件已保留。请勿卸载或清除应用数据。"
        }
        check(db.version in 0..1)
        if (db.version == 0) transaction {
            db.execSQL("CREATE TABLE records(kind TEXT, id TEXT, body TEXT NOT NULL, PRIMARY KEY(kind,id))")
            db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, body TEXT NOT NULL)")
            migrate()
            db.version = 1
        }
        refreshTrash()
    }

    @Synchronized fun <T> transaction(action: () -> T): T {
        if (pending != null) return action()
        val publish = mutableListOf<() -> Unit>()
        db.beginTransaction()
        pending = publish
        val result = try {
            action().also { db.setTransactionSuccessful() }
        } finally {
            pending = null
            db.endTransaction()
        }
        publish.forEach { it() }
        return result
    }

    fun publish(action: () -> Unit) {
        val batch = pending
        if (batch == null) action() else batch.add(action)
    }

    fun writeNames(key: String, names: List<String>) {
        db.execSQL("INSERT OR REPLACE INTO meta VALUES(?,?)", arrayOf(key, json.encodeToString(strings, names)))
    }

    fun names(key: String): List<String> = db.rawQuery("SELECT body FROM meta WHERE k=?", arrayOf(key)).use {
        if (it.moveToFirst()) json.decodeFromString(strings, it.getString(0)) else emptyList()
    }

    @Synchronized fun bytes(kind: String): Long = db.rawQuery(
        "SELECT coalesce(sum(length(cast(body AS BLOB))),0) FROM records WHERE kind=?", arrayOf(kind)
    ).use { it.moveToFirst(); it.getLong(0) }

    private fun refreshTrash() {
        val count = db.rawQuery("SELECT count(*) FROM records WHERE kind LIKE 'trash/%'", null).use {
            it.moveToFirst(); it.getInt(0)
        }
        publish { trashCount.value = count }
    }

    fun recycle(kind: String, ids: Set<String>) {
        db.compileStatement("INSERT OR REPLACE INTO records SELECT 'trash/'||kind,id,body FROM records WHERE kind=? AND id=?").use {
            it.bindString(1, kind)
            for (id in ids) { it.bindString(2, id); it.executeInsert() }
        }
        refreshTrash()
    }

    fun discard(kind: String, ids: List<String>) {
        for (id in ids) db.delete("records", "kind=? AND id=?", arrayOf("trash/$kind", id))
        refreshTrash()
    }

    @Synchronized fun checkIntegrity(): Boolean = db.isDatabaseIntegrityOk

    fun purge() = transaction {
        db.delete("records", "kind LIKE 'trash/%'", null)
        refreshTrash()
    }

    fun <T : Record> read(kind: String, codec: KSerializer<T>): List<T> {
        val byId = LinkedHashMap<String,T>()
        db.rawQuery("SELECT id,body FROM records WHERE kind=?", arrayOf(kind)).use {
            while (it.moveToNext()) {
                val item = json.decodeFromString(codec, it.getString(1))
                check(item.id == it.getString(0))
                byId[item.id] = item
            }
        }
        if (kind.startsWith("trash/")) return byId.values.toList()
        val order = names(kind)
        check(order.size == byId.size)
        return order.map { byId.remove(it) ?: error("记录索引不完整") }
    }

    inner class Table<T : Record>(val kind: String, val codec: KSerializer<T>) : RecordStorage<T> {
        private var previous = emptyMap<String,T>()
        override fun readAll() = read(kind, codec).also { previous = it.associateBy(Record::id) }
        override fun writeAll(list: List<T>) = transaction {
            val next = list.associateBy(Record::id)
            check(next.size == list.size)
            db.compileStatement("DELETE FROM records WHERE kind=? AND id=?").use {
                it.bindString(1, kind)
                for (id in previous.keys) if (id !in next) { it.bindString(2,id); it.executeUpdateDelete() }
            }
            db.compileStatement("INSERT OR REPLACE INTO records VALUES(?,?,?)").use {
                it.bindString(1, kind)
                for (item in list) if (previous[item.id] !== item) {
                    val body = json.encodeToString(codec, item)
                    if (body.toByteArray().size > 1500000) fail("单条记录过大，请精简后重试。")
                    it.bindString(2, item.id)
                    it.bindString(3, body)
                    it.executeInsert()
                }
            }
            writeNames(kind, list.map(Record::id))
            publish { previous = next }
        }
    }
}
