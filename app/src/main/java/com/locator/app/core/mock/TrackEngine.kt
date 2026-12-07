package com.locator.app.core.mock

import com.locator.app.core.geo.Geo
import com.locator.app.core.geo.GeoPoint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * 轨迹状态机：IDLE / STATIC / ROUTE（M1 只实现前两种，路线在 M3 接入）。
 *
 * 静止态也会叠加极小的周期性漂移。真实 GPS 在静止时坐标不会完全不动，
 * 输出恒定坐标反而容易被轨迹一致性分析识别。
 */
class TrackEngine(
    private val jitterRadiusMeters: Double = 1.2
) {
    enum class Mode { IDLE, STATIC, ROUTE }

    var mode: Mode = Mode.IDLE
        private set

    private var anchor: GeoPoint? = null
    private var route: List<GeoPoint> = emptyList()
    private var segIndex = 0
    private var segTravelled = 0.0
    private var speedMps = 0.0
    private var loop = true
    private var elapsedSec = 0.0

    val isActive: Boolean get() = mode != Mode.IDLE

    fun setStatic(point: GeoPoint) {
        anchor = point
        route = emptyList()
        elapsedSec = 0.0
        mode = Mode.STATIC
    }

    fun setRoute(points: List<GeoPoint>, speedKmh: Double, loop: Boolean = true) {
        if (points.size < 2) {
            points.firstOrNull()?.let { setStatic(it) }
            return
        }
        route = points
        speedMps = speedKmh.coerceIn(0.3, 200.0) / 3.6
        this.loop = loop
        segIndex = 0
        segTravelled = 0.0
        elapsedSec = 0.0
        mode = Mode.ROUTE
    }

    fun stop() {
        mode = Mode.IDLE
        anchor = null
        route = emptyList()
        segIndex = 0
        segTravelled = 0.0
    }

    /** 推进 [dtMs] 毫秒并返回当前应注入的坐标；IDLE 返回 null */
    fun tick(dtMs: Long): SimLocation? = when (mode) {
        Mode.IDLE -> null
        Mode.STATIC -> staticTick(dtMs)
        Mode.ROUTE -> routeTick(dtMs)
    }

    private fun staticTick(dtMs: Long): SimLocation? {
        val base = anchor ?: return null
        elapsedSec += dtMs / 1000.0
        if (jitterRadiusMeters <= 0.0) {
            return SimLocation(base.lat, base.lon, accuracy = 5f, speed = 0f)
        }
        // 两个不同频率的正弦叠加，形成平滑且不重复的微漂移
        val dx = sin(elapsedSec * 0.7) * jitterRadiusMeters
        val dy = cos(elapsedSec * 0.53) * jitterRadiusMeters
        val dist = sqrt(dx * dx + dy * dy)
        val bearing = ((atan2(dy, dx) * 180.0 / PI) + 360.0).toFloat()
        val p = Geo.move(base, dist, bearing)
        return SimLocation(
            lat = p.lat,
            lon = p.lon,
            accuracy = 5f,
            speed = (dist / 1.0).toFloat().coerceAtMost(0.4f),
            bearing = bearing
        )
    }

    private fun routeTick(dtMs: Long): SimLocation? {
        if (route.size < 2) return null
        var remaining = speedMps * dtMs / 1000.0

        // 单帧最多跨 8 段，避免异常参数导致长循环
        var guard = 0
        while (remaining > 0.0 && guard++ < 8) {
            val a = route[segIndex]
            val b = route[(segIndex + 1) % route.size]
            val segLen = Geo.distanceMeters(a, b)
            if (segLen < 0.05) {
                if (!advanceSegment()) return lastPoint()
                continue
            }
            val left = segLen - segTravelled
            if (remaining < left) {
                segTravelled += remaining
                remaining = 0.0
            } else {
                remaining -= left
                segTravelled = 0.0
                if (!advanceSegment()) return lastPoint()
            }
        }

        val a = route[segIndex]
        val b = route[(segIndex + 1) % route.size]
        val segLen = Geo.distanceMeters(a, b).coerceAtLeast(0.05)
        val ratio = (segTravelled / segLen).coerceIn(0.0, 1.0)
        return SimLocation(
            lat = a.lat + (b.lat - a.lat) * ratio,
            lon = a.lon + (b.lon - a.lon) * ratio,
            accuracy = 4f,
            speed = speedMps.toFloat(),
            bearing = Geo.bearingDeg(a, b)
        )
    }

    /** @return false 表示线路已走完且不循环 */
    private fun advanceSegment(): Boolean {
        val last = route.lastIndex
        if (segIndex < last) {
            segIndex++
            return true
        }
        if (loop) {
            segIndex = 0
            return true
        }
        segIndex = last
        segTravelled = Geo.distanceMeters(route[last - 1], route[last])
        return false
    }

    private fun lastPoint(): SimLocation? {
        val p = route.lastOrNull() ?: return null
        return SimLocation(p.lat, p.lon, accuracy = 4f, speed = 0f)
    }
}
