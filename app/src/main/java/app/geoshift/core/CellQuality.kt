package app.geoshift.core

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** LTE reference signal or NR synchronization signal. Store LTE SNR in tenths of a dB. */
@Serializable
data class CellQuality(
    val rsrq: Int? = null,
    val snrTenths: Int? = null,
    val rssi: Int? = null,
    val cqi: Int? = null,
) {
    fun validated(type: CellType): CellQuality? {
        val valid = when (type) {
            CellType.LTE -> CellQuality(rsrq?.takeIf { it in -34..3 }, snrTenths?.takeIf { it in -200..300 },
                rssi?.takeIf { it in -113..-51 }, cqi?.takeIf { it in 0..15 })
            CellType.NR -> CellQuality(rsrq?.takeIf { it in -43..20 }, snrTenths?.takeIf { it in -230..400 })
            else -> return null
        }
        return valid.takeUnless { it.rsrq == null && it.snrTenths == null && it.rssi == null && it.cqi == null }
    }

    fun withMissingFrom(other: CellQuality?) = if (other == null) this else CellQuality(
        rsrq ?: other.rsrq, snrTenths ?: other.snrTenths, rssi ?: other.rssi, cqi ?: other.cqi,
    )

    fun lteSnr(sdk: Int): Int? = snrTenths?.let { if (sdk < 30) it else (it / 10.0).roundToInt() }

    companion object {
        fun lteSnrTenths(raw: Int?, sdk: Int): Int? = if (sdk < 30) raw?.takeIf { it in -200..300 }
            else raw?.takeIf { it in -20..30 }?.times(10)
    }
}
