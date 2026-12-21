package app.geoshift.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.runtime.*
import app.geoshift.data.Backup
import app.geoshift.data.formatStorageSize
import app.geoshift.ui.AppViewModel
import app.geoshift.ui.RestoreDialog
import app.geoshift.ui.components.*

@Composable
internal fun HistorySettings(vm: AppViewModel) {
    val history = vm.engine.history
    val enabled by history.enabled.collectAsState()
    val files by history.entries.collectAsState()
    var preview by remember { mutableStateOf<Backup.V3?>(null) }
    var clear by remember { mutableStateOf(false) }
    SettingRow("本机自动备份", "数据变更后保留最近 5 份，卸载时删除。请另行导出重要数据。",
        value = if (enabled) "已开启" else "已关闭", icon = Icons.Rounded.Download,
        onClick = { vm.run { history.toggle(!enabled) } })
    RowDivider()
    SettingRow("立即创建本机备份", "点击下方历史记录预览和合并恢复", icon = Icons.Rounded.Download,
        onClick = { vm.run("本机备份已校验") { history.save() } })
    files.forEach { file ->
        RowDivider()
        SettingRow(formatTime(file.nameWithoutExtension.toLong()), value = formatStorageSize(file.length()),
            icon = Icons.Rounded.Download, onClick = {
                vm.run<Backup.V3>(onDone = { preview = it }) { history.read(file) }
            })
    }
    if (files.isNotEmpty()) {
        RowDivider()
        SettingRow("清空本机备份", icon = Icons.Rounded.Download, onClick = { clear = true })
    }
    if (clear) ConfirmDialog("清空本机备份？", "将关闭自动备份并永久删除本机历史，不影响当前记录和导出的文件。",
        confirm = "清空", danger = true, onDismiss = { clear = false }) {
        vm.run("本机备份已清空") { history.clear() }
    }
    preview?.let { RestoreDialog(vm, it, false) { preview = null } }
}
