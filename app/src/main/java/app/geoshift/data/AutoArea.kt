package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.data.net.AreaLookup
import app.geoshift.data.net.AreaResult
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class AutoArea(private val secrets: AreaSecrets? = null) {
    private class Credentials(val name: String, val key: String)
    private val sources = mutableMapOf<Boolean, Credentials>()
    private val selected = MutableStateFlow<Set<Boolean>>(emptySet())
    val enabled = selected.asStateFlow()
    private val generation = AtomicLong()

    @Synchronized fun restore(settings: Settings) {
        if (!settings.privacyAccepted || !settings.xposed) return clear()
        sources.clear()
        for (wifi in listOf(false, true)) {
            try {
                val (name, key) = secrets?.read(wifi) ?: continue
                sources[wifi] = Credentials(name, key)
            } catch (_: Exception) {
                storageWarning.value = "部分自动查询凭据无法读取，请重新输入并开启。"
            }
        }
        selected.value = sources.keys.toSet()
        cancel()
    }

    @Synchronized fun configure(wifi: Boolean, on: Boolean, name: String = "", key: String = "") {
        if (on) {
            if (key.isBlank() || wifi && (name.isBlank() || ':' in name)) fail("请检查 API 凭据。")
            val auth = Credentials(if (wifi) name.trim() else "", key.trim())
            try {
                secrets?.save(wifi, auth.name, auth.key)
            } catch (_: Exception) {
                fail("无法加密保存凭据，请检查设备存储后重试。")
            }
            sources[wifi] = auth
        } else {
            try {
                secrets?.delete(wifi)
            } catch (_: Exception) {
                fail("无法删除已保存的凭据，请重试。")
            }
            sources.remove(wifi)
        }
        selected.value = sources.keys.toSet()
        cancel()
    }

    @Synchronized fun clear() {
        for (wifi in listOf(false, true)) {
            try {
                secrets?.delete(wifi)
            } catch (_: Exception) {
                storageWarning.value = "自动查询凭据未能完全清除，请重试。"
            }
        }
        sources.clear()
        selected.value = emptySet()
        cancel()
    }

    fun cancel() { generation.incrementAndGet() }

    // Complete all requested lookups before committing either result to the runtime.
    fun prepare(point: LatLon, sdk: Int, query: (LatLon, Boolean, String, String) -> AreaResult =
        { p, wifi, name, key -> AreaLookup.query(p, wifi, name, key, sdk = sdk) }): (Runtime) -> Runtime {
        val token = generation.incrementAndGet()
        val snapshot = synchronized(this) { sources.toMap() }
        fun checkCurrent() {
            if (token != generation.get()) fail("自动查询已取消，请重新开始。")
        }
        val updates = snapshot.map { (wifi, auth) ->
            checkCurrent()
            val label = if (wifi) "WiGLE" else "OpenCelliD"
            val result = try {
                query(point, wifi, auth.name, auth.key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail("$label 查询失败，请检查网络、凭据和配额，或关闭自动查询后重试。")
            }
            checkCurrent()
            val cells = buildSimCells(result.cells, sdk)
            val scan = buildSimWifiScan(result.wifi)
            if (if (wifi) scan.isEmpty() else cells.isEmpty()) fail("$label 附近没有可用记录，请换点或关闭自动查询。")
            val apply: (Runtime) -> Runtime = { r ->
                if (wifi) r.copy(wifi = primaryWifi(scan), wifiScan = scan, wifiEnabled = true, wifiPresetId = "", environmentName = "")
                else r.copy(cells = cells, cellEnabled = true, cellPresetId = "", environmentName = "")
            }
            apply
        }
        return { r ->
            checkCurrent()
            updates.fold(r) { current, update -> update(current) }
        }
    }
}
