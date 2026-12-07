package com.locator.app.ui.map

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.locator.app.BuildConfig
import com.locator.app.core.geo.GeoPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "MapLibreView"
private const val DEFAULT_LAT = 39.90869
private const val DEFAULT_LON = 116.39745
private const val MARKER_SOURCE = "pick"
private const val ME_SOURCE = "me"
private const val ROUTE_SOURCE = "route"
private const val ROUTE_PTS_SOURCE = "route-pts"

/** Kotlin → 地图的调用句柄 */
class MapHandle {
    internal var map: MapLibreMap? = null
    internal var markerSource: GeoJsonSource? = null
    internal var meSource: GeoJsonSource? = null
    internal var routeSource: GeoJsonSource? = null
    internal var routePtsSource: GeoJsonSource? = null

    /** 只更新标记位置。刻意不动相机：模拟每秒推一次，跟着抖会很晃。 */
    fun moveMarker(point: GeoPoint, animate: Boolean = true) {
        val src = markerSource ?: return
        try {
            src.setGeoJson(markerGeoJson(point))
        } catch (e: Exception) {
            Log.w(TAG, "更新标记失败", e)
        }
    }

    fun clearMarker() {
        runCatching {
            markerSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray<Feature>()))
        }.onFailure { Log.w(TAG, "清除标记失败", it) }
    }

    /** 主动把镜头移过去，用于搜索结果定位等场景 */
    fun centerOn(point: GeoPoint, zoom: Double = 15.0) {
        map?.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), zoom),
            400
        )
    }

    /**
     * 标出「我在哪」。和目标点的蓝色标记分开两套图层：
     * 目标点是模拟注入的位置，自己的位置是设备真实定位，混在一起会分不清。
     */
    fun showMe(point: GeoPoint) {
        runCatching { meSource?.setGeoJson(markerGeoJson(point)) }
            .onFailure { Log.w(TAG, "显示我的位置失败", it) }
    }

    fun clearMe() {
        runCatching {
            meSource?.setGeoJson(
                FeatureCollection.fromFeatures(emptyArray<Feature>())
            )
        }
    }

    /**
     * 画一条路线：折线 + 每个节点的白心蓝边小圆。
     *
     * 节点单独一个 source，是为了让「加过哪些点」一眼可见——
     * 编辑路线时最常犯的错就是点重复或漏点，只看折线看不出来。
     */
    fun drawRoute(points: List<GeoPoint>) {
        val line = routeSource ?: return
        val nodes = routePtsSource ?: return
        runCatching {
            if (points.size >= 2) {
                val geometry = LineString.fromLngLats(
                    points.map { Point.fromLngLat(it.lon, it.lat) }
                )
                line.setGeoJson(
                    FeatureCollection.fromFeatures(arrayOf(Feature.fromGeometry(geometry)))
                )
            } else {
                line.setGeoJson(FeatureCollection.fromFeatures(emptyArray<Feature>()))
            }

            nodes.setGeoJson(
                FeatureCollection.fromFeatures(
                    points.map { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) }
                        .toTypedArray()
                )
            )
        }.onFailure { Log.w(TAG, "绘制路线失败", it) }
    }

    fun clearRoute() = drawRoute(emptyList())

    /**
     * 当前镜头中心，用于给搜索结果算距离。
     * 同名地点（比如各地都有「江湾商业中心」）靠距离才能一眼分出哪条在附近。
     */
    fun center(): GeoPoint? {
        val t = try {
            map?.cameraPosition?.target
        } catch (e: Exception) {
            null
        } ?: return null
        return GeoPoint(t.latitude, t.longitude)
    }

    /**
     * 当前视野范围，格式 minLon,minLat,maxLon,maxLat（天地图 mapBound 要求的顺序）。
     *
     * 用于让搜索优先命中眼前这片区域：天地图会按 mapBound 硬过滤，
     * 视野外的 POI 一条都不返回，所以同一个词在不同城市搜出的首条结果不一样。
     *
     * 地图还没 ready、缩到全球视野、或跨 180 度经线时返回 null，交给服务端走全国兜底。
     */
    fun mapBound(): String? {
        val b = try {
            map?.projection?.visibleRegion?.latLngBounds
        } catch (e: Exception) {
            Log.w(TAG, "读取视野失败", e)
            null
        } ?: return null

        val west = b.longitudeWest
        val south = b.latitudeSouth
        val east = b.longitudeEast
        val north = b.latitudeNorth
        val lonSpan = east - west
        val latSpan = north - south

        // span<=0 说明跨了经线或数据异常；视野过宽时限定也没意义
        if (lonSpan <= 0.0 || latSpan <= 0.0) return null
        if (lonSpan > 60.0 || latSpan > 40.0) return null

        // 向外放宽半屏，避免目标点刚好贴着屏幕边缘时被天地图过滤掉
        val padLon = lonSpan * 0.5
        val padLat = latSpan * 0.5
        return String.format(
            Locale.US, "%.6f,%.6f,%.6f,%.6f",
            west - padLon, south - padLat, east + padLon, north + padLat
        )
    }
}

