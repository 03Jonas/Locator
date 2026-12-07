package com.locator.app.core.net

import com.locator.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 一条 POI 结果 */
@Serializable
data class Poi(
    val name: String = "",
    val address: String = "",
    val lon: Double = 0.0,
    val lat: Double = 0.0
)

@Serializable
private data class SearchResp(
    val ok: Boolean = false,
    val count: Int = 0,
    val pois: List<Poi> = emptyList(),
    /** local = 命中了当前视野；national = 视野内没有，已退回全国 */
    val scope: String = "national",
    val message: String? = null
)

/** 搜索结果 + 这次是按哪个范围查出来的 */
data class SearchOutcome(
    val pois: List<Poi>,
    val scope: String
) {
    /** 说明视野内没命中、结果来自全国，需要在 UI 上提示，否则用户会奇怪结果怎么都在外地 */
    val isNational: Boolean get() = scope != "local"
}

@Serializable
private data class ReverseResp(
    val ok: Boolean = false,
    val address: String = "",
    val short: String = "",
    val message: String? = null
)

@Serializable
private data class GeocodeResp(
    val ok: Boolean = false,
    val lon: Double = 0.0,
    val lat: Double = 0.0,
    val address: String = "",
    val level: String = "",
    val message: String? = null
)

/**
 * 地名搜索走自己的服务端，不直连天地图：
 * Key 不进 APK，搜索限流和缓存也统一放在服务端。
 */
object GeoApi {

    private val json = Json { ignoreUnknownKeys = true }

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val base get() = BuildConfig.LICENSE_BASE_URL

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    suspend fun search(keyword: String, bound: String?, limit: Int = 8): Result<SearchOutcome> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sb = StringBuilder("${base}/geo/search?kw=${enc(keyword)}&count=$limit")
                if (!bound.isNullOrBlank()) sb.append("&bound=${enc(bound)}")
                val req = Request.Builder().url(sb.toString()).get().build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val r = runCatching { json.decodeFromString(SearchResp.serializer(), text) }
                        .getOrElse { throw IllegalStateException("搜索服务返回异常") }
                    if (!r.ok) throw IllegalStateException(r.message ?: "搜索失败")
                    SearchOutcome(pois = r.pois, scope = r.scope)
                }
            }.recoverCatching { e -> throw IllegalStateException(humanize(e), e) }
        }

    /**
     * okhttp 抛的是 "Failed to connect to /127.0.0.1:8787" 这类英文技术串，
     * 直接展示在搜索面板上用户看不懂，也定位不到原因。这里翻译成人话。
     */
    private fun humanize(e: Throwable): String = when (e) {
        is java.net.ConnectException, is java.net.SocketTimeoutException ->
            "连不上搜索服务。请确认电脑端已启动 node 服务，并执行 adb reverse tcp:8787 tcp:8787"
        is java.net.UnknownHostException -> "连不上搜索服务，服务地址解析失败"
        is javax.net.ssl.SSLException -> "搜索服务证书异常"
        else -> e.message ?: "搜索失败"
    }

    suspend fun reverse(lon: Double, lat: Double): Result<String> =        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${base}/geo/reverse?lon=$lon&lat=$lat"
                android.util.Log.d("GeoApi", "reverse → $url")
                val req = Request.Builder().url(url).get().build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    android.util.Log.d("GeoApi", "reverse ← ${resp.code} $text")
                    val r = runCatching { json.decodeFromString(ReverseResp.serializer(), text) }
                        .getOrElse { return@use "" }
                    if (!r.ok) "" else r.short.ifBlank { r.address }
                }
            }.onFailure { android.util.Log.w("GeoApi", "reverse 失败", it) }
        }

    /**
     * 地名 → 坐标。给 IP 粗定位用：IP 只能查到「广东 广州」，
     * 再由服务端借天地图的正向地理编码换成一个能落到地图上的点。
     */
    suspend fun geocode(keyword: String): Result<Pair<Double, Double>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${base}/geo/geocode?kw=${enc(keyword)}"
                val req = Request.Builder().url(url).get().build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val r = runCatching { json.decodeFromString(GeocodeResp.serializer(), text) }
                        .getOrElse { throw IllegalStateException("地名解析服务返回异常") }
                    if (!r.ok || r.lon == 0.0 || r.lat == 0.0) {
                        throw IllegalStateException(r.message ?: "没有匹配到该地名")
                    }
                    r.lon to r.lat
                }
            }
        }
}
