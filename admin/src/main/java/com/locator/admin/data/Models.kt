package com.locator.admin.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

// ---------------------------------------------------------------- JSON 取值助手

internal fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.content ?: ""

internal fun JsonObject.int(key: String): Int =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() } ?: 0

internal fun JsonObject.dbl(key: String): Double =
    (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.intOrNull?.toDouble() } ?: 0.0

internal fun JsonObject.lng(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

internal fun JsonObject.bool(key: String): Boolean =
    (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

/** 后端把 null 和缺失都当「无」，这里统一成可空字符串 */
internal fun JsonObject.nstr(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p.content == "null") return null
    return p.content.takeIf { it.isNotBlank() }
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

// ---------------------------------------------------------------- 模型

data class Summary(
    val total: Int = 0,
    val unused: Int = 0,
    val active: Int = 0,
    val exhausted: Int = 0,
    val expired: Int = 0,
    val disabled: Int = 0
)

data class CodeItem(
    val code: String = "",
    val planId: String = "",
    val planName: String = "",
    val total: Int = 0,
    val used: Int = 0,
    val remaining: Int = 0,
    val status: String = "unused",
    val expireAt: Long? = null,
    val activatedAt: Long? = null,
    val createdAt: Long = 0,
    val deviceId: String? = null,
    val note: String = "",
    val batchId: String? = null
) {
    val statusLabel: String get() = statusText(status)
}

data class CodePage(
    val total: Int = 0,
    val page: Int = 1,
    val size: Int = 20,
    val pages: Int = 1,
    val summary: Summary = Summary(),
    val items: List<CodeItem> = emptyList()
)

data class Plan(
    val id: String = "",
    val name: String = "",
    val price: Double = 0.0,
    val total: Int = 0,
    val days: Int = 0,
    val tagline: String = "",
    val highlight: Boolean = false,
    val active: Boolean = true,
    val codes: Int = 0,
    val activated: Int = 0,
    val unitPrice: Double = 0.0
) {
    val unitPriceText: String
        get() = if (total <= 0) "—" else "¥%.3f".format(unitPrice)
}

data class Totals(
    val total: Int = 0,
    val unused: Int = 0,
    val active: Int = 0,
    val exhausted: Int = 0,
    val expired: Int = 0,
    val disabled: Int = 0,
    val activated: Int = 0,
    val usedTimes: Int = 0,
    val remainingTimes: Int = 0,
    val revenue: Double = 0.0
)

data class Today(val activate: Int = 0, val consume: Int = 0)

data class TrendPoint(val date: String = "", val activate: Int = 0, val consume: Int = 0)

data class ExpiringItem(
    val code: String = "",
    val planName: String = "",
    val expireAt: Long = 0,
    val remaining: Int = 0
)

data class Dashboard(
    val totals: Totals = Totals(),
    val today: Today = Today(),
    val trend: List<TrendPoint> = emptyList(),
    val plans: List<Plan> = emptyList(),
    val expiring: List<ExpiringItem> = emptyList(),
    val usingDefaultPassword: Boolean = false
)

data class AuditItem(
    val t: Long = 0,
    val action: String = "",
    val target: String = "",
    val detail: String = "",
    val ip: String = ""
)

data class LoginResult(val token: String = "", val usingDefaultPassword: Boolean = false)

data class CreatedBatch(
    val batchId: String = "",
    val created: Int = 0,
    val planName: String = "",
    val codes: List<String> = emptyList()
)

// ---------------------------------------------------------------- 解析

fun statusText(s: String): String = when (s) {
    "unused" -> "未使用"
    "active" -> "使用中"
    "exhausted" -> "已用尽"
    "expired" -> "已过期"
    "disabled" -> "已禁用"
    else -> s
}

fun parseSummary(o: JsonObject?): Summary {
    if (o == null) return Summary()
    return Summary(
        total = o.int("total"),
        unused = o.int("unused"),
        active = o.int("active"),
        exhausted = o.int("exhausted"),
        expired = o.int("expired"),
        disabled = o.int("disabled")
    )
}

fun parseCode(o: JsonObject): CodeItem = CodeItem(
    code = o.str("code"),
    planId = o.str("planId"),
    planName = o.str("planName").ifBlank { o.str("planId") },
    total = o.int("total"),
    used = o.int("used"),
    remaining = o.int("remaining"),
    status = o.str("displayStatus").ifBlank { o.str("status") },
    expireAt = o.lng("expireAt"),
    activatedAt = o.lng("activatedAt"),
    createdAt = o.lng("createdAt") ?: 0L,
    deviceId = o.nstr("deviceId"),
    note = o.str("note"),
    batchId = o.nstr("batchId")
)

fun parsePlan(o: JsonObject): Plan = Plan(
    id = o.str("id"),
    name = o.str("name"),
    price = o.dbl("price"),
    total = o.int("total"),
    days = o.int("days"),
    tagline = o.str("tagline"),
    highlight = o.bool("highlight"),
    active = (o["active"] as? JsonPrimitive)?.booleanOrNull ?: true,
    codes = o.int("codes"),
    activated = o.int("activated"),
    unitPrice = o.dbl("unitPrice")
)

fun parseDashboard(o: JsonObject): Dashboard {
    val t = o.obj("totals")
    val today = o.obj("today")
    val trend = (o["trend"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e ->
        (e as? JsonObject)?.let { TrendPoint(it.str("date"), it.int("activate"), it.int("consume")) }
    } ?: emptyList()
    val plans = (o["plans"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e ->
        (e as? JsonObject)?.let { parsePlan(it) }
    } ?: emptyList()
    val expiring = (o["expiring"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e ->
        (e as? JsonObject)?.let {
            ExpiringItem(it.str("code"), it.str("planName"), it.lng("expireAt") ?: 0L, it.int("remaining"))
        }
    } ?: emptyList()

    return Dashboard(
        totals = Totals(
            total = t?.int("total") ?: 0,
            unused = t?.int("unused") ?: 0,
            active = t?.int("active") ?: 0,
            exhausted = t?.int("exhausted") ?: 0,
            expired = t?.int("expired") ?: 0,
            disabled = t?.int("disabled") ?: 0,
            activated = t?.int("activated") ?: 0,
            usedTimes = t?.int("usedTimes") ?: 0,
            remainingTimes = t?.int("remainingTimes") ?: 0,
            revenue = t?.dbl("revenue") ?: 0.0
        ),
        today = Today(today?.int("activate") ?: 0, today?.int("consume") ?: 0),
        trend = trend,
        plans = plans,
        expiring = expiring,
        usingDefaultPassword = o.bool("usingDefaultPassword")
    )
}

fun parseCodePage(o: JsonObject): CodePage = CodePage(
    total = o.int("total"),
    page = o.int("page").coerceAtLeast(1),
    size = o.int("size").coerceAtLeast(1),
    pages = o.int("pages").coerceAtLeast(1),
    summary = parseSummary(o.obj("summary")),
    items = (o["items"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e ->
        (e as? JsonObject)?.let { parseCode(it) }
    } ?: emptyList()
)
