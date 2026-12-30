package app.geoshift.data

import android.content.Context
import android.util.AtomicFile
import app.geoshift.core.SimConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** Single background thread for ordered disk writes so main-thread callers never block on file IO. */
private val diskWriter = Executors.newSingleThreadExecutor { r -> Thread(r, "geoshift-store").apply { isDaemon = true } }

internal fun migrateLegacySettings(raw: String, decoded: Settings): Settings {
    val obj = runCatching { SimConfig.JSON.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return decoded
    return if ("autoAltitude" !in obj && decoded.altitude != 0.0) decoded.copy(autoAltitude = false) else decoded
}

internal val storageWarning = MutableStateFlow("")

private val SETTINGS_JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** A value kept as one JSON file, replaced atomically on every write. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private class JsonFile<T>(
    dir: File,
    name: String,
    private val serializer: KSerializer<T>,
    private val json: Json = SimConfig.JSON,
    private val migrate: ((String, T) -> T)? = null,
    private val default: () -> T,
) {
    val baseFile = File(dir, name)
    private val backupFile = File(dir, "$name.bak")
    private val file = AtomicFile(baseFile)

    fun exists(): Boolean = baseFile.exists() || backupFile.exists()

    fun read(strict: Boolean = false): T = try {
        if (!exists()) default()
        else if (migrate == null) file.openRead().use { json.decodeFromStream(serializer, it) }
        else {
            val raw = String(file.readFully())
            migrate(raw, json.decodeFromString(serializer, raw))
        }
    } catch (error: Exception) {
        if (strict) throw error
        storageWarning.value = "部分设置读取失败，请检查存储空间。"
        // Unreadable: keep it aside (the next save would replace it) and start from the default.
        val source = if (baseFile.exists()) baseFile else backupFile
        if (source.exists()) runCatching { source.copyTo(File(baseFile.path + ".unreadable"), overwrite = true) }
        default()
    }

    @Synchronized fun write(value: T) {
        baseFile.parentFile?.mkdirs()
        val out = file.startWrite()
        try {
            json.encodeToStream(serializer, value, out)
            file.finishWrite(out)
        } catch (e: Throwable) {
            file.failWrite(out)
            throw e
        }
    }

    @Synchronized fun delete() {
        file.delete()
    }

    fun writeAsync(value: T) {
        diskWriter.execute {
            repeat(3) { attempt ->
                try { write(value); return@execute }
                catch (_: Exception) { if (attempt < 2) Thread.sleep(100L shl attempt) }
            }
            storageWarning.value = "部分设置未能保存，请检查存储空间后重新保存。"
        }
    }
}

/** Persistence strategy for a [RecordList]. Record writes finish before the corresponding StateFlow update. */
internal interface RecordStorage<T : Record> {
    fun readAll(): List<T>
    fun writeAll(list: List<T>)
    fun writeOrder(list: List<T>) = writeAll(list)
    fun writeItem(list: List<T>, item: T) = writeAll(list)
    fun writeItems(list: List<T>, items: List<T>) = writeAll(list)
    fun removeItems(list: List<T>, removedIds: Set<String>) = writeAll(list)
}

@Serializable
private data class RouteMeta(
    val id: String,
    val name: String,
    val profile: RoadProfile = RoadProfile.STRAIGHT,
    val createdAt: Long = 0L,
)

/** Read-only migration. A missing route aborts the transaction and leaves the old files intact. */
private fun legacyRoutes(dir: File): List<SavedRoute> {
    val index = JsonFile(dir, "routes-meta.json", ListSerializer(RouteMeta.serializer())) { emptyList() }
    if (!index.exists()) return JsonFile(dir, "routes.json", ListSerializer(SavedRoute.serializer())) { emptyList() }.read(true)
    return index.read(true).map { meta ->
        Validate.id(meta.id)
        val route = JsonFile(File(dir, "routes"), "${meta.id}.json", SavedRoute.serializer().nullable) { null }.read(true)
        checkNotNull(route).also { check(it.id == meta.id) }
    }
}

class RecordList<T : Record> internal constructor(
    private val storage: RecordStorage<T>,
    private val awaitReady: () -> Unit = {},
    private val limit: Int = Validate.MAX_RECORDS,
    private val database: RecordDatabase? = null,
) {
    private val lock: Any = database ?: this
    private fun publish(next: List<T>) {
        if (database == null) flow.value = next else database.publish { flow.value = next }
    }

    private val flow = MutableStateFlow<List<T>>(emptyList())
    val items: StateFlow<List<T>> = flow.asStateFlow()

    @Synchronized internal fun loadFromDisk() {
        flow.value = storage.readAll()
    }

    fun find(id: String): T = flow.value.firstOrNull { it.id == id } ?: fail("记录不存在，可能已经删除。")

    /** Adds or replaces (same id) a record at the top. */
    fun put(item: T) = putPruning(item) { emptySet() }

    /** Selects removals from the same snapshot used to insert the new record. */
    internal fun putPruning(item: T, removals: (List<T>) -> Set<String>) {
        awaitReady()
        synchronized(lock) {
            val current = flow.value
            val removed = removals(current)
            val next = listOf(item) + current.filter { it.id != item.id && it.id !in removed }
            if (next.size > limit) fail("记录已达 ${limit} 条，请先导出并清理。")
            if (removed.isEmpty()) storage.writeItem(next, item) else storage.writeAll(next)
            publish(next)
        }
    }

    /** Replaces an existing record in place so custom ordering is preserved; prepends if absent. */
    fun replaceInPlace(item: T) {
        awaitReady()
        synchronized(lock) {
            val current = flow.value
            val index = current.indexOfFirst { it.id == item.id }
            val next = if (index >= 0) current.toMutableList().apply { set(index, item) }
            else {
                if (current.size + 1 > limit) fail("记录已达 ${limit} 条，请先导出并清理。")
                listOf(item) + current
            }
            storage.writeItem(next, item)
            publish(next)
        }
    }

    /** Only permute matching slots so interleaved folders retain their positions. */
    fun move(id: String, folder: String? = null, delta: Int? = null, targetId: String? = null) {
        awaitReady()
        synchronized(lock) {
            val current = flow.value
            val slots = current.indices.filter { i ->
                folder == null || (current[i] as? EnvironmentRecord)?.folder?.trim() == folder
            }
            val from = slots.indexOfFirst { current[it].id == id }
            if (from < 0) return
            val to = when {
                targetId != null -> slots.indexOfFirst { current[it].id == targetId }
                delta != null -> (from + delta).coerceIn(0, slots.lastIndex)
                else -> 0
            }
            if (to < 0 || to == from) return
            val next = current.toMutableList()
            val step = if (from < to) 1 else -1
            var i = from
            while (i != to) {
                next[slots[i]] = current[slots[i + step]]
                i += step
            }
            next[slots[to]] = current[slots[from]]
            storage.writeOrder(next)
            publish(next)
        }
    }

    /** Room left before [limit] once [items] replace the records sharing their ids. */
    fun fits(items: List<T>): Boolean {
        val ids = items.mapTo(HashSet()) { it.id }
        return ids.size + flow.value.count { it.id !in ids } <= limit
    }

    /** Adds or replaces many records with one write; [items] end up on top in the given order. */
    fun putAll(items: List<T>) {
        if (items.isEmpty()) return
        awaitReady()
        synchronized(lock) {
            if (!fits(items)) fail("记录已达 ${limit} 条，请先导出并清理。")
            val unique = items.distinctBy { it.id }
            val ids = unique.mapTo(HashSet()) { it.id }
            val next = unique + flow.value.filter { it.id !in ids }
            storage.writeItems(next, unique)
            publish(next)
        }
    }

    fun remove(ids: Set<String>) {
        if (ids.isEmpty()) return
        awaitReady()
        synchronized(lock) {
            val next = flow.value.filter { it.id !in ids }
            storage.removeItems(next, ids)
            publish(next)
        }
    }

    /** Atomically transforms existing records in place (writes once when at least one entry changed). */
    fun updateAll(transform: (T) -> T) {
        awaitReady()
        synchronized(lock) {
            val current = flow.value
            val next = current.map(transform)
            if (next != current) {
                storage.writeAll(next)
                publish(next)
            }
        }
    }

    fun clear() {
        awaitReady()
        synchronized(lock) {
            val removed = flow.value.mapTo(HashSet()) { it.id }
            storage.removeItems(emptyList(), removed)
            publish(emptyList())
        }
    }
}

/**
 * All of the app's own state. Records live in SQLite and settings in JSON files under filesDir; the runtime is
 * kept in memory and saved only on important changes (a playing route changes it every second).
 */
class Store(context: Context) {
    internal val autoArea = AutoArea(AreaSecrets(context.noBackupFilesDir))
    private val dir = File(context.filesDir, "store")

    private val settingsFile = JsonFile(dir, "settings.json", Settings.serializer(), SETTINGS_JSON, ::migrateLegacySettings) { Settings() }
    private val runtimeFile = JsonFile(dir, "runtime.json", Runtime.serializer()) { Runtime() }
    private val logFile = JsonFile(dir, "log.json", ListSerializer(LogEntry.serializer())) { emptyList() }

    /** AMap Android (SDK) key: official map, search and routes. Kept apart from settings so it never ends up in an export. */
    private val sdkKeyFile = JsonFile(dir, "amap-sdk-key.json", kotlinx.serialization.serializer<String>()) { "" }

    /** Optional custom-map-style id made in the AMap console; applied to the official map when set. */
    private val sdkStyleIdFile = JsonFile(dir, "amap-style-id.json", kotlinx.serialization.serializer<String>()) { "" }
    private val envFoldersFile = JsonFile(dir, "env-folders.json", ListSerializer(kotlinx.serialization.serializer<String>())) { emptyList() }

    private val initLatch = CountDownLatch(1)
    private val _ready = MutableStateFlow(false)
    /** Becomes true once initial disk files have finished loading off the main thread. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Blocks until initial disk load completes (must be called OUTSIDE synchronized(this) to avoid deadlocking init). */
    fun awaitReady() {
        if (!_ready.value) initLatch.await()
    }

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    // Nothing keeps running across a process restart; presets stay selected but switched off.
    private val _runtime = MutableStateFlow(Runtime())
    val runtime: StateFlow<Runtime> = _runtime.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _sdkKey = MutableStateFlow("")
    val sdkKey: StateFlow<String> = _sdkKey.asStateFlow()

    private val _sdkStyleId = MutableStateFlow("")
    val sdkStyleId: StateFlow<String> = _sdkStyleId.asStateFlow()

    private val _environmentFolders = MutableStateFlow<List<String>>(emptyList())
    val environmentFolders: StateFlow<List<String>> = _environmentFolders.asStateFlow()

    internal val database = RecordDatabase(dir)
    val trashCount = database.trashCount.asStateFlow()
    @Volatile private var unavailable = false
    private fun requireStorage() {
        awaitReady()
        if (unavailable) fail("记录库未能打开，已暂停写入以保护原数据。请检查空间并重启。")
    }
    private fun <T : Record> records(kind: RecordKind, codec: KSerializer<T>, limit: Int = Validate.MAX_RECORDS) =
        RecordList(database.Table(kind.name, codec), ::requireStorage, limit, database)

    val places = records(RecordKind.PLACES, SavedPlace.serializer())
    val routes = records(RecordKind.ROUTES, SavedRoute.serializer())
    val wifiPresets = records(RecordKind.WIFI, WifiPreset.serializer())
    val cellPresets = records(RecordKind.CELLS, CellPreset.serializer())
    val environments = records(RecordKind.ENVIRONMENTS, EnvironmentRecord.serializer(), Validate.MAX_ENVIRONMENTS)

    internal fun <T> transaction(action: () -> T): T {
        requireStorage()
        return database.transaction(action)
    }

    private fun migrateRecords() {
        fun <T : Record> copy(kind: RecordKind, file: String, codec: KSerializer<T>) {
            val rows = JsonFile(dir, file, ListSerializer(codec)) { emptyList() }.read(true)
            database.Table(kind.name, codec).writeAll(rows)
        }
        copy(RecordKind.PLACES, "places.json", SavedPlace.serializer())
        copy(RecordKind.WIFI, "wifi.json", WifiPreset.serializer())
        copy(RecordKind.CELLS, "cells.json", CellPreset.serializer())
        copy(RecordKind.ENVIRONMENTS, "environments.json", EnvironmentRecord.serializer())
        database.Table(RecordKind.ROUTES.name, SavedRoute.serializer()).writeAll(legacyRoutes(dir))
        database.writeNames("folders", envFoldersFile.read(true))
    }

    init {
        // Load all store files on the single ordered disk thread so Application.onCreate never blocks on IO.
        diskWriter.execute {
            try {
                dir.mkdirs()
                // The AMap Web service key (3.1.0 and earlier) is no longer used.
                File(dir, "map-key.json").delete()
                synchronized(this) {
                    _settings.value = settingsFile.read()
                    autoArea.restore(_settings.value)
                    _runtime.value = runtimeFile.read().copy(
                        enabled = false, simulationStartedAt = 0L, paused = false, joystick = false,
                        wifiEnabled = false, cellEnabled = false, gnssProfile = null, error = "", speed = 0.0, anchor = null,
                        autoElevation = null, autoElevationPoint = null, routeElevations = emptyList(), routeElevationHash = "",
                        autoCapture = false, autoCaptureCount = 0, autoCaptureLastAt = 0L,
                    )
                    _logs.value = logFile.read()
                    _sdkKey.value = sdkKeyFile.read()
                    _sdkStyleId.value = sdkStyleIdFile.read()
                }
                database.open(::migrateRecords)
                _environmentFolders.value = database.names("folders").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                places.loadFromDisk()
                routes.loadFromDisk()
                wifiPresets.loadFromDisk()
                cellPresets.loadFromDisk()
                environments.loadFromDisk()
                // Delete legacy copies only after committing and reading back the complete database.
                for (file in listOf("places","routes","routes-meta","wifi","cells","environments","env-folders")) {
                    AtomicFile(File(dir, "$file.json")).delete()
                }
                File(dir, "routes").listFiles()?.filter { it.extension == "json" }?.forEach { it.delete() }
            } catch (e: Exception) {
                unavailable = true
                storageWarning.value = "记录库读取失败，已暂停写入。请检查存储空间并重启，请勿卸载。"
                storageWarning.value += "（${e.javaClass.simpleName}）"
            } finally {
                _ready.value = true
                initLatch.countDown()
            }
        }
    }

    fun updateSettings(change: (Settings) -> Settings): Settings {
        awaitReady()
        synchronized(this) {
            val previous = _settings.value
            val next = change(previous)
            if (next != previous) {
                _settings.value = next
                settingsFile.writeAsync(next)
                if (next.lowPerformanceMode != previous.lowPerformanceMode) {
                    log(if (next.lowPerformanceMode) "低性能模式已开启" else "低性能模式已关闭")
                }
            }
            return next
        }
    }

    /** [persist]: also save to disk (selection, presets, errors); moving positions are not saved every step. */
    fun updateRuntime(persist: Boolean = true, change: (Runtime) -> Runtime): Runtime {
        awaitReady()
        synchronized(this) {
            val previous = _runtime.value
            val changed = change(previous)
            val next = when {
                !changed.enabled && changed.simulationStartedAt != 0L -> changed.copy(simulationStartedAt = 0L)
                changed.enabled && (!previous.enabled || changed.simulationStartedAt == 0L) ->
                    changed.copy(simulationStartedAt = System.currentTimeMillis())
                else -> changed
            }
            _runtime.value = next
            if (persist) runtimeFile.writeAsync(next)
            return next
        }
    }

    fun setSdkKey(key: String) {
        awaitReady()
        synchronized(this) {
            _sdkKey.value = key
            sdkKeyFile.writeAsync(key)
        }
    }

    fun setSdkStyleId(id: String) {
        awaitReady()
        synchronized(this) {
            val trimmed = id.trim()
            _sdkStyleId.value = trimmed
            sdkStyleIdFile.writeAsync(trimmed)
        }
    }

    fun log(message: String) {
        awaitReady()
        synchronized(this) {
            val next = (listOf(LogEntry(System.currentTimeMillis(), message)) + _logs.value).take(100)
            _logs.value = next
            logFile.writeAsync(next)
        }
    }

    fun clearLogs() {
        awaitReady()
        synchronized(this) {
            _logs.value = emptyList()
            logFile.writeAsync(emptyList())
        }
    }

    fun updateEnvironmentFolders(change: (List<String>) -> List<String>): List<String> {
        return transaction {
            val prev = _environmentFolders.value
            val next = change(prev)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(Validate.MAX_FOLDERS)
            if (next != prev) {
                database.writeNames("folders", next)
                database.publish { _environmentFolders.value = next }
            }
            next
        }
    }

    fun environmentsStorageBytes(): Long =
        if (unavailable) 0L else database.bytes(RecordKind.ENVIRONMENTS.name)
}
