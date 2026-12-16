package app.geoshift.ui.map

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.geoshift.core.LatLon
import app.geoshift.data.EnvironmentRecord
import app.geoshift.data.NearbyEnvironment
import app.geoshift.data.nearbyEnvironments
import app.geoshift.ui.components.formatDistance
import app.geoshift.ui.components.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BorrowEnvironmentDialog(
    target: LatLon,
    records: List<EnvironmentRecord>,
    running: Boolean,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val options by produceState<List<NearbyEnvironment>?>(null, target, records) {
        value = null
        value = withContext(Dispatchers.Default) { nearbyEnvironments(target, records, Build.VERSION.SDK_INT) }
    }
    var selected by remember(target) { mutableStateOf<String?>(null) }
    val rows = options.orEmpty()
    val chosen = if (selected == null) rows.firstOrNull() else rows.find { it.record.id == selected }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("借用附近环境") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    options == null -> Text("正在查找采集记录…")
                    rows.isEmpty() -> Text("没有可借用的记录。请先到「控制台」记录环境，再回到地图选点。")
                    else -> {
                        Text("定位保留在选中位置。按距离显示最近的 ${rows.size} 条记录，未采集的项目会清空。")
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (item in rows) {
                                val record = item.record
                                val active = item == chosen
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerLow,
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) {
                                            selected = record.id
                                        }.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(record.name, style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text("${formatDistance(item.metres)} · ${formatTime(record.createdAt)}",
                                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            Text("基站 ${item.cells} · Wi-Fi ${item.wifi} · 卫星 ${record.gnss?.scene?.label ?: "未采集"}",
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        RadioButton(active, onClick = null)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (rows.isNotEmpty()) TextButton(enabled = chosen != null, onClick = { chosen?.let { onApply(it.record.id) } }) {
                Text(if (running) "移到这里并借用" else "借用并开始")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (rows.isEmpty()) "关闭" else "取消") } },
    )
}
