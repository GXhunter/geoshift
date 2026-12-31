package app.geoshift.ui.map

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import app.geoshift.core.Geo
import app.geoshift.core.LatLon
import app.geoshift.core.MapFit
import app.geoshift.data.ConsistencyWarning
import app.geoshift.data.Place
import app.geoshift.data.RoadProfile
import app.geoshift.data.SavedRoute
import app.geoshift.data.stopToastMessage
import app.geoshift.map.MapSource
import app.geoshift.ui.AppState
import app.geoshift.ui.AppViewModel
import app.geoshift.ui.components.ConsistencyWarningDialog
import app.geoshift.ui.components.InputDialog
import app.geoshift.ui.components.formatDistance
import app.geoshift.ui.components.formatEnvironmentDetails
import app.geoshift.ui.components.formatTime
import app.geoshift.data.RecordKind
import app.geoshift.data.EnvironmentRecord
import app.geoshift.ui.components.glass
import app.geoshift.ui.theme.Danger
import app.geoshift.ui.theme.isDark
import app.geoshift.ui.theme.palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

/** A favourite location to use as the end of a new route draft starting at the simulated position. */
data class RouteEndRequest(val start: LatLon, val end: LatLon)

private data class EnvironmentRequest(val id: String, val target: LatLon?, val warnings: List<ConsistencyWarning>)

