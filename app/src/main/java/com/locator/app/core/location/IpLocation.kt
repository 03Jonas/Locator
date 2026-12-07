package com.locator.app.core.location

import com.locator.app.core.geo.GeoPoint
import com.locator.app.core.net.GeoApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * IP 粗定位：设备自己拿不到点时，退一步用公网 IP 反查「省 市」，再让服务端换成坐标。
 *
 * 精度就是城市中心，误差几十公里，只能回答「我在哪个城市」，
 * 所以调用方必须在 UI 上说明这是粗略位置，不能让用户以为是 GPS 精度。
 *
 * 为什么不用常见的 ip-api / ipapi.co：前者免费版只有 http（release 禁明文会失败），
 * 后者被 Cloudflare 人机校验挡住。这里用的两个源都是 https 且免 Key。
 */
object IpLocation {

    private const val TAG = "IpLocation"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L

    private val ISPS = setOf("电信", "联通", "移动", "铁通", "教育网", "广电网", "长城宽带", "鹏博士")

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    private val ua =
        "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private var cache: Pair<GeoPoint, Long>? = null

    suspend fun lookup(): Result<GeoPoint> = withContext(Dispatchers.IO) {
        cache?.let { (p, at) ->
            if (System.currentTimeMillis() - at < CACHE_TTL_MS) return@withContext Result.success(p)
        }

        val city = cityFromIpip() ?: cityFromZxinc()
        if (city.isNullOrBlank()) {
            return@withContext Result.failure(
                IpLocationException("定位不可用：室内无 GPS 信号，IP 也没查到所在城市")
            )
        }

        // 城市名逐级放宽：广州市 → 广州 → 广东广州
        var lastError: Throwable? = null
        for (kw in candidates(city)) {
            val r = GeoApi.geocode(kw)
            r.getOrNull()?.let { (lon, lat) ->
                val p = GeoPoint(lat, lon)
                cache = p to System.currentTimeMillis()
                return@withContext Result.success(p)
            }
            lastError = r.exceptionOrNull()
        }
        Result.failure(
            IpLocationException(lastError?.message?.takeIf { it.isNotBlank() } ?: "IP 定位失败")
        )
    }

    private fun candidates(raw: String): List<String> {
        val city = raw.trim().removeSuffix("市")
        return listOfNotNull(
            "${city}市".takeIf { it.isNotBlank() && it != "市" },
            city.takeIf { it.isNotBlank() }
        ).distinct()
    }

    /** myip.ipip.net 返回纯文本：当前 IP：1.2.3.4  来自于：中国 广东 广州  电信 */
    private fun cityFromIpip(): String? = runCatching {
        val body = get("https://myip.ipip.net")
        val tail = body.substringAfter("来自于：", "").trim()
        if (tail.isEmpty()) return@runCatching null
        val parts = tail.split(Regex("\\s+"))
            .filter { it.isNotBlank() && it != "中国" && it !in ISPS }
        // 去掉国家和运营商后，最后一个通常是市
        parts.lastOrNull()
    }.getOrNull()

    /** 备用：ip.zxinc.org，location 形如「中国–广东–江门 电信」 */
    private fun cityFromZxinc(): String? = runCatching {
        val body = get("https://ip.zxinc.org/api.php?type=json")
        val loc = JSONObject(body).optString("location", "")
        if (loc.isEmpty()) return@runCatching null
        val parts = loc.split("–", "-", " ")
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "中国" && it !in ISPS }
        parts.lastOrNull()
    }.getOrNull()

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", ua).get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    class IpLocationException(message: String) : Exception(message)
}
