package com.locator.admin.data

import com.locator.admin.BuildConfig
import com.locator.admin.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 后台接口封装。
 *
 * 服务端是纯 JSON，字段随版本会加（比如新加设备信息），所以这里不追求严格 DTO，
 * 缺失字段一律给默认值，避免「服务端多加一个字段客户端就解析崩」。
 */
object Api {

    private const val TAG = "AdminApi"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    class ApiException(val status: Int, message: String) : Exception(message) {
        val isAuth: Boolean get() = status == 401
    }

    var baseUrl: String = BuildConfig.DEFAULT_BASE_URL
        private set

    private var token: String = ""

    fun load() {
        baseUrl = Prefs.baseUrl
        token = Prefs.token
    }

    fun setBaseUrl(raw: String) {
        Prefs.baseUrl = raw
        baseUrl = Prefs.baseUrl
    }

    fun setToken(t: String) {
        token = t
        Prefs.token = t
    }

    fun logout() {
        token = ""
        Prefs.clearToken()
    }

    fun hasToken(): Boolean = token.isNotBlank()

    private fun url(path: String, query: Map<String, String?> = emptyMap()): String {
        val q = query.entries
            .filter { !it.value.isNullOrBlank() }
            .joinToString("&") { (k, v) ->
                "$k=${URLEncoder.encode(v!!, "UTF-8")}"
            }
        return "$baseUrl/v1/admin$path" + if (q.isEmpty()) "" else "?$q"
    }

    private fun errorMessage(status: Int, body: String, fallback: String): String {
        val msg = runCatching {
            json.parseToJsonElement(body).jsonObject["message"]?.let { (it as JsonPrimitive).content }
        }.getOrNull()
        if (!msg.isNullOrBlank()) return msg
        return when (status) {
            0 -> "连不上服务，请检查服务器地址与网络"
            401 -> "登录已失效，请重新登录"
            404 -> "接口不存在，请确认服务端版本"
            in 500..599 -> "服务端异常（$status）"
            else -> "$fallback（$status）"
        }
    }

    /** 任意请求返回 401 时回调，由界面层统一踢回登录页 */
    var onUnauthorized: (() -> Unit)? = null

    private fun isAuthFailure(e: ApiException): Boolean = e.status == 401

    private suspend fun raw(
        method: String,
        path: String,
        body: JsonObject? = null,
        query: Map<String, String?> = emptyMap(),
        auth: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url(path, query))
        if (auth && token.isNotBlank()) builder.header("Authorization", "Bearer $token")

