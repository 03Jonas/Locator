package com.locator.admin.core

import android.content.Context
import android.content.SharedPreferences
import com.locator.admin.BuildConfig

/**
 * 后台本地配置：服务器地址与登录 token。
 *
 * 后台是内部工具，不存服务端密码，只存 12 小时有效的 HMAC token。
 */
object Prefs {

    private const val FILE = "locator_admin"
    private const val K_BASE = "base_url"
    private const val K_TOKEN = "token"
    private const val K_SAVED_AT = "token_saved_at"

    private var sp: SharedPreferences? = null

    fun init(context: Context) {
        if (sp == null) {
            sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    /** 服务器地址：默认取构建期探测到的局域网地址，登录页可改 */
    var baseUrl: String
        get() = sp?.getString(K_BASE, null)?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_BASE_URL
        set(v) = sp?.edit()?.putString(K_BASE, normalizeBase(v))?.apply() ?: Unit

    var token: String
        get() = sp?.getString(K_TOKEN, "").orEmpty()
        set(v) {
            sp?.edit()?.apply {
                putString(K_TOKEN, v)
                putLong(K_SAVED_AT, System.currentTimeMillis())
            }?.apply()
        }

    var tokenSavedAt: Long
        get() = sp?.getLong(K_SAVED_AT, 0L) ?: 0L
        set(v) {
            sp?.edit()?.putLong(K_SAVED_AT, v)?.apply()
        }

    fun clearToken() {
        sp?.edit()?.remove(K_TOKEN)?.remove(K_SAVED_AT)?.apply()
    }

    /**
     * 把用户随手输入的地址规整成 `scheme://host:port`。
     *
     * 现场常见输入：`license.example.com:8443`、`http://192.168.1.224:8787/v1/`、
     * `192.168.1.224:8787/v1/admin`。统一去掉尾部路径，避免拼出 `/v1/v1/admin`。
     *
     * 没写 scheme 时按端口判断：8443 是线上 HTTPS，其余（8787 内网调试）按 HTTP。
     */
    fun normalizeBase(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return BuildConfig.DEFAULT_BASE_URL
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = if (s.contains(":8443")) "https://$s" else "http://$s"
        }
        s = s.trimEnd('/')
        for (suffix in listOf("/v1/admin", "/v1")) {
            if (s.endsWith(suffix)) s = s.removeSuffix(suffix)
        }
        return s.trimEnd('/')
    }
}