@Composable
fun rememberMapHandle(): MapHandle = remember { MapHandle() }

private fun markerGeoJson(point: GeoPoint): FeatureCollection =
    FeatureCollection.fromFeatures(
        arrayOf(Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat)))
    )

/**
 * 天地图 WMTS 当栅格源。MapLibre 的栅格瓦片走 Web 墨卡托，
 * 天地图的 `_w` 图层正是球面墨卡托，TILEMATRIX/TILEROW/TILECOL 与标准 z/y/x 一一对应，
 * 所以直接把占位符替换进去即可，不需要做投影转换。
 */
private fun styleJson(): String {
    val key = BuildConfig.TIANDITU_KEY.trim()

    if (key.isEmpty()) {
        // 没配 Key 时的调试底图，仅用于本地验证
        return """
        {
          "version": 8,
          "sources": {
            "osm": {
              "type": "raster",
              "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
              "tileSize": 256,
              "minzoom": 2,
              "maxzoom": 19
            },
            "pick": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
            "me": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
            "route": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
            "route-pts": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }
          },
          "layers": [
            { "id": "bg", "type": "background", "paint": { "background-color": "#E9EEF3" } },
            { "id": "osm", "type": "raster", "source": "osm" },
            { "id": "route-line", "type": "line", "source": "route",
              "layout": { "line-join": "round", "line-cap": "round" },
              "paint": { "line-color": "#1F6FEB", "line-width": 4.5, "line-opacity": 0.85 } },
            { "id": "route-pts", "type": "circle", "source": "route-pts",
              "paint": { "circle-radius": 5, "circle-color": "#FFFFFF",
                         "circle-stroke-width": 2.5, "circle-stroke-color": "#1F6FEB" } },
            { "id": "pick", "type": "circle", "source": "pick",
              "paint": { "circle-radius": 8, "circle-color": "#1F6FEB",
                         "circle-stroke-width": 3, "circle-stroke-color": "#FFFFFF" } },
            { "id": "me", "type": "circle", "source": "me",
              "paint": { "circle-radius": 7, "circle-color": "#0E9F6E",
                         "circle-stroke-width": 3, "circle-stroke-color": "#FFFFFF" } }
          ]
        }
        """.trimIndent()
    }

    fun tiles(layer: String): String = (0..7).joinToString(",") { i ->
        "\"https://t$i.tianditu.gov.cn/${layer}_w/wmts" +
            "?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0" +
            "&LAYER=$layer&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles" +
            "&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=$key\""
    }

    return """
    {
      "version": 8,
      "sources": {
        "tdt-vec": {
          "type": "raster",
          "tiles": [${tiles("vec")}],
          "tileSize": 256,
          "minzoom": 3,
          "maxzoom": 18
        },
        "tdt-cva": {
          "type": "raster",
          "tiles": [${tiles("cva")}],
          "tileSize": 256,
          "minzoom": 3,
          "maxzoom": 18
        },
        "pick": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
        "me": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
        "route": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
        "route-pts": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }
      },
      "layers": [
        { "id": "bg", "type": "background", "paint": { "background-color": "#E9EEF3" } },
        { "id": "vec", "type": "raster", "source": "tdt-vec" },
        { "id": "cva", "type": "raster", "source": "tdt-cva" },
        { "id": "route-line", "type": "line", "source": "route",
          "layout": { "line-join": "round", "line-cap": "round" },
          "paint": { "line-color": "#1F6FEB", "line-width": 4.5, "line-opacity": 0.85 } },
        { "id": "route-pts", "type": "circle", "source": "route-pts",
          "paint": { "circle-radius": 5, "circle-color": "#FFFFFF",
                     "circle-stroke-width": 2.5, "circle-stroke-color": "#1F6FEB" } },
        { "id": "pick", "type": "circle", "source": "pick",
          "paint": { "circle-radius": 8, "circle-color": "#1F6FEB",
                     "circle-stroke-width": 3, "circle-stroke-color": "#FFFFFF" } },
        { "id": "me", "type": "circle", "source": "me",
          "paint": { "circle-radius": 7, "circle-color": "#0E9F6E",
                     "circle-stroke-width": 3, "circle-stroke-color": "#FFFFFF" } }
      ]
    }
    """.trimIndent()
}

