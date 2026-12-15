package app.geoshift.data

import app.geoshift.core.WifiRadio

internal enum class WifiBand(val label: String, val channels: List<Int>, val standards: List<Int>) {
    LOW("2.4 GHz", (1..13).toList(), listOf(4, 6)),
    HIGH("5 GHz", listOf(36, 40, 44, 48, 149, 153, 157, 161, 165), listOf(4, 5, 6));

    fun frequency(channel: Int) = (if (this == LOW) 2407 else 5000) + channel * 5
}

internal enum class WifiAuth(val label: String) { WPA("WPA"), WPA2("WPA2"), WPA3("WPA3") }

internal data class WifiPlan(
    val channel: Int = 6,
    val width: Int = 20,
    val standard: Int = 6,
    val auth: Set<WifiAuth> = setOf(WifiAuth.WPA2),
    val wps: Boolean = false,
    val lowerExtension: Boolean = false,
    val neighborReport: Boolean = false,
    val bssTransition: Boolean = false,
) {
    val band get() = if (channel <= 13) WifiBand.LOW else WifiBand.HIGH
    val frequency get() = band.frequency(channel)
    val widths get() = when {
        channel == 165 -> listOf(20)
        band == WifiBand.LOW || standard == 4 -> listOf(20, 40)
        channel >= 149 -> listOf(20, 40, 80)
        else -> WIDTHS
    }

    // 2.4 GHz uses a secondary channel four channel numbers away.
    val center get() = when {
        width == 20 -> frequency
        band == WifiBand.LOW -> frequency + if (channel >= 10 || (channel >= 5 && lowerExtension)) -10 else 10
        width == 160 -> 5250 // 36–64, including DFS secondary channels
        width == 80 -> if (channel < 149) 5210 else 5775
        else -> frequency + if (channel in listOf(36, 44, 149, 157)) 10 else -10
    }
    val start get() = center - width / 2
    val end get() = center + width / 2
    val recommend20 get() = channel in 10..13
    val allowsWpa3 get() = standard != 4
    val allowsWps get() = auth.isNotEmpty() && auth != setOf(WifiAuth.WPA3)

    fun tune(channel: Int = this.channel, standard: Int = this.standard, width: Int = this.width): WifiPlan {
        val next = copy(channel = channel, lowerExtension = channel == this.channel && lowerExtension)
        val tuned = next.copy(standard = standard.takeIf { it in next.band.standards } ?: 6)
        // Keep protected networks protected when leaving SAE-only mode.
        val keys = if (!tuned.allowsWpa3 && WifiAuth.WPA3 in auth)
            auth - WifiAuth.WPA3 + WifiAuth.WPA2 else auth
        return tuned.copy(
            width = tuned.widths.last { it <= width },
            auth = keys,
            neighborReport = tuned.standard == 6 && neighborReport,
            bssTransition = tuned.standard == 6 && bssTransition,
        )
    }

    fun toggle(key: WifiAuth): WifiPlan {
        if (key == WifiAuth.WPA3 && !allowsWpa3) return this
        val keys = when {
            key in auth -> auth - key
            key == WifiAuth.WPA -> auth - WifiAuth.WPA3 + key
            key == WifiAuth.WPA3 -> auth - WifiAuth.WPA + key
            else -> auth + key
        }
        val next = copy(auth = keys)
        return next.copy(wps = wps && next.allowsWps)
    }

    private fun capabilities() = buildString {
        if (WifiAuth.WPA in auth) append("[WPA-PSK-CCMP]")
        if (WifiAuth.WPA2 in auth) append("[WPA2-PSK-CCMP]")
        when {
            auth.size == 2 && WifiAuth.WPA3 in auth -> append("[RSN-PSK+SAE-CCMP][MFPC]")
            WifiAuth.WPA3 in auth -> append("[RSN-SAE-CCMP][MFPR][MFPC]")
            WifiAuth.WPA2 in auth -> append("[RSN-PSK-CCMP]")
        }
        if (wps) append("[WPS]")
        append("[ESS]")
    }

    fun radio(): WifiRadio {
        if (channel !in band.channels || standard !in band.standards || width !in widths)
            fail("请检查信道、频宽和 Wi-Fi 标准。")
        if (standard != 6 && (neighborReport || bssTransition)) fail("请先选择 Wi-Fi 6。")
        if (((WifiAuth.WPA in auth || !allowsWpa3) && WifiAuth.WPA3 in auth) || (wps && !allowsWps))
            fail("请检查加密方式和 WPS 设置。")
        return WifiRadio(capabilities(), WIDTHS.indexOf(width), if (width == 20) 0 else center, standard = standard,
            neighborReport = neighborReport, bssTransition = bssTransition)
    }

    companion object {
        private val WIDTHS = listOf(20, 40, 80, 160)

        // Only edit in place when the template can reproduce the original without loss.
        fun from(ap: ScannedWifi): WifiPlan? {
            val radio = ap.radio ?: return null
            val band = WifiBand.entries.firstOrNull { b -> b.channels.any { b.frequency(it) == ap.frequency } } ?: return null
            val channel = band.channels.first { band.frequency(it) == ap.frequency }
            val caps = radio.capabilities ?: return null
            val keys = buildSet {
                if ("[WPA-" in caps) add(WifiAuth.WPA)
                if ("[WPA2-" in caps) add(WifiAuth.WPA2)
                if ("SAE" in caps) add(WifiAuth.WPA3)
            }
            val plan = WifiPlan(channel, WIDTHS.getOrNull(radio.width ?: return null) ?: return null,
                radio.standard ?: return null, keys, "[WPS]" in caps,
                band == WifiBand.LOW && channel in 5..9 && radio.width == 1 && radio.center0 < ap.frequency,
                radio.neighborReport, radio.bssTransition)
            return plan.takeIf { runCatching { it.radio() }.getOrNull() == radio }
        }
    }
}
