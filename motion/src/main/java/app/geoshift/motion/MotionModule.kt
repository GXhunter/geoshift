package app.geoshift.motion

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.database.CursorWrapper
import android.database.MatrixCursor
import android.hardware.Sensor
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.SparseBooleanArray
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Companion Xposed module for Geoshift: synthesizes STEP_COUNTER, STEP_DETECTOR, ACCELEROMETER,
 * LINEAR_ACCELERATION, and Xiaomi MIUI/HyperOS system steps provider queries inside user-chosen
 * target apps in sync with Geoshift's live speed.
 *
 * Kept separate from Geoshift so Geoshift's static system-only scope stays 100% zero-injection.
 */
class MotionModule : XposedModule() {
    private var installed = false
    private var processName = ""

    private data class MotionState(val active: Boolean, val foot: Boolean, val speed: Double, val seed: Long, val atMs: Long) {
        val effectiveSpeed: Double get() = if (active && foot) speed else 0.0
    }
    private class TrackedQueue(val handles: ConcurrentHashMap<Int, Int> = ConcurrentHashMap())

    @Volatile private var motion = MotionState(false, false, 0.0, 0L, 0L)
    @Volatile private var appContext: Context? = null

    private val queues = Collections.synchronizedMap(WeakHashMap<Any, TrackedQueue>())
    private val queueHandlers = Collections.synchronizedMap(WeakHashMap<Any, Handler>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val accumulator = StepAccumulator()
    private val counterTracker = StepCounterTracker()
    private val dispatchingSelf = ThreadLocal<Boolean>()
    private var dispatchMethod: Method? = null

    private val workerThread by lazy { HandlerThread("geoshift-motion").apply { start() } }
    private val worker by lazy { Handler(workerThread.looper) }
    @Volatile private var tickerRunning = false
    @Volatile private var idlePollMs = POLL_MS
    private var lastMiuiLogAt = 0L
    private val queryingMotionSelf = ThreadLocal<Boolean>()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (installed) return
        if (param.packageName == "android" || param.packageName == SELF_GEOSHIFT || param.packageName == "app.geoshift.motion") return
        if (MiuiStepsFilter.isAuxiliaryProcess(processName)) return
        installed = true
        log(Log.INFO, TAG, "loaded in ${param.packageName} ($processName)")
        watchApplication()
        installMiuiStepsHook()
        installProbeGuard()
        // Start lightweight polling immediately so apps that read steps on demand (e.g. WeChat via
        // MIUI StepsProvider) still receive all steps accumulated while a route was running.
        ensureTicker()
    }

