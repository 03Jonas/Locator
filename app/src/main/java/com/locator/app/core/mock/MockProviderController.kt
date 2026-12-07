package com.locator.app.core.mock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat

/** 一次注入的定位快照 */
data class SimLocation(
    val lat: Double,
    val lon: Double,
    val accuracy: Float = 5f,
    val altitude: Double = 35.0,
    val speed: Float = 0f,
    val bearing: Float = 0f,
    val satellites: Int = 12
)

/**
 * 通过系统官方测试 provider 注入位置（免 root）。
 *
 * 关键点：
 * 1. 必须同时注册 gps / network / fused 三个 provider。只注册 gps 时，
 *    使用 FusedLocationProvider 的应用拿不到模拟位置——这是最常见的问题。
 * 2. 每条 Location 必须带 satellites 等 extras，否则高德/百度系 SDK
 *    会把这条「GPS 定位」判定为伪造并直接丢弃。
 * 3. 未在开发者选项中将本应用选为「模拟位置信息应用」时，
 *    addTestProvider 会抛 SecurityException，必须由 UI 引导用户手动授权。
 */
class MockProviderController(context: Context) {

    private val appContext = context.applicationContext
    private val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val registered = mutableSetOf<String>()

    companion object {
        private const val TAG = "MockProvider"

        val PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            "fused"
        )
    }

    val registeredCount: Int get() = registered.size

    /** 写入测试位置同样需要定位权限，缺权限时 addTestProvider 可能成功但 setTestProviderLocation 被拒 */
    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    /** @throws SecurityException 未获得模拟位置授权 */
    fun register(): Int {
        PROVIDERS.forEach { registerOne(it) }
        check(registered.isNotEmpty()) { "没有可用的位置提供者，请检查系统是否支持模拟位置" }
        return registered.size
    }

    private fun registerOne(provider: String) {
        if (provider in registered) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val props = ProviderProperties.Builder()
                    .setHasAltitudeSupport(true)
                    .setHasSpeedSupport(true)
                    .setHasBearingSupport(true)
                    .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                    .setAccuracy(ProviderProperties.ACCURACY_FINE)
                    .build()
                lm.addTestProvider(provider, props)
            } else {
                @Suppress("DEPRECATION")
                lm.addTestProvider(
                    provider,
                    false, false, false, false,
                    true, true, true,
                    Criteria.POWER_LOW, Criteria.ACCURACY_FINE
                )
            }
            lm.setTestProviderEnabled(provider, true)
            registered += provider
        } catch (e: SecurityException) {
            // 授权缺失必须向上冒泡，UI 据此提示用户
            throw e
        } catch (e: Exception) {
            // fused provider 在部分 ROM 上不存在，忽略即可
            Log.w(TAG, "provider $provider 不可用: ${e.message}")
        }
    }

    /** 返回真正写入成功的 provider 数；SecurityException 冒泡，避免「显示模拟中但一条都没写进去」 */
    fun push(s: SimLocation): Int {
        if (registered.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtimeNanos()
        var written = 0
        registered.forEach { provider ->
            val loc = Location(provider).apply {
                latitude = s.lat
                longitude = s.lon
                accuracy = s.accuracy
                altitude = s.altitude
                speed = s.speed
                bearing = s.bearing
                time = now
                elapsedRealtimeNanos = elapsed
                bearingAccuracyDegrees = 3f
                verticalAccuracyMeters = s.accuracy
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    speedAccuracyMetersPerSecond = 0.3f
                }
                extras = Bundle().apply { putInt("satellites", s.satellites) }
            }
            try {
                lm.setTestProviderLocation(provider, loc)
                written++
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "push $provider 失败: ${e.message}")
            }
        }
        return written
    }

    /**
     * 回读系统位置，确认注入被采纳。
     * 部分 ROM 只在缓存里留一份位置却不分发，光看 register 成功会误判。
     *
     * 注意：Android 12+ 的测试 provider 不写 lastKnownLocation 缓存，
     * 只查 getLastKnownLocation 会一直拿到 null，把「注入成功」误判成「系统未采纳」。
     * 所以优先用 getCurrentLocation 主动取一次，取不到再退回 lastKnownLocation。
     *
     * @return >0 采纳的 provider 数；0 系统确实给了位置但不是目标点；
     *         -1 所有 provider 都读不到，无法判定（国产 ROM 常见），不应据此判失败
     */
    fun verify(s: SimLocation, toleranceMeters: Float = 500f): Int {
        if (registered.isEmpty()) return 0
        val target = Location("").apply { latitude = s.lat; longitude = s.lon }
        var accepted = 0
        var readable = 0
        registered.forEach { provider ->
            val actual = try {
                readBack(provider)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "verify $provider 失败: ${e.message}")
                null
            }
            if (actual != null) {
                readable++
                if (actual.distanceTo(target) <= toleranceMeters) accepted++
            }
        }
        Log.d(TAG, "verify: providers=${registered.size} readable=$readable accepted=$accepted")
        return if (readable == 0) -1 else accepted
    }

    /**
     * 主动向系统要一次当前位置。
     * getCurrentLocation 是异步的，这里用 latch 等一小会儿；超时就退回缓存值。
     */
    private fun readBack(provider: String): Location? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val latch = java.util.concurrent.CountDownLatch(1)
            val holder = arrayOfNulls<Location>(1)
            runCatching {
                lm.getCurrentLocation(
                    provider,
                    null,
                    appContext.mainExecutor
                ) { loc ->
                    holder[0] = loc
                    latch.countDown()
                }
                latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
            holder[0]?.let { return it }
        }
        return runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
    }

    fun unregister() {
        registered.toList().forEach { provider ->
            runCatching { lm.setTestProviderEnabled(provider, false) }
            runCatching { lm.removeTestProvider(provider) }
        }
        registered.clear()
    }

    /**
     * 进程冷启动时清掉残留的 test provider。
     * 服务被系统直接杀掉时 onDestroy 不一定执行，provider 会留在系统里，
     * 导致所有 app 一直读到上一次的旧模拟点。
     */
    fun cleanupStale() {
        if (registered.isNotEmpty()) return
        PROVIDERS.forEach { provider ->
            runCatching { lm.removeTestProvider(provider) }
                .onFailure { Log.w(TAG, "cleanup $provider: ${it.message}") }
        }
    }
}
