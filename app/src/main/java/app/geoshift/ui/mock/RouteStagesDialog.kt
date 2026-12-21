package app.geoshift.ui.mock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.geoshift.core.RouteStage
import app.geoshift.core.parseStages
import app.geoshift.data.SavedRoute

@Composable
internal fun RouteStagesDialog(route: SavedRoute, close: () -> Unit, save: (List<RouteStage>) -> Unit) {
    var text by remember(route) { mutableStateOf(route.stages.joinToString("; ") { "${it.end},${it.kmh},${it.seconds}" }) }
    val stages = remember(text) { parseStages(text) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("设置分段速度与停留") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("依次输入终点百分比、速度（km/h）、停留秒数。用分号隔开各段，留空恢复全程默认速度。")
                OutlinedTextField(text, { if (it.length <= 512) text = it }, minLines = 2,
                    placeholder = { Text("30,5,20；80,12,0") }, isError = stages == null)
                if (stages == null) Text("最多 20 段。终点为递增整数 1–100，速度 0.1–3600，停留 0–3600 秒，终点 100% 请填 0 秒。", color = MaterialTheme.colorScheme.error)
                else {
                    var start = 0
                    for (stage in stages) {
                        Text("$start% → ${stage.end}%   ${stage.kmh} km/h · 停 ${stage.seconds} 秒")
                        start = stage.end
                    }
                    if (start < 100) Text("$start% → 100%   默认速度")
                }
                Text("按单程长度划分，循环包含返回起点的路段。速度和停留时长会随路线节奏略有变化。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = stages != null, onClick = { stages?.let(save) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}
