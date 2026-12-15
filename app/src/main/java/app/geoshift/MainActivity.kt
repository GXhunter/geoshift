package app.geoshift

import android.Manifest
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.*
import app.geoshift.data.Backup
import app.geoshift.data.formatStorageSize
import app.geoshift.ui.RestoreDialog
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import app.geoshift.ui.GeoshiftApp
import app.geoshift.ui.AppViewModel
import app.geoshift.ui.setup.SystemTarget

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private var permissionAskedAt = 0L

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        vm.refresh()
        // An instant denial means Android did not show the dialog (denied before): send the user to app settings.
        val denied = result.filterValues { !it }.keys
        if (denied.isNotEmpty() && SystemClock.elapsedRealtime() - permissionAskedAt < 600) {
            vm.toast("系统未弹出授权框，请在「权限」中手动允许")
            start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun ask(vararg names: String) {
        permissionAskedAt = SystemClock.elapsedRealtime()
        permissions.launch(arrayOf(*names))
    }

    private var pendingGpxRouteId: String? = null

    private val pendingRestore = mutableStateOf<Backup.V3?>(null)
    private val staged = mutableStateOf<java.io.File?>(null)
    private var exporting: java.io.File? = null

    private val exportDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
        val file = exporting ?: return@registerForActivityResult
        exporting = null
        if (uri == null) file.delete() else vm.run("备份已导出并通过校验") {
            try { copyBackup(file, uri) } finally { file.delete() }
        }
    }

    private val importDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.run<Backup.V3>(onDone = { pendingRestore.value = it }) { preview(uri) }
    }

    private val importGpxDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.run<Pair<String, Int>>(onDone = { (name, count) -> vm.toast("已导入 GPX 路线「$name」（$count 个点）") }) {
            importGpx(uri)
        }
    }

    private val exportGpxDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val id = pendingGpxRouteId
        pendingGpxRouteId = null
        if (uri != null && id != null) vm.run("已导出 GPX 轨迹文件。") { exportGpx(id, uri) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.shortcut.value = intent.action
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) vm.shortcut.value = intent.action
        pendingGpxRouteId = savedInstanceState?.getString(KEY_PENDING_GPX_ID)
        exporting = savedInstanceState?.getString("backupFile")?.let { java.io.File(cacheDir, it) }
        setContent {
            pendingRestore.value?.let { RestoreDialog(vm, it, false) { pendingRestore.value = null } }
            staged.value?.let { file ->
                val cancel = { file.delete(); staged.value = null }
                AlertDialog(onDismissRequest = cancel, title = { Text("导出压缩备份") },
                    text = { Text("文件大小 ${formatStorageSize(file.length())}。包含位置、路线、预设、环境记录、外观与摇杆偏好，不含地图 Key。文件未加密，请妥善保管。") },
                    confirmButton = { TextButton(onClick = {
                        exporting = file
                        staged.value = null
                        exportDoc.launch("geoshift-backup-${System.currentTimeMillis()}.json.gz")
                    }) { Text("选择保存位置") } },
                    dismissButton = { TextButton(onClick = cancel) { Text("取消") } })
            }
            GeoshiftApp(
                vm = vm,
                onOpen = ::open,
                onExport = { vm.run<java.io.File>(onDone = { staged.value = it }) { stageBackup() } },
                onImport = { importDoc.launch(arrayOf("application/gzip", "application/json", "*/*")) },
                onImportGpx = { importGpxDoc.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "*/*")) },
                onExportGpx = { id, name ->
                    pendingGpxRouteId = id
                    val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "route" }
                    exportGpxDoc.launch("$safe.gpx")
                },
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingGpxRouteId?.let { outState.putString(KEY_PENDING_GPX_ID, it) }
    }

    override fun onResume() {
        super.onResume()
        vm.foreground = true
        vm.engine.uiVisible = true
        // The service clock was slow in the background; bring the position up to date now.
        app.geoshift.service.SimulationService.ensure(this)
        if (vm.engine.store.runtime.value.enabled) app.geoshift.service.SimulationService.nudge()
    }

    override fun onPause() {
        vm.foreground = false
        vm.engine.uiVisible = false
        super.onPause()
    }

    private fun open(target: SystemTarget) {
        when (target) {
            SystemTarget.LOCATION_PERMISSION -> ask(
                Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_PHONE_STATE)
            SystemTarget.BACKGROUND_LOCATION -> when {
                Build.VERSION.SDK_INT < 29 -> return
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                    ask(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
                Build.VERSION.SDK_INT == 29 -> ask(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                else -> open(SystemTarget.APP_DETAILS)
            }
            SystemTarget.NOTIFICATION_PERMISSION ->
                if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.POST_NOTIFICATIONS)
            SystemTarget.WIFI_PERMISSION ->
                if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.NEARBY_WIFI_DEVICES)
            SystemTarget.OVERLAY -> start(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            SystemTarget.MOCK_APP -> start(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            SystemTarget.LOCATION_SWITCH -> start(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            SystemTarget.LSPOSED -> openLsposed()
            SystemTarget.APP_DETAILS -> start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    /**
     * Some frameworks ship a launcher app; LSPosed-derived ones (Vector) hide the manager inside the
     * system Shell package. Try both, then explain the remaining ways in.
     */
    private fun openLsposed() {
        for (pkg in listOf("org.matrix.vector.manager", "org.lsposed.manager"))
            packageManager.getLaunchIntentForPackage(pkg)?.let { if (tryStart(it)) return }
        val parasitic = Intent(Intent.ACTION_MAIN)
            .addCategory("org.lsposed.manager.LAUNCH_MANAGER")
            .setComponent(ComponentName("com.android.shell", "com.android.shell.BugreportWarningActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStart(parasitic)) return
        vm.showFrameworkHelp()
    }

    private fun tryStart(intent: Intent): Boolean = try {
        startActivity(intent); true
    } catch (e: Exception) {
        false
    }

    private fun start(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            vm.toast("无法打开此设置，请在系统设置中手动操作。")
        }
    }

    private companion object {
        const val KEY_PENDING_GPX_ID = "pending_gpx_route_id"
    }
}
