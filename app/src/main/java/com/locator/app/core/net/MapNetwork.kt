package com.locator.app.core.net

import android.util.Log
import okhttp3.OkHttpClient
import org.maplibre.android.module.http.HttpRequestImpl
import java.util.concurrent.TimeUnit

private const val TAG = "MapNet"

/**
 * 天地图「浏览器端」类型的 Key 会校验 Referer，原生请求默认不带，会一律返回 403。
 * 这里给 MapLibre 的全局 HTTP 客户端挂一个拦截器，只对天地图域名补 Referer / UA。
 */
object MapNetwork {

    private const val TDT_REFERER = "https://www.tianditu.gov.cn/"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    fun install() {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val resp = if (req.url.host.endsWith("tianditu.gov.cn")) {
                    chain.proceed(
                        req.newBuilder()
                            .header("Referer", TDT_REFERER)
                            .header("User-Agent", BROWSER_UA)
                            .build()
                    )
                } else {
                    chain.proceed(req)
                }
                if (!resp.isSuccessful) Log.w(TAG, "瓦片失败 ${resp.code} ${req.url}")
                resp
            }
            .build()
        HttpRequestImpl.setOkHttpClient(client)
    }
}
