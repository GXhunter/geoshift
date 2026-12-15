package app.geoshift.ui.mock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.geoshift.data.*
import app.geoshift.ui.components.IosSwitch
import app.geoshift.ui.components.Segmented
import kotlin.math.roundToInt

@Composable
internal fun WifiDialog(initial: WifiDraft, title: String, onDismiss: () -> Unit, onSave: (String, ScannedWifi) -> Unit) {
    val scan = initial.scan
    val original = remember(scan) { scan?.let(WifiPlan::from) }
    var keepScan by remember { mutableStateOf(scan != null && original == null) }
    var plan by remember { mutableStateOf(original ?: WifiPlan()) }
    var name by remember { mutableStateOf(initial.name) }
    var ssid by remember { mutableStateOf(initial.ssid) }
    var bssid by remember { mutableStateOf(initial.bssid) }
    var rssi by remember { mutableIntStateOf(scan?.rssi ?: -48) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 480.dp).fillMaxWidth().imePadding(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(title, Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(ssid, { ssid = it; error = null }, Modifier.fillMaxWidth(),
                        label = { Text("SSID · 网络名称") }, placeholder = { Text("例如 2F") }, singleLine = true)
                    OutlinedTextField(bssid, {
                        val raw = it.trim().replace("-", ":")
                        bssid = if (raw.matches(Regex("[a-fA-F0-9]{12}"))) raw.chunked(2).joinToString(":") else raw
                        error = null
                    }, Modifier.fillMaxWidth(), label = { Text("BSSID · MAC 地址") },
                        placeholder = { Text("2c:70:4f:01:80:60") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("信号基准", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("$rssi dBm", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(rssi.toFloat(), { rssi = it.roundToInt() }, valueRange = -127f..0f)
                    Hint("回放时，信号强度会围绕基准值自动波动。")
                    HorizontalDivider()
                    if (scan != null && original == null) {
                        Segmented(listOf("保留原参数", "自定义"), if (keepScan) 0 else 1) { keepScan = it == 0 }
                        if (keepScan) Hint(scan.summary().substringAfter(" · "))
                        else Hint("保存后将用下方参数替换原来的射频和安全设置。")
                    }
                    if (!keepScan) WifiSettings(plan) { plan = it }
                    OutlinedTextField(name, { name = it; error = null }, Modifier.fillMaxWidth(),
                        label = { Text("预设名称（选填）") }, placeholder = { Text(ssid.ifBlank { "默认使用 SSID" }) }, singleLine = true)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = {
                        try {
                            val ap = if (keepScan && scan != null) {
                                editedWifi(scan, ssid, bssid, scan.frequency, scan.radio?.modeLabel(), rssi)
                            } else {
                                val radio = plan.radio()
                                editedWifi(null, ssid, bssid, plan.frequency, radio.modeLabel(), rssi).copy(radio = radio)
                            }
                            onSave(Validate.name(name.ifBlank { ssid }), ap)
                        } catch (e: UserError) { error = e.message }
                    }) { Text("保存") }
                }
            }
        }
    }
}

@Composable
private fun WifiSettings(plan: WifiPlan, update: (WifiPlan) -> Unit) {
    val band = plan.band
    Text("无线射频", style = MaterialTheme.typography.titleSmall)
    Segmented(WifiBand.entries.map { it.label }, band.ordinal) {
        val target = WifiBand.entries[it]
        if (target != band) update(plan.tune(channel = if (target == WifiBand.LOW) 6 else 36))
    }
    WifiChoice("信道", band.channels, plan.channel, { "$it · ${band.frequency(it)} MHz" }) {
        update(plan.tune(channel = it))
    }
    WifiChoice("Wi-Fi 标准", band.standards, plan.standard, {
        val mode = when (it) { 4 -> "n"; 5 -> "ac"; else -> "ax" }
        "Wi-Fi $it (802.11$mode)"
    }) { update(plan.tune(standard = it)) }
    Text("频宽 · MHz", style = MaterialTheme.typography.labelLarge)
    Segmented(plan.widths.map { it.toString() }, plan.widths.indexOf(plan.width)) {
        update(plan.tune(width = plan.widths[it]))
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("${plan.start}–${plan.end} MHz · ${plan.width} MHz", style = MaterialTheme.typography.titleSmall)
            Hint("主频 ${plan.frequency} MHz · 中心 ${plan.center} MHz")
            if (plan.width == 160) Hint("覆盖信道 36–64，包含 DFS 信道。")
            if (plan.channel == 165) Hint("信道 165 仅支持 20 MHz。")
        }
    }
    Text("加密方式 · 可多选", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WifiAuth.entries.forEach { key ->
            FilterChip(key in plan.auth, { update(plan.toggle(key)) }, label = { Text(key.label) })
        }
    }
    Hint(when {
        plan.auth.isEmpty() -> "开放网络 · 无加密，WPS 已关闭"
        !plan.allowsWps -> "仅 WPA3 时不支持 WPS。"
        else -> "WPA 和 WPA3 不能同时选择，可分别与 WPA2 混用。"
    })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("WPS", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        IosSwitch(plan.wps, { update(plan.copy(wps = it)) }, enabled = plan.allowsWps)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WifiChoice(title: String, options: List<Int>, selected: Int, label: (Int) -> String, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable { open = true }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(label(selected) + "  ▾", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 300.dp)) {
            options.forEach { value ->
                DropdownMenuItem(text = { Text(label(value)) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}
