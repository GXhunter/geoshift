package app.geoshift.ui.map

import android.content.Context
import androidx.core.content.edit
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Lesson(val title: String, val hint: String) {
    PICK("选一个地点", "点高亮的图钉，选中示例地点。平时也可以直接点地图或搜索地址。"),
    START("从选中的地点开始", "点高亮按钮立即开始。平时只想保存起点时，可以选「设为模拟点」。"),
    CHECK("核对当前位置", "固定点模拟时，点「确认位置」重新发送坐标，查看系统或模块的回执。"),
    STOP("结束定位模拟", "示例位置已确认。点红色方块停止。查看真实位置不会自动停止模拟。"),
    DONE("练习完成", "长按地图工具可查看用途，长按 ＋ 或 − 可连续缩放。想再试一次，打开「设置 → 新手教程」。"),
}

// This dialog has no access to the engine. Only the controls are shared with the live map.
@Composable
internal fun PointTutorial(practicing: Boolean, offer: Boolean, onPractice: (Boolean) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("tutorial", Context.MODE_PRIVATE) }
    var seen by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(offer, practicing) {
        if (practicing || !offer || seen != null) return@LaunchedEffect
        val alreadyOffered = withContext(Dispatchers.IO) { prefs.getBoolean("point_offered", false) }
        // Avoid opening a second window during the initial map layout and GL surface setup.
        if (!alreadyOffered) repeat(3) { withFrameNanos { } }
        if (seen == null) seen = alreadyOffered
    }
    fun acknowledge(start: Boolean) {
        if (seen != true) {
            seen = true
            prefs.edit { putBoolean("point_offered", true) }
        }
        onPractice(start)
    }
    if (!practicing) {
        if (offer && seen == false) AlertDialog(
            onDismissRequest = { acknowledge(false) },
            title = { Text("四步学会定位") },
            text = { Text("跟着高亮按钮走四步，学会选点、开始、确认和停止。练习不会修改定位，跳过后也可以在设置中打开。") },
            confirmButton = { Button(onClick = { acknowledge(true) }) { Text("开始练习") } },
            dismissButton = { TextButton(onClick = { acknowledge(false) }) { Text("跳过") } },
        )
        return
    }

    var lesson by rememberSaveable { mutableStateOf(Lesson.PICK) }
    val current = lesson
    val done = current == Lesson.DONE
    fun exit() = acknowledge(false)
    fun advance() {
        if (lesson != current) return
        if (done) exit() else lesson = Lesson.entries[current.ordinal + 1]
    }
    Dialog(onDismissRequest = ::exit, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .30f)), contentAlignment = Alignment.Center) {
            key(current) {
                Column(
                    Modifier.widthIn(max = 440.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (done) "新手教程" else "定位练习  ${current.ordinal + 1} / ${Lesson.DONE.ordinal}",
                                    Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge)
                                TextButton(onClick = ::exit) { Text("退出") }
                            }
                            Text(current.title, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                            Text(current.hint, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(12.dp))
                            Text("仅供练习 · 不改变定位或正在运行的任务",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Spacer(Modifier.weight(1f))
                    val ring = Modifier.border(2.dp, MaterialTheme.colorScheme.primary,
                        if (current == Lesson.START) MaterialTheme.shapes.extraLarge else CircleShape).padding(6.dp)
                    when (current) {
                        Lesson.PICK -> Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
                            FilledIconButton(onClick = ::advance, modifier = ring.size(56.dp)) {
                                Icon(Icons.Rounded.Place, "选择示例地点", Modifier.size(32.dp))
                            }
                        }
                        Lesson.DONE -> Button(onClick = ::exit) { Text("完成并返回地图") }
                        else -> Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 4.dp) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text("示例地点 · 中心公园", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(12.dp))
                                if (current == Lesson.START) {
                                    StartHereButton(false, ring, ::advance)
                                } else Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (current == Lesson.CHECK) "等待确认" else "练习已确认",
                                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    if (current == Lesson.CHECK) ConfirmLocationButton(false, ring, ::advance)
                                    else PointToggle(true, ring, ::advance)
                                }
                            }
                        }
                    }
                    if (current == Lesson.PICK || done) Spacer(Modifier.weight(1f))
                    Spacer(Modifier.height(76.dp))
                }
            }
        }
    }
}
