package app.geoshift.core

import java.math.BigDecimal

internal fun mhz(khz: Int): String = BigDecimal.valueOf(khz.toLong(), 3).stripTrailingZeros().toPlainString()

internal data class CellRadio(val khz: Int, val duplex: String?, val lteBand: Int? = null) {
    fun label() = listOfNotNull(lteBand?.let { "B$it" }, "${mhz(khz)} MHz", duplex).joinToString(" · ")
}

private data class LteBand(val number: Int, val range: IntRange, val baseKhz: Int)

// 3GPP TS 36.101 §5.7.3. Downlink EARFCN offsets, excluding supplementary-only bands.
private val lteBands = listOf(
    LteBand(1, 0..599, 2110000),
    LteBand(2, 600..1199, 1930000),
    LteBand(3, 1200..1949, 1805000),
    LteBand(4, 1950..2399, 2110000),
    LteBand(5, 2400..2649, 869000),
    LteBand(6, 2650..2749, 875000),
    LteBand(7, 2750..3449, 2620000),
    LteBand(8, 3450..3799, 925000),
    LteBand(9, 3800..4149, 1844900),
    LteBand(10, 4150..4749, 2110000),
    LteBand(11, 4750..4949, 1475900),
    LteBand(12, 5010..5179, 729000),
    LteBand(13, 5180..5279, 746000),
    LteBand(14, 5280..5379, 758000),
    LteBand(17, 5730..5849, 734000),
    LteBand(18, 5850..5999, 860000),
    LteBand(19, 6000..6149, 875000),
    LteBand(20, 6150..6449, 791000),
    LteBand(21, 6450..6599, 1495900),
    LteBand(22, 6600..7399, 3510000),
    LteBand(23, 7500..7699, 2180000),
    LteBand(24, 7700..8039, 1525000),
    LteBand(25, 8040..8689, 1930000),
    LteBand(26, 8690..9039, 859000),
    LteBand(27, 9040..9209, 852000),
    LteBand(28, 9210..9659, 758000),
    LteBand(30, 9770..9869, 2350000),
    LteBand(31, 9870..9919, 462500),
    LteBand(33, 36000..36199, 1900000),
    LteBand(34, 36200..36349, 2010000),
    LteBand(35, 36350..36949, 1850000),
    LteBand(36, 36950..37549, 1930000),
    LteBand(37, 37550..37749, 1910000),
    LteBand(38, 37750..38249, 2570000),
    LteBand(39, 38250..38649, 1880000),
    LteBand(40, 38650..39649, 2300000),
    LteBand(41, 39650..41589, 2496000),
    LteBand(42, 41590..43589, 3400000),
    LteBand(43, 43590..45589, 3600000),
    LteBand(44, 45590..46589, 703000),
    LteBand(45, 46590..46789, 1447000),
    LteBand(46, 46790..54539, 5150000),
    LteBand(47, 54540..55239, 5855000),
    LteBand(48, 55240..56739, 3550000),
    LteBand(49, 56740..58239, 3550000),
    LteBand(50, 58240..59089, 1432000),
    LteBand(51, 59090..59139, 1427000),
    LteBand(52, 59140..60139, 3300000),
    LteBand(53, 60140..60254, 2483500),
    LteBand(65, 65536..66435, 2110000),
    LteBand(66, 66436..67335, 2110000),
    LteBand(68, 67536..67835, 753000),
    LteBand(70, 68336..68585, 1995000),
    LteBand(71, 68586..68935, 617000),
    LteBand(72, 68936..68985, 461000),
    LteBand(73, 68986..69035, 460000),
    LteBand(74, 69036..69465, 1475000),
    LteBand(85, 70366..70545, 728000),
    LteBand(87, 70546..70595, 420000),
    LteBand(88, 70596..70645, 422000),
)

internal fun CellType.radioAt(channel: Int): CellRadio? = when (this) {
    CellType.LTE -> lteBands.firstOrNull { channel in it.range }?.let {
        CellRadio(it.baseKhz + (channel - it.range.first) * 100,
            if (it.number in 33..53) "TDD" else "FDD", it.number)
    }
    CellType.NR -> {
        // TS 38.104 §5.4.2.1: overlapping NR bands cannot always identify a duplex mode.
        val khz = when (channel) {
            in 0..599999 -> channel * 5
            in 600000..2016666 -> 3000000 + (channel - 600000) * 15
            in 2016667..3279165 -> 24250080 + (channel - 2016667) * 60
            else -> null
        }
        val mode = when (channel) {
            in 620000..680000, in 693334..733333, in 460000..480000, in 499200..523999 -> "TDD"
            in 422000..434000, in 361000..376000, in 184000..192000, in 151600..160600 -> "FDD"
            else -> null
        }
        khz?.takeIf { it > 0 }?.let { CellRadio(it, mode) }
    }
    CellType.GSM -> when (channel) {
        in 0..124 -> CellRadio(935000 + 200 * channel, "FDD")
        in 128..251 -> CellRadio(869200 + 200 * (channel - 128), "FDD")
        in 811..885 -> CellRadio(1805200 + 200 * (channel - 512), "FDD")
        in 975..1023 -> CellRadio(935000 + 200 * (channel - 1024), "FDD")
        else -> null // ARFCN 512–810 can be DCS or PCS.
    }
    else -> null
}

internal fun CellType.bandwidthOptions(channel: Int): List<Int> = when (this) {
    CellType.LTE -> when (radioAt(channel)?.lteBand) {
        1, 7, 38, 39, 40, 41 -> listOf(5000, 10000, 15000, 20000)
        5, 8 -> listOf(1400, 3000, 5000, 10000)
        34 -> listOf(5000, 10000, 15000)
        else -> listOf(1400, 3000, 5000, 10000, 15000, 20000)
    }
    CellType.NR -> if (channel >= 2016667) listOf(50000, 100000, 200000, 400000)
        else listOf(5000, 10000, 15000, 20000, 25000, 30000, 40000, 50000, 60000, 70000, 80000, 90000, 100000)
    else -> emptyList()
}

internal fun CellSpec.playbackBandwidth(): Int? = if (type == CellType.NR)
    bandwidthKhz?.takeIf { it in type.bandwidthOptions(channel) } else type.validBandwidth(bandwidthKhz)
