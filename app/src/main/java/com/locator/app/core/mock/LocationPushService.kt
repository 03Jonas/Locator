package com.locator.app.core.mock

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.locator.app.MainActivity
import com.locator.app.R
import com.locator.app.core.geo.GeoPoint
import com.locator.app.core.sandbox.SandboxEngine
import com.locator.app.core.route.RoutePoints
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 进程内共享的模拟状态，Service 写入，Compose 直接 collect */
object MockState {

    data class Snapshot(
        val running: Boolean = false,
        val providers: Int = 0,
        val point: SimLocation? = null,
        val startedAtMs: Long = 0L,
        val error: String? = null
    )

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    fun onStarted(providers: Int, point: SimLocation?) {
        _state.update {
            it.copy(
                running = true,
                providers = providers,
                point = point,
                startedAtMs = System.currentTimeMillis(),
                error = null
            )
        }
    }

    fun onTick(point: SimLocation) {
        _state.update { it.copy(point = point) }
    }

    fun onStopped() {
        // 保留 error，否则错误提示会在 shutdown 时被清掉
        _state.update {
            it.copy(running = false, providers = 0, point = null, startedAtMs = 0L)
        }
    }

    fun onError(message: String) {
        _state.update { it.copy(running = false, error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}

/**
 * 前台服务：持有测试 provider 并按 1Hz 推送坐标。
 * 前台服务是国产 ROM 上唯一能显著提升存活率的手段，但仍需引导用户加白名单。
 */
class LocationPushService : android.app.Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var controller: MockProviderController
    private lateinit var engine: TrackEngine

    /**
     * 沙盒同步状态。
     *
     * 地图上的模拟不只是喂系统 mock provider —— 沙盒里的 App 走的是自己的 binder 通道，
     * 收不到系统 mock，必须同时把坐标下发到 Bcore。
     * 沙盒里没有应用时整段跳过，避免每秒一次无意义的 IPC。
     */
    private var sandboxApps = 0
    private var lastSandboxSync = 0L
    private var loopJob: Job? = null

    /** 上次模拟目标，供进程被系统回收后恢复 */
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    companion object {
        private const val TAG = "PushService"
        private const val CHANNEL_ID = "locator_sim"
        private const val NOTIF_ID = 1001
        private const val TICK_MS = 1000L
        /** 沙盒坐标下发节流：路线移动时每 2s 同步一次即可 */
        private const val SANDBOX_SYNC_MS = 2000L

        /** 模拟目标的持久化，避免 vivo 回收进程后 START_STICKY 空 Intent 被当成「停止」 */
        private const val PREFS = "mock_state"
        private const val KEY_LAT = "lat"
        private const val KEY_LON = "lon"
        private const val KEY_ROUTE = "route"
        private const val KEY_SPEED = "speed"
        private const val KEY_LOOP = "loop"

        const val ACTION_START = "com.locator.app.action.START"
        const val ACTION_START_ROUTE = "com.locator.app.action.START_ROUTE"
        const val ACTION_STOP = "com.locator.app.action.STOP"
        private const val EXTRA_LAT = "lat"
        private const val EXTRA_LON = "lon"
        private const val EXTRA_ROUTE = "route"
        private const val EXTRA_SPEED = "speed"
        private const val EXTRA_LOOP = "loop"

        fun start(context: Context, point: GeoPoint) {
            val intent = Intent(context, LocationPushService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LAT, point.lat)
                putExtra(EXTRA_LON, point.lon)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * 按路线移动。
         *
         * 点串直接塞进 Intent：一条路线最多 2000 个点，序列化后约 50KB，
         * 远低于 Binder 事务上限（1MB），比落盘或走静态变量干净。
         */
        fun startRoute(context: Context, points: List<GeoPoint>, speedKmh: Double, loop: Boolean) {
            if (points.size < 2) {
                points.firstOrNull()?.let { start(context, it) }
                return
            }
            val intent = Intent(context, LocationPushService::class.java).apply {
                action = ACTION_START_ROUTE
                putExtra(EXTRA_ROUTE, RoutePoints.encode(points))
                putExtra(EXTRA_SPEED, speedKmh)
                putExtra(EXTRA_LOOP, loop)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationPushService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        controller = MockProviderController(this)
        engine = TrackEngine()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                clearSavedTarget()
                shutdown()
                return START_NOT_STICKY
            }

            ACTION_START_ROUTE -> {
                val encoded = intent.getStringExtra(EXTRA_ROUTE).orEmpty()
                val points = RoutePoints.decode(encoded)
                if (points.size < 2) {
                    clearSavedTarget()
                    shutdown()
                    return START_NOT_STICKY
                }
                val speed = intent.getDoubleExtra(EXTRA_SPEED, 5.0)
                val loop = intent.getBooleanExtra(EXTRA_LOOP, false)
                saveRoute(encoded, speed, loop)
                begin { engine.setRoute(points, speed, loop) }
                return START_STICKY
            }

            ACTION_START -> {
                val lat = intent.getDoubleExtra(EXTRA_LAT, Double.NaN)
                val lon = intent.getDoubleExtra(EXTRA_LON, Double.NaN)
                if (!lat.isNaN() && !lon.isNaN()) {
                    saveStatic(lat, lon)
                    begin { engine.setStatic(GeoPoint(lat, lon)) }
                    return START_STICKY
                }
            }
        }

        // 系统回收进程后用 START_STICKY 拉起时 intent 为 null：恢复上次目标，
        // 不能当成「用户停止」，否则会连带清掉沙盒配置，表现就是目标 App 读到真实位置。
        if (restoreSavedTarget()) {
            Log.i(TAG, "onStartCommand: 空 Intent，已从持久化目标恢复")
            return START_STICKY
        }
        shutdown()
        return START_NOT_STICKY
    }

    /** 从持久化里恢复上次的模拟目标；没有则返回 false */
    private fun restoreSavedTarget(): Boolean {
        runCatching {
            prefs.getString(KEY_ROUTE, null)?.takeIf { it.isNotEmpty() }?.let { encoded ->
                val points = RoutePoints.decode(encoded)
                if (points.size >= 2) {
                    val speed = (prefs.getString(KEY_SPEED, null)?.toDoubleOrNull()) ?: 5.0
                    val loop = prefs.getBoolean(KEY_LOOP, false)
                    begin { engine.setRoute(points, speed, loop) }
                    return true
                }
            }
            val lat = prefs.getString(KEY_LAT, null)?.toDoubleOrNull()
            val lon = prefs.getString(KEY_LON, null)?.toDoubleOrNull()
            if (lat != null && lon != null) {
                begin { engine.setStatic(GeoPoint(lat, lon)) }
                return true
            }
        }.onFailure { Log.w(TAG, "restoreSavedTarget failed", it) }
        return false
    }

    private fun saveStatic(lat: Double, lon: Double) {
        prefs.edit()
            .remove(KEY_ROUTE).remove(KEY_SPEED).remove(KEY_LOOP)
            .putString(KEY_LAT, lat.toString())
            .putString(KEY_LON, lon.toString())
            .apply()
    }

    private fun saveRoute(encoded: String, speed: Double, loop: Boolean) {
        prefs.edit()
            .remove(KEY_LAT).remove(KEY_LON)
            .putString(KEY_ROUTE, encoded)
            .putString(KEY_SPEED, speed.toString())
            .putBoolean(KEY_LOOP, loop)
            .apply()
    }

    private fun clearSavedTarget() {
        prefs.edit().clear().apply()
    }

    /**
     * @param configure 在启动循环前配置 engine（单点或路线）。
     *                  如果服务已在运行，会先停掉旧的再重新配置，
     *                  否则从「单点」切到「路线」时会沿用上一个模式。
     */
    private fun begin(configure: () -> Unit) {
        if (loopJob?.isActive == true) {
            loopJob?.cancel()
            loopJob = null
            runCatching { controller.unregister() }
            engine.stop()
        }

        configure()

        val notification = buildNotification(getString(R.string.notif_title_preparing), true)
        runCatching {
            startForeground(NOTIF_ID, notification)
        }.onFailure {
            // 极端情况（如定位权限被撤销）下不崩，降级为普通通知
            runCatching {
                NotificationManagerCompat.from(this)
                    .notify(NOTIF_ID, buildNotification(getString(R.string.notif_title_preparing), true))
            }
        }

        if (loopJob?.isActive == true) return

        loopJob = scope.launch {
            try {
                sandboxApps = runCatching { SandboxEngine.listSandboxApps().size }.getOrDefault(0)
                if (!controller.hasLocationPermission()) {
                    MockState.onError("缺少定位权限：请允许 Locator 使用精确位置后重新开始模拟")
                    shutdown()
                    return@launch
                }

                // 系统 mock 与沙盒虚拟定位是两条独立通道：系统 mock 挂了不该连带清掉沙盒配置，
                // 否则目标 App 会瞬间退回真实位置（vivo 上被子进程误删 provider 时就这样）。
                var systemMockOk = true
                var providers = 0
                var first: SimLocation? = null
                try {
                    providers = controller.register()
                    first = engine.tick(0)
                    val written = first?.let { controller.push(it) } ?: 0
                    if (written == 0) {
                        throw IllegalStateException("系统拒绝写入模拟位置：请确认开发者选项中的模拟位置应用仍是 Locator")
                    }
                    val accepted = first?.let { controller.verify(it) } ?: 0
                    if (accepted == 0) {
                        throw IllegalStateException("系统未采纳模拟位置：请检查是否开启了模糊定位，并把 Locator 加入后台白名单后重试")
                    }
                    // accepted == -1：国产 ROM 上读不回位置（测试 provider 不写缓存），
                    // 无法自检不等于失败，继续推送，由用户端 App 的实际表现判断
                    if (accepted < 0) {
                        Log.i("MockProvider", "无法回读系统位置，跳过自检继续模拟（providers=$providers）")
                    }
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    if (sandboxApps == 0) {
                        MockState.onError(e.message ?: "模拟启动失败")
                        shutdown()
                        return@launch
                    }
                    systemMockOk = false
                    runCatching { controller.unregister() }
                    Log.w(TAG, "系统 mock 不可用，降级为仅沙盒模式：${e.message}")
                }

                MockState.onStarted(if (systemMockOk) providers else 0, first)
                first?.let { syncSandbox(it.lat, it.lon, force = true) }

                var lastTick = SystemClock.elapsedRealtime()
                var failStreak = 0
                while (isActive) {
                    delay(TICK_MS)
                    val now = SystemClock.elapsedRealtime()
                    val dt = (now - lastTick).coerceIn(100L, 5000L)
                    lastTick = now
                    val loc = engine.tick(dt) ?: continue

                    if (systemMockOk) {
                        if (controller.push(loc) == 0) {
                            failStreak++
                            if (failStreak >= 5) {
                                if (sandboxApps == 0) {
                                    MockState.onError("模拟位置连续写入失败，已停止：检查省电策略是否冻结了 Locator")
                                    shutdown()
                                    break
                                }
                                systemMockOk = false
                                runCatching { controller.unregister() }
                                Log.w(TAG, "push 连续失败，降级为仅沙盒模式")
                            }
                            continue
                        }
                        failStreak = 0
                    }
                    MockState.onTick(loc)
                    syncSandbox(loc.lat, loc.lon)
                }
            } catch (e: CancellationException) {
                // 用户点「停止模拟」会 cancel 本协程，不能当成启动失败
            } catch (e: SecurityException) {
                MockState.onError("未获得模拟位置授权，请在开发者选项中把 Locator 设为「模拟位置信息应用」")
                shutdown()
            } catch (e: Exception) {
                MockState.onError("模拟启动失败：${e.message ?: "未知错误"}")
                shutdown()
            }
        }
    }

    /**
     * 把当前坐标下发给沙盒。节流 [SANDBOX_SYNC_MS]，路线移动时目标 App 才跟得上，
     * 又不会每秒打一次 Binder。首帧强制同步，保证启动瞬间就是对的。
     */
    private fun syncSandbox(lat: Double, lon: Double, force: Boolean = false) {
        if (sandboxApps == 0) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSandboxSync < SANDBOX_SYNC_MS) return
        lastSandboxSync = now
        runCatching { SandboxEngine.setTarget(lat, lon) }
    }

    /**
     * @param clearSandbox 只有「用户主动停止 / 启动失败」才清沙盒配置；
     *                     进程被系统回收走 onDestroy/空 Intent 恢复时不能清，
     *                     否则目标 App 会立刻退回真实位置。
     */
    private fun shutdown(clearSandbox: Boolean = true) {
        loopJob?.cancel()
        loopJob = null
        runCatching { controller.unregister() }
        engine.stop()
        if (clearSandbox && sandboxApps > 0) runCatching { SandboxEngine.clearTarget() }
        sandboxApps = 0
        lastSandboxSync = 0L
        MockState.onStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        loopJob?.cancel()
        runCatching { controller.unregister() }
        // 系统回收（非用户停止）时保留沙盒配置，重启后由 START_STICKY 恢复
        MockState.onStopped()
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            getSystemService(android.app.NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, withStop: Boolean): android.app.Notification {
        val open = android.app.PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("点击返回应用查看当前坐标")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)

        if (withStop) {
            val stopIntent = Intent(this, LocationPushService::class.java).apply {
                action = ACTION_STOP
            }
            val stopPi = android.app.PendingIntent.getService(
                this, 1, stopIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(
                R.drawable.ic_notification,
                getString(R.string.notif_action_stop),
                stopPi
            )
        }
        return builder.build()
    }
}