@Composable
fun MapLibreView(
    modifier: Modifier = Modifier,
    handle: MapHandle,
    onPick: (GeoPoint, String?) -> Unit,
    onReady: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current

    // 用 rememberUpdatedState 避免重组后地图仍抓着旧的 lambda
    val currentPick by rememberUpdatedState(onPick)
    val currentReady by rememberUpdatedState(onReady)

    // MapView 在 attach 到窗口之前 onCreate/onStart 会静默失败，getMapAsync 永远不回调，
    // 所以初始化整体推迟到 attach 之后；并且用标记和 remember 保证只做一次。
    val initialised = remember { AtomicBoolean(false) }
    val viewRef = remember { arrayOfNulls<MapView>(1) }
    val observerRef = remember { arrayOfNulls<LifecycleEventObserver>(1) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).let { mv ->
                mv.addOnDidFailLoadingMapListener { msg -> Log.e(TAG, "地图加载失败: $msg") }
                mv.addOnDidFinishLoadingStyleListener { Log.d(TAG, "style 已加载") }
                viewRef[0] = mv

                mv.post {
                    if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@post
                    if (!initialised.compareAndSet(false, true)) return@post

                    Log.d(TAG, "attach 后初始化 attached=${mv.isAttachedToWindow} ${mv.width}x${mv.height}")
                    mv.onCreate(null)
                    mv.onStart()
                    mv.onResume()

                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> mv.onStart()
                            Lifecycle.Event.ON_RESUME -> mv.onResume()
                            Lifecycle.Event.ON_PAUSE -> mv.onPause()
                            Lifecycle.Event.ON_STOP -> mv.onStop()
                            else -> Unit
                        }
                    }
                    observerRef[0] = observer
                    lifecycleOwner.lifecycle.addObserver(observer)

                    mv.getMapAsync { map ->
                        Log.d(TAG, "MapLibreMap 就绪")
                        handle.map = map
                        val json = styleJson()
                        map.setStyle(Style.Builder().fromJson(json)) { style ->
                            Log.d(TAG, "setStyle 完成 图层数=${style.layers.size}")
                            map.uiSettings.apply {
                                isRotateGesturesEnabled = false
                                isTiltGesturesEnabled = false
                                isCompassEnabled = false
                                isAttributionEnabled = false
                                isLogoEnabled = false
                            }
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(DEFAULT_LAT, DEFAULT_LON))
                                .zoom(11.0)
                                .build()

                            @Suppress("UNCHECKED_CAST")
                            handle.markerSource = style.getSourceAs(MARKER_SOURCE) as? GeoJsonSource
                            @Suppress("UNCHECKED_CAST")
                            handle.meSource = style.getSourceAs(ME_SOURCE) as? GeoJsonSource
                            @Suppress("UNCHECKED_CAST")
                            handle.routeSource = style.getSourceAs(ROUTE_SOURCE) as? GeoJsonSource
                            @Suppress("UNCHECKED_CAST")
                            handle.routePtsSource = style.getSourceAs(ROUTE_PTS_SOURCE) as? GeoJsonSource

                            map.addOnMapClickListener { latLng ->
                                currentPick(GeoPoint(latLng.latitude, latLng.longitude), null)
                                true
                            }
                            currentReady()
                        }
                    }
                }
                mv
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            observerRef[0]?.let { lifecycleOwner.lifecycle.removeObserver(it) }
            handle.map = null
            handle.markerSource = null
            handle.meSource = null
            handle.routeSource = null
            handle.routePtsSource = null
            viewRef[0]?.takeIf { initialised.get() }?.let { mv ->
                mv.onPause()
                mv.onStop()
                mv.onDestroy()
            }
        }
    }
}
