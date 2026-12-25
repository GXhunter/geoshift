package app.geoshift.data.net

import app.geoshift.core.CellType
import app.geoshift.core.Geo
import app.geoshift.core.LatLon
import app.geoshift.data.ScannedCell
import app.geoshift.data.ScannedWifi
import app.geoshift.data.Validate
import app.geoshift.data.fail
import kotlinx.serialization.json.*
import java.net.URLEncoder
import java.util.Base64
import kotlin.math.cos

internal data class AreaResult(val cells: List<ScannedCell> = emptyList(), val wifi: List<ScannedWifi> = emptyList())

internal object AreaLookup {
    fun query(point: LatLon, wifi: Boolean, name: String, key: String,
              sdk: Int = 35, fetch: (String, String?) -> String = ::areaText): AreaResult {
        Validate.coordinate(point)
        if (key.isBlank() || wifi && (name.isBlank() || ':' in name)) fail("请检查 API 凭据。")
        val delta = (if (wifi) 150.0 else 1000.0) / 111320.0
        val width = delta / cos(Math.toRadians(point.lat)).coerceAtLeast(0.1)
        val south = (point.lat - delta).coerceAtLeast(-90.0)
        val north = (point.lat + delta).coerceAtMost(90.0)
        val west = (point.lon - width).coerceAtLeast(-180.0)
        val east = (point.lon + width).coerceAtMost(180.0)
        val raw = if (wifi) {
            val auth = Base64.getEncoder().encodeToString("$name:$key".toByteArray())
            fetch("https://api.wigle.net/api/v2/network/search?latrange1=$south&latrange2=$north" +
                "&longrange1=$west&longrange2=$east&resultsPerPage=50", "Basic $auth")
        } else {
            val encoded = URLEncoder.encode(key, "UTF-8")
            fetch("https://opencellid.org/cell/getInArea?key=$encoded&BBOX=$south,$west,$north,$east&format=json&limit=50", null)
        }
        val root = Json.parseToJsonElement(raw).jsonObject
        if ("error" in root || root.str("success") == "false") fail("查询失败，请检查 API 权限和配额。")
        val rows = root[if (wifi) "results" else "cells"] as? JsonArray ?: fail("服务返回格式异常。")
        val nearby = rows.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val lat = row.str(if (wifi) "trilat" else "lat").toDoubleOrNull() ?: return@mapNotNull null
            val lon = row.str(if (wifi) "trilong" else "lon").toDoubleOrNull() ?: return@mapNotNull null
            if (lat !in south..north || lon !in west..east) return@mapNotNull null
            row to Geo.distance(point, LatLon(lat, lon))
        }.sortedBy { it.second }.take(50).map { it.first }
        if (wifi) return AreaResult(wifi = nearby.mapNotNull { row ->
            val ap = Validate.wifiScanSpec(row.str("ssid"), row.str("netid"), -70,
                row.str("frequency").toIntOrNull() ?: 0) ?: return@mapNotNull null
            ScannedWifi(ap.ssid, ap.bssid, ap.rssi, ap.frequency)
        }.distinctBy { it.bssid })
        val cells = nearby.mapNotNull(::cell).filter { sdk >= 29 || it.type != "NR" }.distinctBy { listOf(it.type, it.mcc, it.mnc, it.area, it.cid) }
        return AreaResult(cells = cells.mapIndexed { i, c -> c.copy(registered = i == 0) })
    }

    private fun JsonObject.str(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun cell(row: JsonObject): ScannedCell? {
        val type = when (row.str("radio").uppercase()) {
            "LTE" -> CellType.LTE
            "GSM" -> CellType.GSM
            "UMTS", "WCDMA" -> CellType.WCDMA
            "NR" -> CellType.NR
            else -> return null
        }
        val mcc = row.str("mcc")
        val mnc = row.str("mnc").takeIf { it.isNotEmpty() }?.padStart(2, '0') ?: return null
        if (!Validate.isValidMcc(mcc) || !Validate.isValidMnc(mnc)) return null
        val cid = row.str("cellid").toLongOrNull() ?: return null
        val tac = row.str("tac").toIntOrNull()?.takeIf { it > 0 && type in listOf(CellType.LTE, CellType.NR) }
        val area = tac ?: row.str("lac").toIntOrNull() ?: return null
        if (cid !in 0..Validate.maxCid(type) || area !in 0..Validate.maxArea(type)) return null
        val dbm = row.str("averageSignalStrength").toIntOrNull()?.takeIf { it in Validate.dbmRange(type) } ?: -85
        return ScannedCell(type.name, mcc, mnc, cid, area, dbm = dbm)
    }
}
