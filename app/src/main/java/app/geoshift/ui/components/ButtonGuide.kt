package app.geoshift.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private data class GuideItem(val icon: ImageVector, val title: String, val hint: String)

internal enum class GuidePage(val heading: String) {
    POINT("选点与确认"), MAP("地图两侧的按钮"), ROUTE("路线与更多工具"), CONSOLE("控制台快捷操作"),
}

private val instructions = with(Icons.Rounded) {
    mapOf(
        GuidePage.POINT to listOf(
            GuideItem(Search, "选一个地点", "点地图或搜索地址、坐标，先核对底部卡片里的地点。"),
            GuideItem(PinDrop, "设为模拟点", "只保存起点。准备好后，点底部三角形开始。"),
            GuideItem(PlayArrow, "从这里开始模拟", "立即开始。模拟中想换位置，选新地点后点「移到这里」。"),
            GuideItem(Check, "确认位置", "固定点模拟时，点底部同名按钮重新发送坐标。确认结果来自系统或模块，其他应用可能还要刷新。"),
            GuideItem(Stop, "停止模拟", "点红色方块结束定位模拟。"),
        ),
        GuidePage.MAP to listOf(
            GuideItem(PinDrop, "右侧 · 回到模拟位置", "把地图移回模拟点，方便查看当前坐标。"),
            GuideItem(MyLocation, "右侧 · 真实位置", "查看手机位置。模拟中可能显示开始前的位置，模拟会继续。"),
            GuideItem(Add, "右侧 · 放大和缩小", "点 ＋ 放大，点 − 缩小。长按可连续缩放。"),
            GuideItem(Layers, "左侧 · 地图图层", "切换地图来源，已选位置保持不变。"),
        ),
        GuidePage.ROUTE to listOf(
            GuideItem(Route, "路线编辑", "点左侧路线图标，再按顺序点地图添加至少两个节点，点「保存」或「开始」。"),
            GuideItem(Pause, "暂停与继续", "路线运行中点双竖线暂停，点三角形继续。"),
            GuideItem(MoreHoriz, "更多工具", "点左侧三个点展开下面两项，再点一次收起。"),
            GuideItem(Radar, "历史采集点", "显示或隐藏已记录的环境点，点标记可查看详情。"),
            GuideItem(SportsEsports, "摇杆", "打开悬浮摇杆，推杆移动模拟位置。"),
        ),
        GuidePage.CONSOLE to listOf(
            GuideItem(LocationOn, "单点定位", "在选好的位置开启或停止定点模拟。"),
            GuideItem(Wifi, "Wi-Fi", "进入热点列表，添加热点或调整信号。"),
            GuideItem(CellTower, "基站", "点「添加基站」，按需要选择主小区或邻区模板。"),
            GuideItem(SatelliteAlt, "卫星", "开启或关闭卫星模拟。灰色表示当前不可用。"),
            GuideItem(Radar, "记录环境", "先停止模拟和自动采集，再点这里命名并保存。到「收藏 → 环境」查看。"),
            GuideItem(Stop, "全部停止", "点右上角「全部停止」，同时结束模拟和自动采集。"),
        ),
    )
}

@Composable
internal fun ButtonGuide(start: GuidePage = GuidePage.POINT, onPractice: (() -> Unit)? = null) {
    var step by rememberSaveable { mutableIntStateOf(-1) }
    TextButton(onClick = { step = 0 }, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, Modifier.size(17.dp))
        Spacer(Modifier.width(4.dp))
        Text("引导", maxLines = 1)
    }
    if (step < 0) return
    val pages = GuidePage.entries
    val page = pages[(start.ordinal + step) % pages.size]
    val last = step == pages.lastIndex
    AlertDialog(
        onDismissRequest = { step = -1 },
        title = {
            Column {
                Text("按键引导  ${step + 1} / ${pages.size}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(page.heading, style = MaterialTheme.typography.titleLarge)
                if (page == GuidePage.POINT && onPractice != null) {
                    TextButton(onClick = { step = -1; onPractice() }) { Text("动手练习定位") }
                }
            }
        },
        text = {
            key(page) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    instructions.getValue(page).forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(item.icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(item.hint, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { step-- }) { Text(if (step == 0) "关闭" else "上一步") }
        },
        confirmButton = {
            Button(onClick = { step = if (last) -1 else step + 1 }) { Text(if (last) "完成" else "下一步") }
        },
    )
}