@Composable
fun MapScreen(
    s: AppState,
    vm: AppViewModel,
    contentPadding: PaddingValues,
    centerRequest: CenterRequest?,
    onPractice: () -> Unit,
    onCenter: (CenterRequest) -> Unit,
    onOpenSetup: () -> Unit,
    onOpenAmapKey: () -> Unit = {},
    visible: Boolean = true,
    editRouteRequest: SavedRoute? = null,
    onEditRouteConsumed: () -> Unit = {},
    routeEndRequest: RouteEndRequest? = null,
    onRouteEndConsumed: () -> Unit = {},
    focusedEnvironmentId: String? = null,
    onFocusedEnvironmentConsumed: () -> Unit = {},
) {
    val r = s.runtime
    val lowPerformanceMode = s.settings.lowPerformanceMode
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var selected by remember { mutableStateOf<LatLon?>(null) }
    var batch by remember { mutableStateOf<Set<String>?>(null) }
    var pendingDelete by remember { mutableStateOf<List<EnvironmentRecord>>(emptyList()) }
    var deleting by remember { mutableStateOf(false) }
    var selectedEnvId by remember { mutableStateOf<String?>(null) }
    var envDetail by remember { mutableStateOf<String?>(null) }
    var pendingEnvApply by remember { mutableStateOf<EnvironmentRequest?>(null) }
    var borrowAt by remember { mutableStateOf<LatLon?>(null) }
    var preset by remember { mutableStateOf("") }
    var addressRequest by remember { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingRouteId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingRouteName by rememberSaveable { mutableStateOf("") }
    var showNodes by remember { mutableStateOf(false) }
    var tappedNodeAction by remember { mutableStateOf<Pair<Int, LatLon>?>(null) }
    var backArmedAt by remember { mutableLongStateOf(0L) }
    val draft = remember { mutableStateListOf<LatLon>() }
    val undoStack = remember { mutableStateListOf<List<LatLon>>() }
    var editorSession by remember { mutableIntStateOf(0) }

    val redoStack = remember { mutableStateListOf<List<LatLon>>() }
    fun pushUndo() {
        redoStack.clear()
        undoStack.add(draft.toList())
        if (undoStack.size > 30) undoStack.removeAt(0)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var editCoordinate by remember { mutableStateOf<LatLon?>(null) }
    var longPressed by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf<String?>(null) }
    var routeDialog by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var mapMenu by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var keyHintGeneration by remember { mutableStateOf<Int?>(null) }
    val camera = remember { MapCamera(r.position) }
    var mapBearing by remember { mutableDoubleStateOf(0.0) }
    var localMap by remember(s.settings.mapSource) { mutableStateOf(false) }
    var retryStyle by remember { mutableIntStateOf(0) }
    var creditHeight by remember { mutableIntStateOf(0) }
    var bottomCardHeight by remember { mutableIntStateOf(0) }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    // Height of the top overlay (search bar + history / tip / results), so the right-hand tools start below it.
    var topOverlayHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    // With the user's AMap Android key the AMap layer is the official SDK map; MapLibre otherwise.
    val sdk = vm.engine.amapSdk
    val sdkKey by vm.engine.store.sdkKey.collectAsStateWithLifecycle()
    val sdkKeyRevision by vm.engine.sdkKeyRevision.collectAsStateWithLifecycle()
    // A new selection, retry or provider owns its own state, including repeated taps on the same point.
    var resolvedAddress by remember(selected, addressRequest, sdkKey, sdkKeyRevision, s.settings.privacyAccepted) {
        mutableStateOf<String?>(null)
    }
    val address = preset.ifBlank { resolvedAddress.orEmpty() }
    val addressLoading = selected != null && s.settings.privacyAccepted && preset.isBlank() && resolvedAddress == null
    val sdkStyleId by vm.engine.store.sdkStyleId.collectAsStateWithLifecycle()
    val realPosition by vm.engine.realPosition.collectAsStateWithLifecycle()

    // Poll cached locations only while the normal map is visible in the foreground.
    LaunchedEffect(r.enabled, visible, lowPerformanceMode, lifecycle) {
        if (!r.enabled && visible && !lowPerformanceMode) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                withContext(Dispatchers.IO) { vm.engine.refreshRealPosition() }
                delay(15_000)
            }
        }
    }

    // Open on the phone's real position rather than the last simulated one: once per launch, only when
    // not simulating, and never after the user has moved the map or picked a point meanwhile.
    LaunchedEffect(lowPerformanceMode) {
        if (editing) return@LaunchedEffect
        if (vm.launchCentered) return@LaunchedEffect
        vm.engine.awaitResumedSuspend()
        if (vm.state.value?.runtime?.enabled == true) {
            vm.launchCentered = true
            return@LaunchedEffect
        }
        // Asked afresh: the state's capabilities are still the defaults right after launch.
        if (!withContext(Dispatchers.IO) { runCatching { vm.engine.capabilities(includePing = false).preciseLocation }.getOrDefault(false) }) return@LaunchedEffect
        vm.launchCentered = true
        if (vm.state.value?.runtime?.enabled == true || r.enabled) return@LaunchedEffect
        var shown = camera.target
        fun untouched() = selected == null && vm.state.value?.runtime?.enabled != true &&
            Geo.distance(camera.target, shown) < 30.0
        withContext(Dispatchers.IO) { vm.engine.refreshRealPosition() }
        vm.engine.realPosition.value?.let { if (untouched()) { onCenter(CenterRequest(it)); shown = it } }
        if (lowPerformanceMode) return@LaunchedEffect
        // The cached fix may be old: correct it with a fresh one (silently; up to ~15 s indoors).
        val fresh = try {
            runInterruptible(Dispatchers.IO) { vm.engine.deviceLocation() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@LaunchedEffect
        }
        if (untouched() && Geo.distance(fresh, shown) > 30.0) onCenter(CenterRequest(fresh))
    }

    var sdkFailed by remember(sdkKey, sdkKeyRevision) { mutableStateOf(false) }
    val officialAmap = s.settings.mapSource == MapSource.AMAP && sdkKey.isNotEmpty() && s.settings.privacyAccepted &&
        sdk.mapSupported && !sdkFailed
    // A key that does not authenticate would leave the official map blank: check it first.
    LaunchedEffect(sdkKey, sdkKeyRevision, s.settings.mapSource, officialAmap) {
        if (!officialAmap) return@LaunchedEffect
        val problem = withContext(Dispatchers.IO) { vm.engine.amapKeyProblem() } ?: return@LaunchedEffect
        sdkFailed = true
        vm.toast("高德 Key 不可用，已改用高德瓦片地图。$problem")
    }
    val focus = LocalFocusManager.current

    var searchFocused by remember { mutableStateOf(false) }
    var toolsExpanded by rememberSaveable { mutableStateOf(false) }
    val searchHistory = s.settings.searchHistory
    val saveSearchHistory: (String) -> Unit = { keyword ->
        vm.run { store.updateSettings { it.copy(searchHistory = (listOf(keyword) + it.searchHistory.filter { k -> k != keyword }).take(6)) } }
    }
    val clearSearchHistory: () -> Unit = { vm.run { store.updateSettings { it.copy(searchHistory = emptyList()) } } }

    val doSearch: (String) -> Unit = doSearch@{ kw ->
        focus.clearFocus()
        val keyword = kw.trim()
        if (sdkKey.isEmpty() && searching && keyword == query.trim()) return@doSearch
        val generation = ++searchGeneration
        if (keyword.isEmpty()) {
            vm.toast("请输入地点关键词")
        } else if (!s.settings.privacyAccepted) {
            vm.toast("位置搜索需要联网，请先在设置中同意隐私说明")
        } else {
            saveSearchHistory(keyword)
            searching = true
            vm.run<List<Place>>(
                onDone = {
                    if (searchGeneration == generation) {
                        searching = false
                        results = it
                        if (it.isEmpty()) {
                            if (sdkKey.isEmpty()) keyHintGeneration = generation
                            else vm.toast("未找到相关位置，尝试使用不同的关键词搜索")
                        }
                    }
                },
                onError = { if (searchGeneration == generation) searching = false },
            ) {
                search(keyword, camera.target)
            }
        }
    }

    fun exitRouteEditor() {
        editorSession++
        editing = false
        editingRouteId = null
        editingRouteName = ""
        showNodes = false
        tappedNodeAction = null
        draft.clear()
        undoStack.clear(); redoStack.clear()
    }

    /** Starts a clean route edit, dropping every transient map state left by the previous view. */
    fun beginRouteDraft(nodes: List<LatLon>, routeId: String?, routeName: String) {
        draft.clear()
        draft.addAll(nodes)
        undoStack.clear(); redoStack.clear()
        editingRouteId = routeId
        editingRouteName = routeName
        showNodes = false
        editing = true
        selected = null
        selectedEnvId = null
        batch = null
        pendingDelete = emptyList()
        envDetail = null
        pendingEnvApply = null
        preset = ""
        query = ""
        results = emptyList()
        searching = false
        saveDialog = null
        routeDialog = false
        mapMenu = false
        tappedNodeAction = null
        searchFocused = false
        searchGeneration++
        addressRequest++
        keyHintGeneration = null
        editorSession++
        backArmedAt = 0L
        focus.clearFocus()
    }

    LaunchedEffect(editRouteRequest) {
        val req = editRouteRequest ?: return@LaunchedEffect
        val initialNodes = if (req.profile.road && req.waypoints.isNotEmpty()) req.waypoints else req.points
        beginRouteDraft(initialNodes, req.id, req.name)
        if (s.settings.roadProfile != req.profile) {
            vm.run { store.updateSettings { it.copy(roadProfile = req.profile) } }
        }
        initialNodes.firstOrNull()?.let { onCenter(CenterRequest(it, 15.5)) }
        onEditRouteConsumed()
    }

    LaunchedEffect(routeEndRequest) {
        val req = routeEndRequest ?: return@LaunchedEffect
        if (Geo.distance(req.start, req.end) < 1.0) {
            vm.toast("收藏位置与当前模拟位置相同")
            onRouteEndConsumed()
            return@LaunchedEffect
        }
        beginRouteDraft(listOf(req.start, req.end), null, "")
        // Let the new route editor lay out, then fit the two points into the area it leaves visible.
        withFrameNanos { }
        val widthDp = if (mapSize.width > 0) mapSize.width.toDouble() / density.density else windowInfo.containerSize.width.toDouble() / density.density
        // The retry chip can appear after the camera settles. Reserve its height and the pin caption.
        val inset = with(density) {
            val credit = if (officialAmap) 0 else maxOf(creditHeight, 40.dp.roundToPx())
            credit + 32.dp.roundToPx()
        }
        val bottomPx = maxOf(bottomCardHeight.toDouble(), with(density) { 280.dp.toPx().toDouble() }) + inset
        val minHeightPx = with(density) { 120.dp.toPx().toDouble() }
        val heightPx = if (mapSize.height > 0) {
            (mapSize.height.toDouble() - topOverlayHeight - bottomPx).coerceAtLeast(minHeightPx)
        } else {
            (windowInfo.containerSize.height - with(density) { 300.dp.toPx().toDouble() }).coerceAtLeast(minHeightPx)
        }
        val fit = MapFit.fit(req.start, req.end, (widthDp - 120.0).coerceAtLeast(120.0),
            heightPx / density.density, paddingDp = 20.0, centerShiftDp = (bottomPx - topOverlayHeight) / (2 * density.density))
        onCenter(CenterRequest(fit.center, fit.zoom, bearing = 0.0))
        onRouteEndConsumed()
    }

    LaunchedEffect(focusedEnvironmentId) {
        val envId = focusedEnvironmentId ?: return@LaunchedEffect
        batch = null
        if (editing) exitRouteEditor()
        selected = null
        selectedEnvId = envId
        results = emptyList()
        focus.clearFocus()
        if (!s.settings.showEnvironmentMarkers) {
            vm.run { updateSettings { it.copy(showEnvironmentMarkers = true) } }
        }
        onFocusedEnvironmentConsumed()
    }

    val selectedEnv = remember(selectedEnvId, s.environments) {
        selectedEnvId?.let { id -> s.environments.firstOrNull { it.id == id } }
    }

    // Back closes what is open on the map before leaving the app: results, picked point/env, then route editor.
    BackHandler(enabled = visible && (batch != null || results.isNotEmpty() || selected != null || selectedEnv != null || editing)) {
        when {
            batch != null -> batch = null
            results.isNotEmpty() -> { searchGeneration++; searching = false; results = emptyList(); focus.clearFocus() }
            selected != null -> selected = null
            selectedEnv != null -> selectedEnvId = null
            draft.isEmpty() || SystemClock.elapsedRealtime() - backArmedAt < 2000 -> exitRouteEditor()
            else -> { backArmedAt = SystemClock.elapsedRealtime(); vm.toast("再按一次返回将放弃本次路线编辑") }
        }
    }

    // Road routes: each section between tapped points is snapped to roads in the background.
    val router = vm.engine.router
    val profile = s.settings.roadProfile
    val waypoints = draft.toList()
    // Never draw or start a previous road plan for newly reordered nodes.
    var roadPath by remember(waypoints, profile, editing, editorSession) { mutableStateOf<List<LatLon>?>(null) }
    var roadError by remember(waypoints, profile, editing, editorSession) { mutableStateOf<String?>(null) }
    var roadBusy by remember(waypoints, profile, editing, editorSession) { mutableStateOf(editing && profile.road && waypoints.size >= 2) }
    LaunchedEffect(waypoints, profile, editing, editorSession) {
        roadError = null
        if (!editing || !profile.road || waypoints.size < 2) {
            roadPath = null; roadBusy = false; return@LaunchedEffect
        }
        roadBusy = true
        delay(300)
        try {
            roadPath = router.routeSuspend(profile, waypoints)
            roadBusy = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            roadPath = null; roadError = e.message ?: "道路规划失败"; roadBusy = false
        }
    }

    val currentRoute = s.currentRoute
    val drawLimit = if (lowPerformanceMode) 800 else 3000
    val displayRoute by androidx.compose.runtime.produceState(currentRoute, currentRoute, drawLimit) {
        value = if (currentRoute.size <= drawLimit) currentRoute else withContext(Dispatchers.Default) {
            app.geoshift.core.simplifyRoute(currentRoute, drawLimit)
        }
    }
    val road = profile.road && roadPath != null
    val editRoute = if (road) roadPath!! else waypoints
    val editAnchors = if (road) waypoints else emptyList()
    val editLength = remember(editRoute) { Geo.routeLength(editRoute) }

    // Address of the simulated position for the status card (cancellable, skipped off-tab or during joystick drag).
    var simAddress by remember(r.position, sdkKey, sdkKeyRevision) { mutableStateOf("") }
    val showSimAddress = s.settings.privacyAccepted && !lowPerformanceMode && !r.routeMode
    LaunchedEffect(r.position, r.joystick, visible, showSimAddress, sdkKey, sdkKeyRevision) {
        if (!showSimAddress) { simAddress = ""; return@LaunchedEffect }
        if (!visible || r.joystick) return@LaunchedEffect
        val p = r.position
        if (selected != null && selected == p && address.isNotEmpty()) { simAddress = address; return@LaunchedEffect }
        simAddress = ""
        delay(500)
        val resolved = withContext(Dispatchers.IO) { vm.engine.reverseGeocodeSuspend(p) }
        if (vm.state.value?.runtime?.position == p) simAddress = resolved
    }

    // Reverse-geocode the selected point (cancellable on new tap, shows loading indicator while fetching).
    LaunchedEffect(selected, addressRequest, sdkKey, sdkKeyRevision, s.settings.privacyAccepted) {
        val p = selected ?: return@LaunchedEffect
        if (!s.settings.privacyAccepted || preset.isNotBlank()) return@LaunchedEffect
        if (sdkKey.isBlank()) delay(250)
        resolvedAddress = withContext(Dispatchers.IO) { vm.engine.reverseGeocodeSuspend(p) }
    }

    fun select(p: LatLon, presetAddress: String = "") {
        if (batch != null) return
        selected = p
        selectedEnvId = null
        addressRequest++
        preset = presetAddress
        searchGeneration++
        searching = false
        results = emptyList()
        focus.clearFocus()
    }

    fun selectEnv(id: String) {
        batch?.let { ids ->
            batch = if (id in ids) ids - id else ids + id
            return
        }
        selected = null
        selectedEnvId = id
        searchGeneration++
        searching = false
        results = emptyList()
        focus.clearFocus()
    }

    fun loadEnvironment(request: EnvironmentRequest) {
        vm.run<String>(onDone = { msg ->
            if (selectedEnvId == request.id) selectedEnvId = null
            if (selected == request.target) selected = null
            vm.toast(msg)
        }) { applyEnvironment(request.id, request.target) }
    }

    fun applyEnvWithCheck(envId: String, target: LatLon? = null) {
        vm.run<List<ConsistencyWarning>>(onDone = { warnings ->
            val request = EnvironmentRequest(envId, target, warnings)
            if (warnings.isEmpty()) loadEnvironment(request) else pendingEnvApply = request
        }) { checkEnvironmentConsistency(envId) }
    }

    fun onMapTap(p: LatLon) {
        if (!editing) { select(p); return }
        if (draft.isNotEmpty()) {
            val metersPerPx = 156543.03392 * cos(Math.toRadians(p.lat)) / 2.0.pow(camera.zoom)
            val hitMeters = (metersPerPx * 24.0 * density.density).coerceAtLeast(8.0)
            var nearestIdx = -1
            var nearestDist = Double.MAX_VALUE
            for (i in draft.indices) {
                val d = Geo.distance(p, draft[i])
                if (d <= hitMeters && d < nearestDist) {
                    nearestDist = d
                    nearestIdx = i
                }
            }
            if (nearestIdx >= 0) {
                tappedNodeAction = nearestIdx to p
                return
            }
        }
        pushUndo()
        draft.add(p)
    }

    val shownVirtual = if (r.enabled || r.positionSet) r.position else null
    var overlapping by remember { mutableStateOf<List<EnvironmentRecord>>(emptyList()) }
    fun chooseMarker(id: String) {
        if (editing) return
        val point = s.environments.firstOrNull { it.id == id }?.position ?: return
        val close = s.environments.filter {
            kotlin.math.abs(it.position.lat - point.lat) < 0.0001 && Geo.distance(point, it.position) <= 8
        }
        if (close.size > 1) overlapping = close else selectEnv(id)
    }
    if (overlapping.isNotEmpty()) AlertDialog(
        onDismissRequest = { overlapping = emptyList() },
        title = { Text("附近有 ${overlapping.size} 个采集点") },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                itemsIndexed(overlapping, key = { _, e -> e.id }) { _, e ->
                    Column(Modifier.fillMaxWidth().clickable {
                        selectEnv(e.id)
                        overlapping = emptyList()
                    }.padding(vertical = 10.dp)) {
                        Text(if (e.id in batch.orEmpty()) "✓ ${e.name}" else e.name)
                        Text(formatTime(e.createdAt, "yyyy-MM-dd HH:mm:ss"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { overlapping = emptyList() }) { Text("关闭") } })
    val shownEnvs = if (s.settings.showEnvironmentMarkers) s.environments else emptyList()

    val marked = if (editing) emptySet() else batch ?: setOfNotNull(selectedEnv?.id)
    val picked = remember(batch, shownEnvs) {
        if (batch == null) emptyList() else shownEnvs.filter { it.id in marked }
    }
    LaunchedEffect(visible, s.settings.showEnvironmentMarkers) {
        if (!visible || !s.settings.showEnvironmentMarkers) {
            batch = null
            pendingDelete = emptyList()
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { mapSize = it }) {
        // Let the controls draw before allocating a native GL view. Keep it across tab changes.
        var mountMap by remember { mutableStateOf(false) }
        LaunchedEffect(visible) {
            if (visible && !mountMap) {
                repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                mountMap = true
            }
        }
        if (!mountMap) {
            Text("正在加载地图…", modifier = Modifier.align(Alignment.Center))
        } else if (officialAmap) AmapMap(
            modifier = Modifier.fillMaxSize(), sdk = sdk, keyRevision = sdkKey to sdkKeyRevision,
            virtual = shownVirtual, simulating = r.enabled, real = realPosition,
            selected = if (editing) null else selected, route = if (editing) editRoute else displayRoute,
            routeEditing = editing, anchors = if (editing) editAnchors else emptyList(),
            environments = shownEnvs, selectedEnvironmentIds = marked,
            dark = isDark(s.settings.theme), styleId = sdkStyleId, camera = camera, center = centerRequest,
            logoBottomMargin = bottomCardHeight, visible = visible, lowPerformanceMode = lowPerformanceMode,
            onBearingChanged = { mapBearing = it },
            onTap = ::onMapTap,
            onLongPress = { p -> if (!editing && batch == null) { select(p); longPressed = true } },
            onSelectEnvironment = ::chooseMarker,
            onFailure = { message -> sdkFailed = true; vm.toast("$message，已改用高德瓦片地图") },
            onSlow = { vm.toast("高德官方地图加载较慢，请检查网络；仍是空白可在图层菜单换个图层，或到「设置 → 高德 Key」点「验证 Key」") },
        ) else VectorMap(
            modifier = Modifier.fillMaxSize(), virtual = shownVirtual, simulating = r.enabled, real = realPosition,
            selected = if (editing) null else selected, route = if (editing) editRoute else displayRoute,
            routeEditing = editing, anchors = if (editing) editAnchors else emptyList(),
            environments = shownEnvs, selectedEnvironmentIds = marked,
            online = s.settings.privacyAccepted, dark = isDark(s.settings.theme), source = s.settings.mapSource,
            camera = camera, center = centerRequest, visible = visible, lowPerformanceMode = lowPerformanceMode,
            retryStyle = retryStyle, onOfflineStyle = { localMap = it },
            onBearingChanged = { mapBearing = it },
            onTap = ::onMapTap,
            onLongPress = { p -> if (!editing && batch == null) { select(p); longPressed = true } },
            onSelectEnvironment = ::chooseMarker,
        )

        // ---- Top: search bar (also adds waypoints while editing a route) ----
        if (batch == null) Column(Modifier.onSizeChanged { topOverlayHeight = it.height }.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()) {
            SearchBar(
                onPractice = { focus.clearFocus(); onPractice() },
                query = query,
                searching = searching,
                placeholder = if (editing) "搜索或点地图添加节点" else "搜索地点、地址或坐标",
                routeMode = editing,
                onFocus = { searchFocused = it },
                onQuery = { query = it; searchGeneration++; searching = false; results = emptyList() },
                onSearch = { doSearch(query) },
                onClear = { query = ""; searchGeneration++; searching = false; results = emptyList() },
            )
            AnimatedVisibility(searchFocused && query.isEmpty() && results.isEmpty() && (searchHistory.isNotEmpty() || s.places.isNotEmpty())) {
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().glass(CircleShape)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = "搜索历史",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            s.places.take(3).forEach { place ->
                                SuggestionChip(onClick = {
                                    if (editing) {
                                        pushUndo()
                                        draft.add(place.position)
                                        focus.clearFocus()
                                    } else select(place.position, place.address)
                                    onCenter(CenterRequest(place.position, 16.0))
                                }, label = { Text("★ ${place.name.take(14)}", maxLines = 1) })
                            }
                            searchHistory.forEach { item ->
                                SuggestionChip(
                                    onClick = {
                                        query = item
                                        doSearch(item)
                                    },
                                    label = { Text(item, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
                                    shape = CircleShape,
                                    border = null,
                                    colors = SuggestionChipDefaults.suggestionChipColors(containerColor = palette.fill),
                                )
                            }
                        }
                        if (searchHistory.isNotEmpty()) IconButton(onClick = clearSearchHistory, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "清除搜索历史", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
            AnimatedVisibility(keyHintGeneration == searchGeneration && sdkKey.isEmpty()) {
                Column(Modifier.padding(top = 8.dp).fillMaxWidth().glass(MaterialTheme.shapes.large)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("未找到相关地点", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { keyHintGeneration = null }) {
                            Icon(Icons.Rounded.Close, "关闭搜索提示")
                        }
                    }
                    Text(
                        "试试加上城市名，或设置高德 Key 后用高德搜索国内地点。",
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            keyHintGeneration = null
                            onOpenAmapKey()
                        },
                        modifier = Modifier.align(Alignment.End).padding(end = 8.dp),
                    ) { Text("设置高德 Key") }
                }
            }
            AnimatedVisibility(results.isNotEmpty()) {
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().glass(MaterialTheme.shapes.large)) {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        itemsIndexed(results, key = { i, place -> "${place.name}|${place.position.lat}|${place.position.lon}|$i" }) { index, place ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (editing) {
                                        pushUndo()
                                        draft.add(place.position)
                                        query = ""
                                        searchGeneration++
                                        searching = false
                                        results = emptyList()
                                        focus.clearFocus()
                                        onCenter(CenterRequest(place.position, 16.0))
                                        vm.toast("已添加第 ${draft.size} 个点：${place.name}")
                                    } else {
                                        select(place.position, presetAddress = place.presetAddress)
                                        onCenter(CenterRequest(place.position, 16.0))
                                    }
                                }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Place, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(place.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (place.address.isNotEmpty()) Text(
                                        place.address, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (editing) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Rounded.Add, "添加到路线", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                            }
                            if (index < results.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // ---- Left & Right: floating tools ----
        // Split across both edges (~215 dp each instead of one 440 dp stack) so opening PreviewCard
        // or RouteEditorCard never clips/covers the zoom-out button. Hidden while search results are open.
        if (results.isEmpty()) {
            val toolsTop = if (batch != null) 48.dp else with(density) { topOverlayHeight.toDp() } + 4.dp
            val toolsBottom = with(density) { (bottomCardHeight + if (officialAmap) 0 else creditHeight).toDp() } + 8.dp

            Column(
                Modifier.align(Alignment.CenterStart)
                    .padding(start = 12.dp, top = toolsTop, bottom = toolsBottom)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MapCompass(
                    bearing = mapBearing,
                    visible = visible,
                    lowPerformanceMode = lowPerformanceMode,
                    onClick = { heading ->
                        if (abs(signedBearing(mapBearing)) > 1.0) {
                            onCenter(CenterRequest(camera.target, camera.zoom, bearing = 0.0))
                            vm.toast("已回正正北")
                        } else if (heading != null) {
                            val norm = ((heading % 360f + 360f) % 360f)
                            val dir = when (((norm / 45f) + 0.5f).toInt() % 8) {
                                0 -> "正北"; 1 -> "东北"; 2 -> "正东"; 3 -> "东南"
                                4 -> "正南"; 5 -> "西南"; 6 -> "正西"; else -> "西北"
                            }
                            vm.toast("当前朝向：$dir ${norm.toInt()}°")
                        } else {
                            vm.toast("当前已指向正北（0°）")
                        }
                    },
                )
                ToolGroup {
                    Box {
                        MapTool(Icons.Rounded.Layers, "地图图层：${s.settings.mapSource.label}", hint = "切换底图，不改变模拟位置") { mapMenu = true }
                        DropdownMenu(expanded = mapMenu, onDismissRequest = { mapMenu = false }) {
                            MapSource.entries.forEach { source ->
                                DropdownMenuItem(
                                    text = { Text(if (source == MapSource.AMAP && sdkKey.isNotEmpty()) "高德地图 · 官方 SDK（已填 Key）" else source.menuLabel) },
                                    trailingIcon = { if (source == s.settings.mapSource) Icon(Icons.Rounded.Check, "已选择") },
                                    onClick = {
                                        mapMenu = false
                                        if (source != s.settings.mapSource) vm.run("已切换至${source.label}") {
                                            updateSettings { it.copy(mapSource = source) }
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (sdkKey.isEmpty()) "填写高德 Key" else "管理高德 Key") },
                                onClick = {
                                    mapMenu = false
                                    onOpenAmapKey()
                                },
                            )
                        }
                    }
                }
                if (batch == null) ToolGroup {
                    MapTool(Icons.Rounded.Route, "路线编辑", hint = if (editing) "退出路线编辑" else "编辑路线，按顺序点地图添加节点", active = editing) {
                        if (!editing) {
                            beginRouteDraft(emptyList(), null, "")
                        } else {
                            exitRouteEditor()
                        }
                    }
                    ToolDivider()
                    MapTool(Icons.Rounded.MoreHoriz, if (toolsExpanded) "收起工具" else "采集点与摇杆",
                        hint = if (toolsExpanded) "收起工具，不停止摇杆" else "展开历史采集点和摇杆工具", active = toolsExpanded || r.joystick) {
                        toolsExpanded = !toolsExpanded
                    }
                    if (toolsExpanded) {
                        ToolDivider()
                        MapTool(
                            Icons.Rounded.Radar,
                            if (s.settings.showEnvironmentMarkers) "隐藏历史采集点" else "显示历史采集点",
                            active = s.settings.showEnvironmentMarkers,
                        ) {
                            val nextShow = !s.settings.showEnvironmentMarkers
                            if (!nextShow) selectedEnvId = null
                            vm.run(if (nextShow) "已在地图显示历史环境点" else "已隐藏历史环境点") {
                                updateSettings { it.copy(showEnvironmentMarkers = nextShow) }
                            }
                        }
                        ToolDivider()
                        MapTool(Icons.Rounded.SportsEsports, "摇杆", hint = if (r.joystick) "关闭悬浮摇杆" else "打开悬浮摇杆，推杆移动模拟位置", active = r.joystick) {
                            vm.run(if (r.joystick) "摇杆悬浮窗已关闭" else "摇杆服务已启动") { joystick(!r.joystick) }
                        }
                    }
                }
            }

            Column(
                Modifier.align(Alignment.CenterEnd)
                    .padding(top = toolsTop, end = 12.dp, bottom = toolsBottom)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ToolGroup {
                    MapTool(Icons.Rounded.PinDrop, "回到模拟位置", hint = "将地图移回模拟点，不改变坐标") {
                        if (shownVirtual != null) onCenter(CenterRequest(shownVirtual))
                        else vm.toast("当前未设置模拟点")
                    }
                    ToolDivider()
                    MapTool(Icons.Rounded.MyLocation, "真实位置", hint = "查看真实位置，不会停止模拟") {
                        val cached = realPosition
                        if (r.enabled && cached != null) {
                            select(cached)
                            onCenter(CenterRequest(cached, 16.0))
                            vm.toast("已定位到模拟前的真实位置")
                        } else {
                            vm.run<LatLon>(onDone = { select(it); onCenter(CenterRequest(it, 16.0)) }) { deviceLocation() }
                        }
                    }
                }
                ToolGroup {
                    MapTool(Icons.Rounded.Add, "放大（长按连续放大）", repeatOnHold = true) {
                        val next = (camera.zoom + 1.0).coerceAtMost(19.0)
                        camera.zoom = next
                        onCenter(CenterRequest(camera.target, next))
                    }
                    ToolDivider()
                    MapTool(Icons.Rounded.Remove, "缩小（长按连续缩小）", repeatOnHold = true) {
                        val next = (camera.zoom - 1.0).coerceAtLeast(3.0)
                        camera.zoom = next
                        onCenter(CenterRequest(camera.target, next))
                    }
                }
            }
        }

        // ---- Bottom: contextual card ----
        val sel = selected
        val envSel = selectedEnv
        val mode = when {
            batch != null -> 4
            editing -> 2
            sel != null -> 1
            envSel != null -> 3
            else -> 0
        }
        AnimatedContent(
            targetState = mode,
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomCardHeight = it.height }.padding(contentPadding).padding(12.dp),
            transitionSpec = {
                if (lowPerformanceMode) EnterTransition.None togetherWith ExitTransition.None
                else (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { it / 2 } + fadeOut())
            },
            label = "bottom",
        ) { m ->
            when (m) {
                2 -> RouteEditorCard(
                    editingName = editingRouteName,
                    nodes = waypoints,
                    showNodes = showNodes,
                    length = editLength,
                    profile = profile,
                    // "沿 OpenStreetMap 道路" / "沿高德道路": space only around Latin names.
                    roadStatus = when {
                        profile == RoadProfile.FLY -> "直线飞行 · 使用飞行速度"
                        profile == RoadProfile.STRAIGHT -> "手选节点，直线连接"
                        !profile.road -> null
                        draft.size < 2 -> "点选途经点，路线会沿${spaced(router.source)}道路连接"
                        roadBusy -> "正在沿道路规划…"
                        roadError != null -> roadError
                        else -> "已沿${spaced(router.source)}道路连接"
                    },
                    roadFailed = roadError != null,
                    canUndo = undoStack.isNotEmpty() || draft.isNotEmpty(),
                    startEnabled = draft.size >= 2 && !roadBusy && roadError == null && (!profile.road || roadPath != null) && !starting,
                    starting = starting,
                    animate = !lowPerformanceMode,
                    onToggleNodes = { showNodes = !showNodes },
                    onFocusNode = { p -> onCenter(CenterRequest(p, maxOf(camera.zoom, 16.0))) },
                    onInsertAfterNode = { idx ->
                        if (idx in 0 until draft.lastIndex) {
                            val mid = Geo.interpolate(draft[idx], draft[idx + 1], 0.5)
                            pushUndo()
                            draft.add(idx + 1, mid)
                            onCenter(CenterRequest(mid, maxOf(camera.zoom, 16.0)))
                            vm.toast("已在 #${idx + 1} 后插入中点")
                        }
                    },
                    onRemoveNode = { idx ->
                        if (idx in draft.indices) {
                            pushUndo()
                            draft.removeAt(idx)
                            if (draft.isEmpty()) showNodes = false
                        }
                    },
                    onMoveNode = { from, to ->
                        if (from != to && from in draft.indices && to in draft.indices) {
                            pushUndo()
                            val moved = draft.removeAt(from)
                            draft.add(to.coerceIn(0, draft.size), moved)
                        }
                    },
                    onProfile = { p -> vm.run { store.updateSettings { it.copy(roadProfile = p) } } },
                    canRedo = redoStack.isNotEmpty(),
                    onRedo = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(draft.toList())
                            draft.clear()
                            draft.addAll(redoStack.removeAt(redoStack.lastIndex))
                            if (draft.isEmpty()) showNodes = false
                        }
                    },
                    onUndo = {
                        redoStack.add(draft.toList())
                        if (redoStack.size > 30) redoStack.removeAt(0)
                        if (undoStack.isNotEmpty()) {
                            val prev = undoStack.removeAt(undoStack.lastIndex)
                            draft.clear()
                            draft.addAll(prev)
                            if (draft.isEmpty()) showNodes = false
                        } else if (draft.isNotEmpty()) {
                            draft.removeAt(draft.lastIndex)
                        }
                    },
                    onClear = {
                        if (draft.isNotEmpty()) {
                            pushUndo()
                            draft.clear()
                            showNodes = false
                        }
                    },
                    onSave = {
                        when {
                            draft.size < 2 -> vm.toast("请至少选择两个路线点")
                            profile.road && roadBusy -> vm.toast("道路还在规划，请稍候")
                            profile.road && roadPath == null -> vm.toast(roadError ?: "道路规划失败，可改用手选")
                            else -> routeDialog = true
                        }
                    },
                    onStart = {
                        when {
                            draft.size < 2 -> vm.toast("请至少选择两个路线点")
                            profile.road && roadBusy -> vm.toast("道路还在规划，请稍候")
                            profile.road && roadPath == null -> vm.toast(roadError ?: "道路规划失败，可改用手选")
                            else -> {
                                if (!starting) {
                                    starting = true
                                    val points = editRoute
                                    val via = waypoints
                                    val kind = profile
                                    val existingId = editingRouteId
                                    val defaultName = "路线 " + SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                                    val name = if (existingId != null && editingRouteName.isNotEmpty()) editingRouteName else defaultName
                                    val session = editorSession
                                    vm.run<Pair<String, String?>>(
                                        onDone = { (id, error) ->
                                            starting = false
                                            if (error == null) vm.toast("路线模拟已开始")
                                            else vm.toast("路线已保存，启动失败：$error")
                                            if (editorSession == session && editing) {
                                                if (error == null && draft.toList() == via) exitRouteEditor()
                                                else {
                                                    // A retry edits the same saved route instead of adding another.
                                                    editingRouteId = id
                                                    editingRouteName = name
                                                }
                                            }
                                        },
                                        onError = { starting = false },
                                    ) {
                                        val id = if (existingId != null) {
                                            updateRoute(existingId, name, points, via, kind)
                                            existingId
                                        } else {
                                            saveRoute(name, points, via, kind)
                                        }
                                        try {
                                            startRoute(id)
                                            id to null
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            id to (e.message ?: "请检查权限和定位设置")
                                        }
                                    }
                                }
                            }
                        }
                    },
                    onClose = ::exitRouteEditor,
                )
                1 -> if (sel != null) PreviewCard(
                    point = sel,
                    address = if (sdkKey.isBlank() && preset.isBlank() && address.isNotBlank()) "附近参考 · $address" else address,
                    addressLoading = addressLoading,
                    onRetryAddress = if (s.settings.privacyAccepted) ({ addressRequest++ }) else null,
                    onSetupKey = onOpenAmapKey.takeIf { sdkKey.isBlank() && s.settings.privacyAccepted },
                    distance = Geo.distance(sel, r.position),
                    running = r.enabled,
                    animate = !lowPerformanceMode,
                    onClose = { selected = null },
                    onBorrow = {
                        if (s.settings.xposed) borrowAt = sel
                        else vm.toast("借用环境需要在设置中切换到 Xposed 模式。")
                    },
                    onSetVirtual = {
                        vm.run(if (r.enabled) "已移到这里" else "已设为模拟点，点开始即从这里模拟", onDone = { _: Unit -> selected = null }) { setLocation(sel) }
                    },
                    onStart = { vm.run("模拟定位已开启", onDone = { _: Unit -> selected = null }) { startPoint(sel) } },
                    onRouteTo = { beginRouteDraft(listOf(r.position, sel), null, "") },
                    onSave = { saveDialog = address },
                    onEditCoord = { editCoordinate = sel },
                    onCopyCoord = { vm.toast("位置坐标已复制到剪贴板") },
                )
                4 -> BottomCard(animate = false) {
                    Text("已选 ${picked.size} 个采集点", style = MaterialTheme.typography.titleMedium)
                    Text("点地图上的采集点选中或取消，拖动地图可继续选点。", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { batch = null }) { Text("取消") }
                        TextButton(enabled = picked.isNotEmpty(), onClick = { batch = emptySet() }) { Text("清空选择") }
                        TextButton(enabled = picked.isNotEmpty(), onClick = { pendingDelete = picked }) {
                            Text("核对并删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                3 -> if (envSel != null) EnvironmentPreviewCard(
                    env = envSel,
                    distance = Geo.distance(envSel.position, r.position),
                    running = r.enabled,
                    animate = !lowPerformanceMode,
                    onClose = { selectedEnvId = null },
                    onApply = { applyEnvWithCheck(envSel.id) },
                    onDelete = { pendingDelete = listOf(envSel) },
                    onMultiSelect = {
                        batch = setOf(envSel.id)
                        selectedEnvId = null
                        focus.clearFocus()
                    },
                    onDetail = { envDetail = formatEnvironmentDetails(envSel) },
                    onMoveHere = {
                        vm.run(if (r.enabled) "已移到环境位置" else "已设为模拟点", onDone = { _: Unit -> selectedEnvId = null }) {
                            setLocation(envSel.position)
                        }
                    },
                    onEditCoord = { editCoordinate = envSel.position },
                    onCopyCoord = { vm.toast("位置坐标已复制到剪贴板") },
                )
                else -> StatusCard(
                    s, simAddress,
                    animate = !lowPerformanceMode,
                    onToggle = {
                        if (r.enabled) vm.run(stopToastMessage(r)) { stop() }
                        else vm.run("模拟定位已开启") { if (r.routeMode && currentRoute.size >= 2) startRoute() else startPoint() }
                    },
                    onPause = {
                        vm.run(if (r.routeFinished) "路线重新开始" else if (r.paused) "路线模拟继续" else "路线模拟已暂停") { pauseRoute(!r.paused) }
                    },
                    onClearRoute = { vm.run("已清除地图路线") { clearRoute() } },
                    onClearPoint = { vm.run("已清除模拟点") { clearPoint() } },
                    onOpenSetup = onOpenSetup,
                    onEditCoord = { editCoordinate = r.position },
                    onCopyCoord = { vm.toast("虚拟坐标已复制到剪贴板") },
                    confirmation = { ConfirmPointRow(s, vm) },
                )
            }
        }

        if (!officialAmap) Text(
            if (localMap) "底图未加载 · 点此重试" else s.settings.mapSource.attribution,
            style = MaterialTheme.typography.labelSmall,
            color = if (localMap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(start = 12.dp, end = 12.dp, bottom = with(density) { bottomCardHeight.toDp() } + 4.dp)
                .onSizeChanged { creditHeight = it.height }
                .background(palette.glass.copy(alpha = 0.94f), MaterialTheme.shapes.extraSmall)
                .then(if (localMap) Modifier.clickable { retryStyle++ } else Modifier)
                .padding(horizontal = 7.dp, vertical = if (localMap) 8.dp else 1.dp),
        )
    }

    if (pendingDelete.isNotEmpty()) {
        val records = pendingDelete
        val auto = records.count { it.autoCaptured }
        AlertDialog(
            onDismissRequest = { if (!deleting) pendingDelete = emptyList() },
            title = { Text("删除 ${records.size} 个采集点？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("手动 ${records.size - auto} 个 · 自动 $auto 个。可在设置的回收站中恢复。点击记录可返回地图核对位置。")
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        itemsIndexed(records, key = { _, e -> e.id }) { _, e ->
                            Column(Modifier.fillMaxWidth().clickable(enabled = !deleting) {
                                pendingDelete = emptyList()
                                batch = records.mapTo(mutableSetOf()) { it.id }
                                selectedEnvId = null
                                onCenter(CenterRequest(e.position, 18.0))
                            }.padding(vertical = 10.dp)) {
                                Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${if (e.autoCaptured) "自动" else "手动"} · ${formatTime(e.createdAt, "MM-dd HH:mm:ss")}", style = MaterialTheme.typography.bodySmall)
                                Text(String.format(java.util.Locale.ROOT, "%.6f, %.6f", e.position.lat, e.position.lon), color = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { pendingDelete = emptyList() }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    val ids = records.mapTo(mutableSetOf()) { it.id }
                    vm.run<Unit>("已删除 ${ids.size} 个采集点", onDone = {
                        deleting = false
                        pendingDelete = emptyList()
                        batch = null
                        selectedEnvId = null
                    }, onError = { deleting = false }) { delete(RecordKind.ENVIRONMENTS, ids) }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    editCoordinate?.let { initial ->
        var input by rememberSaveable(initial) {
            mutableStateOf(app.geoshift.ui.components.formatCoord(initial.lat, initial.lon))
        }
        val point = app.geoshift.data.parseCoordinatePair(input.trim())?.takeIf { it.valid }
        AlertDialog(
            onDismissRequest = { editCoordinate = null },
            title = { Text("修改经纬度") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("纬度, 经度（WGS-84）") },
                    singleLine = true,
                    isError = point == null,
                    supportingText = {
                        Text(if (point == null) "纬度范围为 -90 到 90，经度范围为 -180 到 180。示例 31.23, 121.47"
                            else "仅在地图上选中该位置，不改变当前模拟。")
                    },
                )
            },
            confirmButton = {
                TextButton(enabled = point != null, onClick = {
                    if (point != null) {
                        editCoordinate = null
                        select(point)
                        onCenter(CenterRequest(point, maxOf(camera.zoom, 16.0)))
                    }
                }) { Text("前往") }
            },
            dismissButton = { TextButton(onClick = { editCoordinate = null }) { Text("取消") } },
        )
    }
    if (longPressed && selected != null) AlertDialog(
        onDismissRequest = { longPressed = false }, title = { Text("已选中地图位置") },
        text = {
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            Column {
                Text(address.ifBlank { "点击坐标复制，可带坐标系名称粘贴到搜索框。" })
                for (system in app.geoshift.core.CoordinateSystem.entries) {
                    val p = system.display(selected!!)
                    if (p.valid) {
                        val value = system.label + " " + app.geoshift.ui.components.formatCoord(p.lat, p.lon)
                        TextButton(onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(value))
                            vm.toast("已复制 ${system.label} 坐标")
                        }) { Text(value) }
                    }
                }
                if (s.settings.xposed) TextButton(onClick = {
                    borrowAt = selected
                    longPressed = false
                }) { Text("借用附近环境") }
            }
        },
        confirmButton = { TextButton(onClick = { longPressed = false; saveDialog = address }) { Text("快捷收藏") } },
        dismissButton = { TextButton(onClick = { longPressed = false }) { Text("查看详情") } })
    saveDialog?.let { suggestion ->
        val p = selected
        InputDialog(
            "收藏位置", initial = suggestion.ifEmpty { "未命名位置" }, label = "名称",
            hint = if (suggestion.isNotEmpty()) "名称建议：$suggestion" else null,
            onDismiss = { saveDialog = null },
        ) { name ->
            if (p != null) vm.run<String>("已收藏") { savePlace(name, p, address) }
        }
    }
    tappedNodeAction?.let { (idx, tappedPoint) ->
        val label = when {
            idx == 0 -> "起点（#1）"
            idx == draft.lastIndex && draft.size > 1 -> "终点（#${idx + 1}）"
            else -> "节点 #${idx + 1}"
        }
        AlertDialog(
            onDismissRequest = { tappedNodeAction = null },
            title = { Text("已点中$label") },
            text = { Text("要删除这个路线节点，还是在其后插入 / 末尾追加新的途经点？") },
            confirmButton = {
                TextButton(onClick = {
                    if (idx in draft.indices) {
                        pushUndo()
                        draft.removeAt(idx)
                    }
                    tappedNodeAction = null
                }) { Text("删除此节点", color = Danger) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { tappedNodeAction = null }) { Text("取消") }
                    TextButton(onClick = {
                        if (idx in draft.indices) {
                            pushUndo()
                            draft.add(idx + 1, tappedPoint)
                        }
                        tappedNodeAction = null
                    }) { Text("在其后插入") }
                    TextButton(onClick = {
                        pushUndo()
                        draft.add(tappedPoint)
                        tappedNodeAction = null
                    }) { Text("末尾追加") }
                }
            },
        )
    }
    if (routeDialog) {
        val points = editRoute
        val via = waypoints
        val kind = profile
        val existingId = editingRouteId
        val title = if (existingId != null && editingRouteName.isNotEmpty()) editingRouteName
        else when {
            kind == RoadProfile.STRAIGHT -> "路线 ${via.size} 点"
            else -> "${kind.label}路线 ${formatDistance(editLength)}"
        }
        InputDialog(
            if (existingId != null) "保存路线修改" else "保存路线", initial = title, label = "名称",
            hint = (when {
                kind == RoadProfile.FLY -> "飞行 · ${via.size} 个途经点"
                !kind.road -> "共 ${via.size} 个点"
                else -> "沿道路${kind.label} · ${via.size} 个途经点"
            }) + " · ${formatDistance(editLength)}路线",
            onDismiss = { routeDialog = false },
        ) { name ->
            if (existingId != null) {
                vm.run("路线已更新", onDone = { _: Unit -> exitRouteEditor() }) { updateRoute(existingId, name, points, via, kind) }
            } else {
                vm.run<String>("路线保存成功", onDone = { exitRouteEditor() }) { saveRoute(name, points, via, kind) }
            }
        }
    }
    envDetail?.let { text ->
        AlertDialog(
            onDismissRequest = { envDetail = null },
            title = { Text("环境详情") },
            text = {
                SelectionContainer {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { envDetail = null }) { Text("关闭") } },
        )
    }
    borrowAt?.let { target ->
        BorrowEnvironmentDialog(target, s.environments, r.enabled,
            onDismiss = { borrowAt = null },
            onApply = { id -> borrowAt = null; applyEnvWithCheck(id, target) },
        )
    }
    pendingEnvApply?.let { request ->
        ConsistencyWarningDialog(
            warnings = request.warnings,
            onDismiss = { pendingEnvApply = null },
            onContinue = {
                pendingEnvApply = null
                loadEnvironment(request)
            },
        )
    }
}

/** Pads a name with spaces when it starts with a Latin letter, for mixed Chinese / English text. */
private fun spaced(name: String) = if (name.firstOrNull()?.let { it < '\u0080' } == true) " $name " else name