    /** Obtain the actual application as soon as its public Context services are available. */
    private fun watchApplication() {
        try {
            val attach = ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            val registration = AtomicReference<XposedInterface.HookHandle>()
            registration.set(hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                val app = chain.thisObject as? Application
                if (app != null && appContext == null) {
                    appContext = app
                    installSensorHooks(app.baseContext)
                    registration.getAndSet(null)?.unhook()
                }
                result
            })
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "Cannot observe application startup in $processName", t)
        }
    }

    private fun installSensorHooks(context: Context) {
        try {
            val manager = checkNotNull(context.getSystemService(SensorManager::class.java))
            // Match the concrete manager's queue contract, including vendor subclasses.
            val sensorQueue = generateSequence<Class<*>>(manager.javaClass) { it.superclass }
                .flatMap { it.declaredClasses.asSequence() }
                .firstOrNull { queue ->
                    queue.declaredConstructors.any { ctor ->
                        SensorEventListener::class.java in ctor.parameterTypes
                    } && queue.declaredMethods.any { it.name == "dispatchSensorEvent" }
                } ?: error("No compatible sensor event queue")
            val baseQueue = checkNotNull(sensorQueue.superclass)
            val active = baseQueue.declaredFields.single {
                it.type == SparseBooleanArray::class.java && !Modifier.isStatic(it.modifiers)
            }.apply { isAccessible = true }

            fun activeHandles(queue: Any): Set<Int> {
                val flags = active.get(queue) as SparseBooleanArray
                return buildSet {
                    for (i in 0 until flags.size()) if (flags.valueAt(i)) add(flags.keyAt(i))
                }
            }

            dispatchMethod = sensorQueue.declaredMethods.firstOrNull {
                it.name == "dispatchSensorEvent" && it.parameterTypes.contentEquals(
                    arrayOf(Int::class.java, FloatArray::class.java, Int::class.java, Long::class.java)
                )
            }?.apply { isAccessible = true }

            if (dispatchMethod == null) {
                log(Log.WARN, TAG, "No compatible dispatchSensorEvent in $processName")
                return
            }

            // Capture each event queue's Looper so synthetic events are dispatched on the exact
            // thread the target app registered its SensorEventListener on.
            for (ctor in baseQueue.declaredConstructors) {
                hook(ctor).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val res = chain.proceed()
                    val q = chain.thisObject
                    val looper = chain.args.firstOrNull { it is Looper } as? Looper
                    if (q != null && looper != null) {
                        queueHandlers[q] = Handler(looper)
                    }
                    res
                }
            }

            // Track active sensor registrations so we can actively drive STEP_COUNTER / STEP_DETECTOR
            // even when the phone is sitting still on a desk.
            for (m in baseQueue.declaredMethods) {
                if (Modifier.isAbstract(m.modifiers)) continue
                when (m.name) {
                    "addSensor" -> if (m.parameterTypes.firstOrNull() == Sensor::class.java) {
                        hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                            val sensor = chain.args[0] as? Sensor
                            val q = chain.thisObject ?: return@intercept chain.proceed()
                            if (sensor == null || !sensorQueue.isInstance(q) || !isTrackedType(sensor.type))
                                return@intercept chain.proceed()
                            // Registration changes the queue's active set while the listener lock is held.
                            // Sensor.id is NOT the dispatch handle. Never guess when the change is ambiguous.
                            val before = activeHandles(q)
                            val ok = chain.proceed()
                            if (ok == true) {
                                addedHandle(before, activeHandles(q))?.let { track(q, it, sensor.type) }
                            }
                            ok
                        }
                    }
                    "removeSensor" -> if (m.parameterTypes.firstOrNull() == Sensor::class.java) {
                        hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                            val q = chain.thisObject
                            val result = chain.proceed()
                            if (q != null && queues.containsKey(q)) retainActive(q, activeHandles(q))
                            result
                        }
                    }
                    "dispose" -> {
                        hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                            chain.thisObject?.let {
                                queues.remove(it)
                                queueHandlers.remove(it)
                            }
                            chain.proceed()
                        }
                    }
                }
            }

            // Intercept incoming hardware events: overlay gait waveform on accel, add offset on step counter.
            dispatchMethod?.let { dm ->
                hook(dm).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    if (dispatchingSelf.get() == true) return@intercept chain.proceed()
                    val q = chain.thisObject
                    val handle = (chain.args[0] as? Int) ?: return@intercept chain.proceed()
                    val values = chain.args[1] as? FloatArray ?: return@intercept chain.proceed()
                    val type = q?.let { queues[it]?.handles?.get(handle) }
                    if (type != null) {
                        val state = motion
                        when (type) {
                            Sensor.TYPE_STEP_COUNTER -> {
                                if (values.isNotEmpty()) {
                                    val synth = accumulator.totalSyntheticSteps
                                    val adjusted = counterTracker.onHardware(values[0], synth)
                                    if (adjusted != values[0]) {
                                        val copy = values.clone()
                                        copy[0] = adjusted
                                        val nextArgs = chain.args.toTypedArray()
                                        nextArgs[1] = copy
                                        return@intercept chain.proceed(nextArgs)
                                    }
                                }
                            }
                            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_LINEAR_ACCELERATION -> {
                                val effSpeed = state.effectiveSpeed
                                if (effSpeed > 0.0 && values.size >= 3) {
                                    val nowMs = SystemClock.elapsedRealtime()
                                    val delta = CadenceModel.gaitDelta(accumulator.phaseRad, effSpeed, state.seed, nowMs / 1000.0)
                                    if (delta[0] != 0f || delta[1] != 0f || delta[2] != 0f) {
                                        val copy = values.clone()
                                        copy[0] += delta[0]
                                        copy[1] += delta[1]
                                        copy[2] += delta[2]
                                        val nextArgs = chain.args.toTypedArray()
                                        nextArgs[1] = copy
                                        return@intercept chain.proceed(nextArgs)
                                    }
                                }
                            }
                        }
                    }
                    chain.proceed()
                }
            }
        } catch (t: Throwable) {
            // Never crash the target app if a ROM renames internal SensorEventQueue methods.
            log(Log.WARN, TAG, "installSensorHooks failed in $processName", t)
        }
    }

    private val queryingMiuiSteps = ThreadLocal<Boolean>()

    /**
     * On Xiaomi MIUI / HyperOS, WeChat Sports and Mi Fitness read today's step segments from
     * content://com.miui.providers.steps instead of registering a SensorManager listener.
     * Intercept those queries and add [accumulator.totalSyntheticSteps] onto the returned cursor.
     */
    private fun installMiuiStepsHook() {
        try {
            for (m in ContentResolver::class.java.declaredMethods) {
                if (m.name != "query" || Modifier.isAbstract(m.modifiers)) continue
                if (m.parameterTypes.firstOrNull() != Uri::class.java) continue
                hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val uri = chain.args.firstOrNull() as? Uri
                    if (uri?.authority != MIUI_STEPS_AUTHORITY) return@intercept chain.proceed()
                    // Short query() overloads forward to the long one on the same thread; only the
                    // outermost call adds synthetic steps, otherwise they are counted 2–3 times.
                    if (queryingMiuiSteps.get() == true) return@intercept chain.proceed()
                    queryingMiuiSteps.set(true)
                    val res = try { chain.proceed() } finally { queryingMiuiSteps.remove() }
                    val cursor = res as? Cursor ?: return@intercept res
                    val synth = accumulator.todaySyntheticSteps
                    if (synth <= 0L) return@intercept res
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastMiuiLogAt >= 30_000L) {
                        lastMiuiLogAt = now
                        log(Log.INFO, TAG, "miui steps query in $processName: uri=$uri rows=${cursor.count} +todaySynth=$synth")
                    }
                    val selection = extractSelection(chain.args)
                    val selectionArgs = extractSelectionArgs(chain.args)
                    runCatching { wrapMiuiStepsCursor(cursor, synth, selection, selectionArgs) }.getOrDefault(cursor)
                }
            }
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "installMiuiStepsHook failed in $processName", t)
        }
    }

    /**
     * Blocks target apps from directly calling LocationManager.sendExtraCommand("geoshift", ...)
     * to probe whether Geoshift / GeoshiftMotion is present; only our own [queryGeoshift] calls pass through.
     */
    private fun installProbeGuard() {
        try {
            for (m in LocationManager::class.java.declaredMethods) {
                if (m.name != "sendExtraCommand" || Modifier.isAbstract(m.modifiers)) continue
                if (m.parameterTypes.firstOrNull() != String::class.java) continue
                hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    if (queryingMotionSelf.get() != true && chain.getArg(0) == COMMAND) {
                        return@intercept if (m.returnType == java.lang.Boolean.TYPE) false else null
                    }
                    chain.proceed()
                }
            }
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "installProbeGuard failed in $processName", t)
        }
    }

    private fun extractSelection(args: List<Any?>): String? {
        val bundle = args.getOrNull(2) as? Bundle
        if (bundle != null) return bundle.getString(ContentResolver.QUERY_ARG_SQL_SELECTION)
        return args.getOrNull(2) as? String
    }

    private fun extractSelectionArgs(args: List<Any?>): Array<String>? {
        val bundle = args.getOrNull(2) as? Bundle
        if (bundle != null) return bundle.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)
        @Suppress("UNCHECKED_CAST")
        return args.getOrNull(3) as? Array<String>
    }

    private fun localDayKey(): Long {
        val cal = java.util.Calendar.getInstance()
        return cal.get(java.util.Calendar.YEAR) * 1000L + cal.get(java.util.Calendar.DAY_OF_YEAR)
    }

    private fun todayStartMillis(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun wrapMiuiStepsCursor(
        cursor: Cursor,
        syntheticSteps: Long,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Cursor {
        val stepsCol = cursor.getColumnIndex("_steps")
        if (stepsCol < 0) return cursor
        val count = cursor.count
        var lastEndTime: Long? = null
        if (count > 0) {
            val endCol = cursor.getColumnIndex("_end_time")
            if (endCol >= 0) {
                val savedPos = cursor.position
                try {
                    if (runCatching { cursor.moveToPosition(count - 1) }.getOrDefault(false)) {
                        lastEndTime = runCatching { cursor.getLong(endCol) }.getOrNull()
                    }
                } finally {
                    runCatching { cursor.moveToPosition(savedPos) }
                }
            }
        }
        if (!MiuiStepsFilter.shouldApplyToCursor(count, lastEndTime, selection, selectionArgs, todayStartMillis())) {
            return cursor
        }
        if (count == 0) {
            val cols = cursor.columnNames
            if (cols.isNullOrEmpty()) return cursor
            val now = System.currentTimeMillis()
            val row = Array<Any?>(cols.size) { i ->
                when (cols[i]) {
                    "_id" -> 1L
                    "_begin_time" -> now - 60_000L
                    "_end_time" -> now
                    "_mode" -> 2
                    "_steps" -> syntheticSteps.toInt()
                    else -> null
                }
            }
            val synthetic = MatrixCursor(cols, 1).apply { addRow(row) }
            runCatching { cursor.close() }
            return synthetic
        }
        val delta = syntheticSteps.toInt()
        return object : CursorWrapper(cursor) {
            private fun isTarget(columnIndex: Int) = columnIndex == stepsCol && position == count - 1
            override fun getInt(columnIndex: Int): Int =
                super.getInt(columnIndex) + if (isTarget(columnIndex)) delta else 0
            override fun getLong(columnIndex: Int): Long =
                super.getLong(columnIndex) + if (isTarget(columnIndex)) syntheticSteps else 0L
            override fun getShort(columnIndex: Int): Short =
                (super.getShort(columnIndex) + if (isTarget(columnIndex)) delta else 0).toShort()
            override fun getFloat(columnIndex: Int): Float =
                super.getFloat(columnIndex) + if (isTarget(columnIndex)) syntheticSteps.toFloat() else 0f
            override fun getDouble(columnIndex: Int): Double =
                super.getDouble(columnIndex) + if (isTarget(columnIndex)) syntheticSteps.toDouble() else 0.0
            override fun getString(columnIndex: Int): String? {
                val base = super.getString(columnIndex)
                if (!isTarget(columnIndex)) return base
                val parsed = base?.toLongOrNull() ?: return base
                return (parsed + syntheticSteps).toString()
            }
        }
    }

    private fun isTrackedType(type: Int): Boolean =
        type == Sensor.TYPE_STEP_COUNTER ||
            type == Sensor.TYPE_STEP_DETECTOR ||
            type == Sensor.TYPE_ACCELEROMETER ||
            type == Sensor.TYPE_LINEAR_ACCELERATION

    private fun track(queue: Any, h: Int, type: Int) {
        val first = synchronized(queues) {
            val empty = queues.isEmpty()
            queues.getOrPut(queue) { TrackedQueue() }.handles[h] = type
            empty
        }
        idlePollMs = POLL_MS
        log(Log.INFO, TAG, "tracked sensor type=$type in $processName")
        ensureTicker()
        if (first) worker.post {
            worker.removeCallbacks(tickRunnable)
            tickRunnable.run()
        }
    }

    private fun retainActive(queue: Any, active: Set<Int>) {
        synchronized(queues) {
            val tq = queues[queue] ?: return
            tq.handles.keys.retainAll(active)
            if (tq.handles.isEmpty()) queues.remove(queue)
        }
    }

    @Synchronized
    private fun ensureTicker() {
        if (tickerRunning) return
        tickerRunning = true
        worker.post(tickRunnable)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            val nowMs = SystemClock.elapsedRealtime()
            val hasListeners = synchronized(queues) { queues.isNotEmpty() }
            val pollInterval = if (motion.active || hasListeners) POLL_MS else idlePollMs
            if (nowMs - motion.atMs >= pollInterval) {
                val prev = motion
                val next = queryGeoshift(nowMs)
                if (prev.active != next.active || prev.foot != next.foot) {
                    log(Log.INFO, TAG, "motion state in $processName: active=${next.active} foot=${next.foot} speed=${"%.2f".format(next.speed)} m/s todaySteps=${accumulator.todaySyntheticSteps}")
                }
                motion = next
                idlePollMs = if (next.active || hasListeners) POLL_MS else (idlePollMs * 2).coerceAtMost(MAX_IDLE_POLL_MS)
            }
            val st = motion
            val effSpeed = st.effectiveSpeed
            val steps = accumulator.advance(nowMs, effSpeed, st.seed, localDayKey())
            if (steps > 0) emitSteps(steps)
            val delayMs = when {
                effSpeed > 0.0 && CadenceModel.cadenceHz(effSpeed, st.seed, nowMs / 1000.0) > 0.0 -> if (hasListeners) STEP_TICK_MS else 500L
                st.active || hasListeners -> IDLE_TICK_MS
                else -> idlePollMs
            }
            worker.postDelayed(this, delayMs)
        }
    }

    private val dispatchFailureLogged = java.util.concurrent.atomic.AtomicBoolean()

    private fun reportDispatchFailure(error: Throwable) {
        if (dispatchFailureLogged.compareAndSet(false, true)) {
            log(Log.WARN, TAG, "Step dispatch failed in $processName", error)
        }
    }

    private fun emitSteps(newSteps: Int) {
        val dm = dispatchMethod ?: return
        val snapshot = synchronized(queues) {
            queues.entries.map { (q, tq) -> q to tq.handles.entries.map { it.key to it.value } }
        }
        if (snapshot.isEmpty()) return
        val ts = SystemClock.elapsedRealtimeNanos()
        val synthSteps = accumulator.totalSyntheticSteps

        for ((queue, handles) in snapshot) {
            val targetHandler = queueHandlers[queue] ?: mainHandler
            targetHandler.post {
                dispatchingSelf.set(true)
                try {
                    for ((handle, type) in handles) {
                        if (synchronized(queues) { queues[queue]?.handles?.get(handle) } != type) continue
                        when (type) {
                            Sensor.TYPE_STEP_DETECTOR -> repeat(newSteps) {
                                runCatching { dm.invoke(queue, handle, floatArrayOf(1.0f), SensorManager.SENSOR_STATUS_ACCURACY_HIGH, ts) }.onFailure(::reportDispatchFailure)
                            }
                            Sensor.TYPE_STEP_COUNTER -> {
                                val total = counterTracker.onSynthetic(synthSteps)
                                runCatching { dm.invoke(queue, handle, floatArrayOf(total), SensorManager.SENSOR_STATUS_ACCURACY_HIGH, ts) }.onFailure(::reportDispatchFailure)
                            }
                        }
                    }
                } finally {
                    dispatchingSelf.remove()
                }
            }
        }
    }

    private fun queryGeoshift(nowMs: Long): MotionState {
        val ctx = appContext ?: return MotionState(false, false, 0.0, 0L, nowMs)
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return MotionState(false, false, 0.0, 0L, nowMs)
        val extras = Bundle().apply { putString("k", MOTION_KEY) }
        queryingMotionSelf.set(true)
        val ok = try {
            runCatching { lm.sendExtraCommand(COMMAND, "MOTION", extras) }.getOrDefault(false)
        } finally {
            queryingMotionSelf.remove()
        }
        if (!ok || !extras.getBoolean("active", false)) return MotionState(false, false, 0.0, 0L, nowMs)
        return MotionState(
            active = true,
            foot = extras.getBoolean("foot", true),
            speed = extras.getDouble("speed", 0.0),
            seed = extras.getLong("seed", 0L),
            atMs = nowMs,
        )
    }

    private companion object {
        const val TAG = "GeoshiftMotion"
        const val COMMAND = "geoshift"
        const val MOTION_KEY = "geoshift.motion.v1"
        const val SELF_GEOSHIFT = "app.geoshift"
        const val MIUI_STEPS_AUTHORITY = "com.miui.providers.steps"
        const val POLL_MS = 1500L
        const val MAX_IDLE_POLL_MS = 15_000L
        const val STEP_TICK_MS = 100L
        const val IDLE_TICK_MS = 1500L
    }
}

/** Only a single, newly enabled sensor can belong to this registration. */
internal fun addedHandle(before: Set<Int>, after: Set<Int>): Int? =
    (after - before).singleOrNull()?.takeIf { it >= 0 }
