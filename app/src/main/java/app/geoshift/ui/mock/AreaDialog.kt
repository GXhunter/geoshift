package app.geoshift.ui.mock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.geoshift.core.LatLon
import app.geoshift.data.UserError
import app.geoshift.data.net.AreaLookup
import app.geoshift.data.net.AreaResult
import app.geoshift.ui.AppViewModel
import app.geoshift.ui.components.Segmented
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun AreaDialog(point: LatLon, vm: AppViewModel, close: () -> Unit) {
    var wifi by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var key by remember(wifi) { mutableStateOf("") }
    var result by remember(wifi, name, key) { mutableStateOf<AreaResult?>(null) }
    var error by remember(wifi, name, key) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val auto = vm.engine.autoArea
    val sources by auto.enabled.collectAsState()
    val current = result
    val ready = current != null && (current.wifi.isNotEmpty() || current.cells.isNotEmpty())
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("在线查询附近环境") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Segmented(listOf("OpenCelliD", "WiGLE"), if (wifi) 1 else 0) { if (!busy) wifi = it == 1 }
                Text(String.format(Locale.ROOT, "主位置快照  %.5f, %.5f", point.lat, point.lon))
                Text("查询会向所选服务发送该点周围的范围及凭据，可能消耗配额。仅开启自动查询时在本机加密保存凭据。")
                if (wifi) OutlinedTextField(name, { name = it }, label = { Text("API Name") },
                    singleLine = true, enabled = !busy)
                OutlinedTextField(key, { key = it }, label = { Text(if (wifi) "API Token" else "API Key") },
                    singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation())
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("开始模拟时自动查询并应用", Modifier.weight(1f))
                    Switch(checked = wifi in sources, enabled = !busy, onCheckedChange = { on ->
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { auto.configure(wifi, on, name, key) }
                                if (!on) { key = ""; name = "" }
                                error = ""
                            } catch (e: UserError) {
                                error = e.message.orEmpty()
                            } finally {
                                busy = false
                            }
                        }
                    })
                }
                Text("重启应用后仍保持开启，关闭开关即删除该服务凭据。每次从停止状态启动点位或路线时查询一次。失败或无结果会取消启动。")
                if (wifi in sources) Text("已启用。更换凭据请先关闭开关。")
                TextButton(onClick = {
                    val url = if (wifi) "https://wigle.net/account" else "https://opencellid.org/"
                    runCatching { uri.openUri(url) }.onFailure { vm.toast("请在浏览器打开 $url") }
                }) { Text(if (wifi) "WiGLE 账号与密钥 ↗" else "数据来源 OpenCelliD ↗") }
                if (!wifi) TextButton(onClick = {
                    runCatching { uri.openUri("https://creativecommons.org/licenses/by-sa/4.0/") }
                }) { Text("CC BY-SA 4.0 ↗") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                if (current != null) {
                    if (!ready) Text("附近没有可用记录。")
                    else {
                        Text(if (wifi) "共 ${current.wifi.size} 个热点" else "共 ${current.cells.size} 个小区，最近一项作为主小区")
                        current.cells.take(4).forEach { Text("${it.type} · ${it.mcc}-${it.mnc} · ${it.cid}") }
                        current.wifi.take(4).forEach { Text("${it.ssid.ifBlank { "隐藏网络" }} · ${it.frequency} MHz", maxLines = 1) }
                        Text("数据库记录可能过时，缺失信号强度使用默认值。应用后会替换并开启该类模拟，所有选中的应用共用。")
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy && key.isNotBlank() && (!wifi || name.isNotBlank()), onClick = {
                if (ready && current != null) {
                    vm.run<String>(onDone = { vm.toast(it) }) {
                        if (wifi) applyScannedWifi(current.wifi) else applyScannedCells(current.cells)
                    }
                    close()
                } else {
                    busy = true
                    error = ""
                    scope.launch {
                        try {
                            result = withContext(Dispatchers.IO) { AreaLookup.query(point, wifi, name.trim(), key.trim(), android.os.Build.VERSION.SDK_INT) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: UserError) {
                            error = e.message ?: "查询失败"
                        } catch (_: Exception) {
                            error = "查询失败，请检查网络和服务响应。"
                        } finally {
                            busy = false
                        }
                    }
                }
            }) { Text(if (ready) "应用并开启" else "查询") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}
