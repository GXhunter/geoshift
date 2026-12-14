package app.geoshift.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.geoshift.data.*
import app.geoshift.data.Backup.groups
import app.geoshift.data.Backup.only

@Composable
internal fun RestoreDialog(vm: AppViewModel, data: Backup.V3, trash: Boolean, close: () -> Unit) {
    val groups = remember(data) { data.groups().filter { (kind, list) ->
        list.isNotEmpty() || (kind == RecordKind.ENVIRONMENTS && data.environmentFolders.isNotEmpty())
    } }
    val state by vm.state.collectAsState()
    val current = state ?: return
    val existing = remember(current.places, current.routes, current.wifiPresets, current.cellPresets, current.environments) {
        mapOf(
            RecordKind.PLACES to current.places, RecordKind.ROUTES to current.routes,
            RecordKind.WIFI to current.wifiPresets, RecordKind.CELLS to current.cellPresets,
            RecordKind.ENVIRONMENTS to current.environments
        ).mapValues { (_, rows) -> rows.mapTo(HashSet()) { it.id } }
    }
    var selected by remember(data) { mutableStateOf(groups.keys.toSet()) }
    var preferences by remember(data) { mutableStateOf(false) }
    var purging by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (purging) "永久清空回收站？" else if (trash) "回收站" else "选择要导入的数据") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (purging) Text("清空后无法恢复。") else {
                    if (groups.isEmpty() && data.preferences == null) Text("没有可恢复的记录。")
                    for ((kind, records) in groups) {
                        val count = remember(data, kind, existing) { records.count { it.id in existing.getValue(kind) } }
                        Row(Modifier.fillMaxWidth().clickable {
                            selected = if (kind in selected) selected - kind else selected + kind
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(kind in selected, null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(kind.label)
                                Text("新增 ${records.size - count} · 覆盖 $count", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (data.preferences != null) {
                        Row(Modifier.fillMaxWidth().clickable { preferences = !preferences }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(preferences, null)
                            Text("外观与摇杆偏好", Modifier.padding(start = 12.dp))
                        }
                    }
                    if (RecordKind.ENVIRONMENTS in selected && data.environmentFolders.isNotEmpty())
                        Text("包含 ${data.environmentFolders.size} 个环境文件夹")
                    if (RecordKind.ROUTES in selected && data.routes.any { it.id == current.runtime.routeId })
                        Text("将重置当前路线，并停止该路线的播放。", color = MaterialTheme.colorScheme.error)
                    if (trash) TextButton(onClick = { purging = true }) { Text("清空回收站") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = purging || preferences || selected.isNotEmpty(), onClick = {
                if (purging) vm.run("回收站已清空") { store.transaction { store.database.purge() } }
                else vm.run<Int>(onDone = { vm.toast("已恢复 $it 条记录") }) {
                    restore(data.only(selected).copy(preferences = data.preferences.takeIf { preferences }), trash)
                }
                close()
            }) { Text(if (purging) "永久删除" else "确认恢复") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}