        val payload = body?.toString()?.toRequestBody(JSON_MEDIA)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(payload ?: EMPTY_BODY)
            "PUT" -> builder.put(payload ?: EMPTY_BODY)
            "PATCH" -> builder.patch(payload ?: EMPTY_BODY)
            "DELETE" -> builder.delete()
            else -> builder.get()
        }

        try {
            client.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw ApiException(res.code, errorMessage(res.code, text, "请求失败"))
                }
                // 服务端约定 ok:false 也算失败（HTTP 200 但业务拒绝）
                val okFlag = runCatching {
                    (json.parseToJsonElement(text).jsonObject["ok"] as? JsonPrimitive)?.content
                }.getOrNull()
                if (okFlag == "false") {
                    throw ApiException(res.code, errorMessage(res.code, text, "操作未成功"))
                }
                text
            }
        } catch (e: ApiException) {
            if (isAuthFailure(e) && auth) onUnauthorized?.invoke()
            throw e
        } catch (e: Exception) {
            throw ApiException(0, e.message?.let { "连不上服务：$it" } ?: "连不上服务")
        }
    }

    private suspend fun objCall(
        method: String,
        path: String,
        body: JsonObject? = null,
        query: Map<String, String?> = emptyMap(),
        auth: Boolean = true
    ): JsonObject {
        val text = raw(method, path, body, query, auth)
        return runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw ApiException(200, "服务返回格式异常") }
    }

    private val EMPTY_BODY = ByteArray(0).toRequestBody(JSON_MEDIA)

    // ------------------------------------------------------------ 鉴权

    suspend fun login(password: String): LoginResult {
        val o = objCall(
            "POST", "/login",
            body = buildJsonObject { put("password", password) },
            auth = false
        )
        val t = o.str("token")
        if (t.isBlank()) throw ApiException(200, "登录响应缺少 token")
        setToken(t)
        // /me 里带 usingDefaultPassword，用于提醒改默认密码
        val me = runCatching { objCall("GET", "/me") }.getOrNull()
        return LoginResult(
            token = t,
            usingDefaultPassword = me?.bool("usingDefaultPassword")
                ?: o.bool("usingDefaultPassword")
        )
    }

    /** 冷启动校验 token 是否还有效（12 小时过期） */
    suspend fun verifyToken(): Boolean = runCatching { objCall("GET", "/me") }.isSuccess

    // ------------------------------------------------------------ 概览

    suspend fun dashboard(): Dashboard = parseDashboard(objCall("GET", "/stats"))

    // ------------------------------------------------------------ 卡密

    suspend fun codes(
        q: String = "",
        planId: String = "",
        status: String = "",
        page: Int = 1,
        size: Int = 20
    ): CodePage = parseCodePage(
        objCall(
            "GET", "/codes",
            query = mapOf(
                "q" to q,
                "planId" to planId,
                "status" to status,
                "page" to page.toString(),
                "size" to size.toString()
            )
        )
    )

    suspend fun createCodes(planId: String, count: Int, note: String): CreatedBatch {
        val o = objCall(
            "POST", "/codes",
            body = buildJsonObject {
                put("planId", planId)
                put("count", count)
                put("note", note)
            }
        )
        return CreatedBatch(
            batchId = o.str("batchId"),
            created = o.int("created"),
            planName = o.obj("plan")?.str("name") ?: "",
            codes = (o["codes"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        )
    }

    suspend fun deleteCode(code: String) {
        objCall("DELETE", "/codes/${enc(code)}")
    }

    /** 解绑设备：换机兜底，不动次数与期限，只清绑定关系并归零换绑次数 */
    suspend fun unbindCode(code: String) {
        objCall("POST", "/codes/${enc(code)}/unbind")
    }

    /** 卡密只允许删除，所以批量接口只保留删除动作 */
    suspend fun deleteCodes(codes: List<String>): Int {
        val o = objCall(
            "POST", "/codes/bulk",
            body = buildJsonObject {
                put("action", "delete")
                put("codes", kotlinx.serialization.json.JsonArray(codes.map { JsonPrimitive(it) }))
            }
        )
        return o.int("affected")
    }


    // ------------------------------------------------------------ 套餐

    suspend fun plans(): List<Plan> {
        val o = objCall("GET", "/plans")
        return o["plans"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.let(::parsePlan) } ?: emptyList()
    }

    suspend fun createPlan(body: JsonObject): Plan = parsePlan(objCall("POST", "/plans", body = body))

    suspend fun updatePlan(id: String, body: JsonObject): Plan =
        parsePlan(objCall("PUT", "/plans/${enc(id)}", body = body))

    suspend fun deletePlan(id: String) {
        objCall("DELETE", "/plans/${enc(id)}")
    }

    suspend fun reorderPlans(ids: List<String>) {
        objCall(
            "POST", "/plans/reorder",
            body = buildJsonObject {
                put("ids", kotlinx.serialization.json.JsonArray(ids.map { JsonPrimitive(it) }))
            }
        )
    }

    // ------------------------------------------------------------ 日志

    suspend fun audit(limit: Int = 80): List<AuditItem> {
        val o = objCall("GET", "/audit", query = mapOf("limit" to limit.toString()))
        return o["items"]?.jsonArray?.mapNotNull { e ->
            (e as? JsonObject)?.let {
                AuditItem(
                    t = it.lng("t") ?: 0L,
                    action = it.str("action"),
                    target = it.str("target"),
                    detail = it.str("detail"),
                    ip = it.str("ip")
                )
            }
        } ?: emptyList()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
