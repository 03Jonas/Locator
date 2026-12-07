package com.locator.app.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.locator.app.core.geo.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 取一次设备当前所在位置，只给「定位到我」按钮用。
 *
 * 两个现实约束：
 * 1. 模拟运行中，本应用把 gps/network 换成了 test provider（见 MockProviderController），
 *    所以这里拿到的会是模拟点。这符合预期：此刻系统眼里的「当前位置」就是模拟点。
 * 2. 缓存位置可能很旧。超过 [MAX_CACHE_AGE_MS] 就丢掉，宁可等一次实时定位，
 *    也不要拿几小时前的点把人瞬移到别的城市。
 */
object DeviceLocation {

    private const val TAG = "DeviceLocation"
    private const val MAX_CACHE_AGE_MS = 30 * 60 * 1000L
    // 室内基本等不到 GNSS，等太久不如早点走 IP 兜底；室外冷启动 6 秒也够拿首次定位
    private const val FIX_TIMEOUT_MS = 6_000L

    /** 位置从哪来：设备定位，还是 IP 粗略定位 */
    enum class FixSource { DEVICE, IP }

    data class Fix(val point: GeoPoint, val source: FixSource)

    class LocationException(message: String) : Exception(message)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    suspend fun current(context: Context): Result<Fix> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) {
            return@withContext Result.failure(LocationException("没有定位权限，请到系统设置里开启"))
        }
        val lm = context.applicationContext
            .getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext Result.failure(LocationException("系统定位服务不可用"))

        cachedFix(lm)?.let { return@withContext Result.success(Fix(it, FixSource.DEVICE)) }

        val fresh = withTimeoutOrNull(FIX_TIMEOUT_MS) { awaitFix(lm) }
        // 超时后仍可用旧缓存兜底，总比什么都不给好
        val fix = fresh ?: cachedFix(lm, ignoreAge = true)
        if (fix != null) return@withContext Result.success(Fix(fix, FixSource.DEVICE))

        // 设备定位彻底拿不到（室内无 GNSS、国产 ROM 无网络定位）时，退到城市级 IP 定位
        IpLocation.lookup().getOrNull()?.let {
            Log.d(TAG, "设备定位失败，改用 IP 粗定位 $it")
            return@withContext Result.success(Fix(it, FixSource.IP))
        }

        Result.failure(
            LocationException("暂时拿不到定位：室内 GPS 通常无信号，可到窗边或室外再试")
        )
    }

    /** 取各 provider 里最新的一条缓存，按时效过滤 */
    @SuppressLint("MissingPermission")
    private fun cachedFix(lm: LocationManager, ignoreAge: Boolean = false): GeoPoint? {
        val now = System.currentTimeMillis()
        return providers(lm)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            // 模拟停止后，系统里仍留着带 mock 标记的 last location。
            // 不滤掉的话，点「我的位置」会被带回到上次模拟的点。
            .filterNot { it.isMockLocation() }
            .filter { loc -> ignoreAge || (now - loc.time) in 0..MAX_CACHE_AGE_MS }
            .maxByOrNull { it.time }
            ?.toGeoPoint()
    }

    @Suppress("DEPRECATION")
    private fun Location.isMockLocation(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else isFromMockProvider

    /** 等一条实时定位回调，哪个 provider 先给就用哪个 */
    @SuppressLint("MissingPermission")
    private suspend fun awaitFix(lm: LocationManager): GeoPoint? =
        suspendCancellableCoroutine { cont ->
            lateinit var listener: LocationListener

            fun cleanup() {
                runCatching { lm.removeUpdates(listener) }
            }

            listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!cont.isActive) return
                    // 实时回调里的 mock 点要采纳：模拟运行中，系统眼里的「当前位置」就是它，
                    // 点「定位到我」应该能飞到模拟点，这也是验证注入是否生效的最直接方式。
                    // 缓存路径仍过滤 mock，避免模拟停止后残留的 last location 把人带回去。
                    cleanup()
                    cont.resume(location.toGeoPoint())
                }

                @Deprecated("兼容 API 26")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }

            cont.invokeOnCancellation { cleanup() }

            // 必须把所有 provider 都挂上。只挂 fused 的话，国产 ROM 上它背后是 GMS，
            // 网络定位在国内基本不返回，会一直等到超时（只有 GPS 真正在工作）。
            val attached = providers(lm).filter { p ->
                runCatching {
                    if (!lm.isProviderEnabled(p)) return@runCatching false
                    // 1s / 0m：首个回调会立刻给，外层仍有超时兜底
                    lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
                    true
                }.getOrDefault(false)
            }

            if (attached.isEmpty()) {
                Log.w(TAG, "没有可用的定位提供者")
                if (cont.isActive) cont.resume(null)
            } else {
                Log.d(TAG, "已订阅 ${attached.joinToString()}")
            }
        }

    private fun providers(lm: LocationManager): List<String> {
        val all = runCatching { lm.allProviders }.getOrDefault(emptyList())
        // GPS 排前面：国产 ROM 上真正能出点的基本只有它
        return buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }.filter { it in all }
    }

    private fun Location.toGeoPoint(): GeoPoint = GeoPoint(latitude, longitude)
}
