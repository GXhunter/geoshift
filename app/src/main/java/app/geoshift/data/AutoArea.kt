package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.data.net.AreaLookup
import app.geoshift.data.net.AreaResult
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Explicit opt-in for this process only. Neither secrets nor enabled flags enter backups. */
internal class AutoArea {
    private class Credentials(val name: String, val key: String)
    private val sources = mutableMapOf<Boolean, Credentials>()
    private val selected = MutableStateFlow<Set<Boolean>>(emptySet())
    val enabled = selected.asStateFlow()
    private val generation = AtomicLong()

    @Synchronized fun configure(wifi: Boolean, on: Boolean, name: String = "", key: String = "") {
        if (on) {
            if (key.isBlank() || wifi && (name.isBlank() || ':' in name)) fail("请检查 API 凭据。")
            sources[wifi] = Credentials(name.trim(), key.trim())
        } else sources.remove(wifi)
        selected.value = sources.keys.toSet()
        cancel()
    }

    @Synchronized fun clear() {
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
