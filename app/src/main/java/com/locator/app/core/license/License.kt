package com.locator.app.core.license

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.locator.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class PlanDto(
    val id: String = "",
    val name: String = "",
    // 历史套餐里有 9.9 这类小数价格，用 Double 兜住，避免整个响应解析失败
    val price: Double = 0.0,
    val total: Int = 0,
    val days: Int = 0,
    val tagline: String = "",
    val highlight: Boolean = false
)

sealed interface ConsumeOutcome {
    data class Allowed(val remaining: Int) : ConsumeOutcome
    data class Denied(val reason: String, val message: String) : ConsumeOutcome
}

class LicenseException(message: String) : Exception(message)

/** 发码结果：开发模式下 devCode 会带上验证码，方便没配 SMTP 时联调 */
data class SendCodeResult(val expiresIn: Int, val devCode: String?)

private val JSON = "application/json".toMediaType()

/**
 * 卡密授权与计次。
 *
 * 计次策略（0.4.0 起）：**本地扣次，异步补报**。
 * - 每次开始模拟先在本地扣 1 次并立刻放行，没网也能用；
 * - 扣次同时生成 usageId 进加密队列，联网后批量 POST /sync；
 * - 服务端用 usageId 去重，重传不会多扣；
 * - 联网时用 /quota 对账，服务端数字是权威值。
 *
 * 这样「离线不能用」和「本地是明文可改」两个问题一起解决：
 * 额度缓存在 Keystore 加密的 Vault 里，改文件只会解不开，按未激活处理。
 */
object License {

    data class State(
        val activated: Boolean = false,
        val remaining: Int = 0,
        val total: Int = 0,
        val expireAt: Long = 0L,
        val planName: String = "",
        val code: String = "",
        /** 这张卡密实际绑定的邮箱（服务端为准），空表示没绑 */
        val accountEmail: String = "",
        /** 本机当前登录的邮箱，用于「换设备找回」 */
        val loginEmail: String = "",
        /** 还没上报出去的次数，界面上可以提示「待同步」 */
        val pendingCount: Int = 0,
        val busy: Boolean = false,
        val error: String? = null
    )

    val fallbackPlans = listOf(
        PlanDto("week", "体验包", 6.0, 20, 7, "一周内试个够", false),
        PlanDto("year", "长期包", 10.0, 10, 365, "一年随用随取", true),
        PlanDto("month", "高频包", 15.0, 80, 30, "重度使用最划算", false)
    )

    /** 与服务端 SESSION_REUSE_MS 保持一致，避免本地免扣、服务端却另算一次 */
    private const val SESSION_REUSE_MS = 30 * 60 * 1000L
    /** 离线队列上限。正常额度远小于这个数，只防极端情况把文件撑爆 */
    private const val MAX_PENDING = 500

    /**
     * 允许的本地时间与服务端时间的偏差。
     *
     * 服务端时间只会前进，本地时间比上次记录的服务端时间还早，只可能是用户回拨了
     * 系统时钟（为了绕过 expireAt 继续用过期卡密）。留 10 分钟容差给时区/同步抖动。
     */
    private const val CLOCK_SKEW_MS = 10 * 60 * 1000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var syncing = false

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    // ---------------------------------------------------------------- 加密存储

    @Serializable
    private data class PendingUsage(val id: String, val at: Long)

    @Serializable
    private data class Vault(
        val token: String = "",
        val code: String = "",
        val planName: String = "",
        val total: Int = 0,
        val remaining: Int = 0,
        val expireAt: Long = 0L,
        /** 卡密绑定的邮箱 */
        val boundEmail: String = "",
        /** 邮箱登录 token（与卡密 token 分开，能各自失效） */
        val accountToken: String = "",
        /** 本机最近一次验证过的邮箱 */
        val loginEmail: String = "",
        val lastSessionId: String = "",
        val lastConsumeAt: Long = 0L,
        /** 最近一次服务端响应里的时间，用于识别系统时间回拨 */
        val lastServerTime: Long = 0L,
        val pending: List<PendingUsage> = emptyList(),
        val updatedAt: Long = 0L
    )

    @Serializable
    private data class DeviceInfo(
        val brand: String = "",
        val model: String = "",
        val os: String = "",
        val app: String = ""
    )

    private fun load(context: Context): Vault {
        val raw = SecureStore.read(context) ?: return migrateLegacy(context)
        return runCatching { json.decodeFromString(Vault.serializer(), raw) }.getOrElse { Vault() }
    }

    private fun save(context: Context, vault: Vault) {
        val snapshot = vault.copy(updatedAt = System.currentTimeMillis())
        SecureStore.write(context, json.encodeToString(Vault.serializer(), snapshot))
        publish(snapshot)
    }

    private fun publish(vault: Vault) {
        _state.update {
            it.copy(
                activated = vault.token.isNotBlank(),
                remaining = vault.remaining,
                total = vault.total,
                expireAt = vault.expireAt,
                planName = vault.planName,
                code = vault.code,
                accountEmail = vault.boundEmail,
                loginEmail = vault.loginEmail,
                pendingCount = vault.pending.size
            )
        }
    }

    /** 把 0.3.x 的明文 SharedPreferences 迁进加密存储，迁完立刻抹掉明文 */
    private fun migrateLegacy(context: Context): Vault {
        val legacy = context.getSharedPreferences("locator_license", Context.MODE_PRIVATE)
        val token = legacy.getString("token", null)
        if (token.isNullOrBlank()) return Vault()

        val vault = Vault(
            token = token,
            code = legacy.getString("code", "").orEmpty(),
            planName = legacy.getString("plan_name", "").orEmpty(),
            total = legacy.getInt("total", 0),
            remaining = legacy.getInt("remaining", 0),
            expireAt = legacy.getLong("expire_at", 0L)
        )
        save(context, vault)
        legacy.edit().clear().apply()
        return vault
    }

    fun init(context: Context) {
        val appContext = context.applicationContext
        publish(load(appContext))
        // 启动时把离线攒的次数补报掉，并和服务端对一次账
        scope.launch { reconcile(appContext) }
    }

    /** 设备指纹：ANDROID_ID + 包名，取 SHA-256 前 32 位 */
    fun deviceId(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val raw = "$androidId|${context.packageName}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.substring(0, 32)
    }

    private fun deviceInfo(): DeviceInfo = DeviceInfo(
        brand = Build.BRAND.orEmpty(),
        model = Build.MODEL.orEmpty(),
        os = "Android ${Build.VERSION.RELEASE}",
        app = BuildConfig.VERSION_NAME
    )

    // ---------------------------------------------------------------- 套餐

    suspend fun fetchPlans(): List<PlanDto> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${BuildConfig.LICENSE_BASE_URL}/plans")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                json.decodeFromString(PlansResp.serializer(), text).plans
            }
        }.getOrElse { emptyList() }
    }

    // ---------------------------------------------------------------- 激活

    @Serializable
    private data class ActivateBody(
        val code: String,
        val deviceId: String,
        val device: DeviceInfo? = null,
        val accountToken: String? = null
    )

    @Serializable
    private data class ActivateResp(
        val ok: Boolean = false,
        val token: String? = null,
        val plan: PlanDto? = null,
        val total: Int = 0,
        val remaining: Int = 0,
        val expireAt: Long = 0L,
        val accountEmail: String? = null,
        val reason: String? = null,
        val message: String? = null,
        val serverTime: Long = 0L
    )

    suspend fun activate(context: Context, code: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (code.isBlank()) {
                return@withContext Result.failure(LicenseException("请输入卡密"))
            }
            _state.update { it.copy(busy = true, error = null) }
            runCatching {
                val appContext = context.applicationContext
                val current = load(appContext)
                val body = json.encodeToString(
                    ActivateBody.serializer(),
                    ActivateBody(
                        code = code.trim(),
                        deviceId = deviceId(appContext),
                        device = deviceInfo(),
                        // 已经登录过邮箱就带上，绑过账号的卡密换设备可以直接激活
                        accountToken = current.accountToken.ifBlank { null }
                    )
                ).toRequestBody(JSON)

                val req = Request.Builder()
                    .url("${BuildConfig.LICENSE_BASE_URL}/activate")
                    .post(body)
                    .build()

                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val r = runCatching {
                        json.decodeFromString(ActivateResp.serializer(), text)
                    }.getOrElse { throw LicenseException("服务返回异常（${resp.code}）") }

                    if (!r.ok || r.token.isNullOrBlank()) {
                        throw LicenseException(r.message ?: "激活失败")
                    }

                    // 换了一张卡密就把队列清掉：旧的 usageId 不该记到新卡密头上
                    val sameCode = code.trim().uppercase() == current.code
                    save(
                        appContext,
                        current.copy(
                            token = r.token,
                            code = code.trim().uppercase(),
                            planName = r.plan?.name.orEmpty(),
                            total = r.total,
                            remaining = r.remaining,
                            expireAt = r.expireAt,
                            boundEmail = r.accountEmail ?: current.boundEmail,
                            lastSessionId = "",
                            lastConsumeAt = 0L,
                            lastServerTime = r.serverTime.takeIf { it > 0 } ?: current.lastServerTime,
                            pending = if (sameCode) current.pending else emptyList()
                        )
                    )
                }
            }.onFailure {
                _state.update { s -> s.copy(busy = false, error = it.message) }
            }.onSuccess {
                _state.update { s -> s.copy(busy = false, error = null) }
            }
        }

    // ---------------------------------------------------------------- 计次

    /**
     * 扣一次并立即放行。
     *
     * 不联网、不等待；队列交给后台补报。只有「本地额度确实为 0」时才尝试
     * 联网对账（可能是换了设备、后台补量、绑邮箱找回），仍然没有才拒绝。
     */
    suspend fun consume(context: Context, sessionId: String): ConsumeOutcome =
        withContext(Dispatchers.IO) {
            if (BuildConfig.SKIP_LICENSE) {
                return@withContext ConsumeOutcome.Allowed(_state.value.remaining)
            }

            val appContext = context.applicationContext
            var vault = load(appContext)
            if (vault.token.isBlank()) {
                return@withContext ConsumeOutcome.Denied("NOT_ACTIVATED", "请先输入卡密激活")
            }

            val now = System.currentTimeMillis()

            // 系统时间回拨：本地时钟比上次服务端时间还早，说明用户改了时间想绕过
            // expireAt。过期判断用的是本地时钟，这一条是它唯一的守门人。
            if (vault.lastServerTime > 0 && now + CLOCK_SKEW_MS < vault.lastServerTime) {
                return@withContext ConsumeOutcome.Denied(
                    "CLOCK_INVALID",
                    "系统时间异常，请校准时间后再使用"
                )
            }

            if (vault.expireAt > 0 && now > vault.expireAt) {
                return@withContext ConsumeOutcome.Denied("EXPIRED", "卡密已过期")
            }

            // 手滑点停止后 30 分钟内重开，不重复扣次（与服务端口径一致）
            if (sessionId.isNotBlank() &&
                vault.lastSessionId == sessionId &&
                now - vault.lastConsumeAt < SESSION_REUSE_MS
            ) {
                save(appContext, vault.copy(lastConsumeAt = now))
                return@withContext ConsumeOutcome.Allowed(vault.remaining)
            }

            if (vault.remaining <= 0) {
                reconcile(appContext)
                vault = load(appContext)
            }
            if (vault.remaining <= 0) {
                return@withContext ConsumeOutcome.Denied("NO_QUOTA", "次数已用完")
            }

            val usage = PendingUsage(UUID.randomUUID().toString(), now)
            val next = vault.copy(
                remaining = vault.remaining - 1,
                lastSessionId = sessionId,
                lastConsumeAt = now,
                pending = (vault.pending + usage).takeLast(MAX_PENDING)
            )
            save(appContext, next)

            // 补报不阻塞开始模拟
            scope.launch { sync(appContext) }
            ConsumeOutcome.Allowed(next.remaining)
        }

    @Serializable
    private data class SyncBody(
        val token: String,
        val deviceId: String,
        val usages: List<PendingUsage>,
        val device: DeviceInfo? = null
    )

    @Serializable
    private data class SyncResp(
        val ok: Boolean = false,
        val accepted: Int = 0,
        val acceptedIds: List<String> = emptyList(),
        val used: Int = 0,
        val total: Int = 0,
        val remaining: Int = 0,
        val expireAt: Long = 0L,
        val expired: Boolean = false,
        val serverTime: Long = 0L,
        val reason: String? = null,
        val message: String? = null
    )

    /**
     * 把本地队列推给服务端。
     * 成功只移除服务端确认收下的 id，没确认的下次继续重试。
     */
    suspend fun sync(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (BuildConfig.SKIP_LICENSE) return@withContext false
        if (syncing) return@withContext false

        syncing = true
        try {
            val appContext = context.applicationContext
            val vault = load(appContext)
            if (vault.token.isBlank() || vault.pending.isEmpty()) return@withContext true

            val body = json.encodeToString(
                SyncBody.serializer(),
                SyncBody(vault.token, deviceId(appContext), vault.pending, deviceInfo())
            ).toRequestBody(JSON)

            val req = Request.Builder()
                .url("${BuildConfig.LICENSE_BASE_URL}/sync")
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val r = runCatching {
                    json.decodeFromString(SyncResp.serializer(), text)
                }.getOrNull() ?: return@withContext false

                if (!r.ok) {
                    // 过期：服务端已不再接受补报，清空队列并把本地额度归零。
                    // 不清的话会无限重试，界面还会一直显示剩余次数。
                    if (r.expired) {
                        val stale = load(appContext)
                        save(
                            appContext,
                            stale.copy(
                                pending = emptyList(),
                                remaining = 0,
                                expireAt = r.expireAt.takeIf { it > 0 } ?: stale.expireAt,
                                lastServerTime = r.serverTime.takeIf { it > 0 } ?: stale.lastServerTime
                            )
                        )
                        return@withContext true
                    }
                    return@withContext false
                }

                // 上报期间可能又扣了新的，重新读一遍再合并，避免覆盖掉新记录
                val latest = load(appContext)
                val accepted = r.acceptedIds.toSet()
                val left = latest.pending.filterNot { it.id in accepted }
                save(
                    appContext,
                    latest.copy(
                        pending = left,
                        // 队列清空后服务端数字就是权威值；还有残留说明有失败项，先信本地
                        remaining = if (left.isEmpty()) r.remaining else latest.remaining,
                        total = if (r.total > 0) r.total else latest.total,
                        expireAt = if (r.expireAt > 0) r.expireAt else latest.expireAt,
                        lastServerTime = r.serverTime.takeIf { it > 0 } ?: latest.lastServerTime
                    )
                )
                true
            }
        } catch (e: Exception) {
            false
        } finally {
            syncing = false
        }
    }

    @Serializable
    private data class QuotaBody(val token: String)

    @Serializable
    private data class QuotaResp(
        val ok: Boolean = false,
        val plan: PlanDto? = null,
        val total: Int = 0,
        val used: Int = 0,
        val remaining: Int = 0,
        val expireAt: Long = 0L,
        val accountEmail: String? = null,
        val expired: Boolean = false,
        val serverTime: Long = 0L,
        val reason: String? = null,
        val message: String? = null
    )

    /**
     * 对账：先补报，队列空了再拉服务端权威值。
     * 队列没空就跳过，否则会把「还没报上去的次数」当成都还没扣。
     */
    suspend fun reconcile(context: Context) {
        if (BuildConfig.SKIP_LICENSE) return
        val appContext = context.applicationContext

        sync(appContext)

        val vault = load(appContext)
        if (vault.token.isBlank() || vault.pending.isNotEmpty()) return

        withContext(Dispatchers.IO) {
            runCatching {
                // 走 POST body 而不是 GET query：token 有效期 7 天，放 URL 里会被
                // 服务端 access log、代理日志原样记下来。
                val reqBody = json.encodeToString(QuotaBody.serializer(), QuotaBody(vault.token))
                    .toRequestBody(JSON)
                val req = Request.Builder()
                    .url("${BuildConfig.LICENSE_BASE_URL}/quota")
                    .post(reqBody)
                    .build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val r = json.decodeFromString(QuotaResp.serializer(), text)
                    if (!r.ok) return@runCatching

                    val latest = load(appContext)
                    save(
                        appContext,
                        latest.copy(
                            remaining = r.remaining,
                            total = if (r.total > 0) r.total else latest.total,
                            expireAt = if (r.expireAt > 0) r.expireAt else latest.expireAt,
                            planName = r.plan?.name ?: latest.planName,
                            boundEmail = r.accountEmail ?: latest.boundEmail,
                            lastServerTime = r.serverTime.takeIf { it > 0 } ?: latest.lastServerTime
                        )
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- 可选账号

    @Serializable
    private data class SendCodeBody(val email: String)

    @Serializable
    private data class SendCodeResp(
        val ok: Boolean = false,
        val expiresIn: Int = 300,
        val dev: Boolean = false,
        val devCode: String? = null,
        val message: String? = null
    )

    @Serializable
    private data class VerifyBody(val email: String, val code: String)

    @Serializable
    private data class VerifyResp(
        val ok: Boolean = false,
        val accountToken: String? = null,
        val email: String? = null,
        val message: String? = null
    )

    @Serializable
    private data class AccountBody(val token: String, val accountToken: String)

    @Serializable
    private data class RestoreBody(
        val accountToken: String,
        val deviceId: String,
        val device: DeviceInfo? = null
    )

    @Serializable
    private data class AccountResp(
        val ok: Boolean = false,
        val token: String? = null,
        val code: String? = null,
        val email: String? = null,
        val plan: PlanDto? = null,
        val total: Int = 0,
        val used: Int = 0,
        val remaining: Int = 0,
        val expireAt: Long = 0L,
        val accountEmail: String? = null,
        val message: String? = null,
        val serverTime: Long = 0L
    )

    /** 发送邮箱验证码。没配 SMTP 时开发模式会把码带回来，直接填到界面上 */
    suspend fun sendCode(email: String): Result<SendCodeResult> = withContext(Dispatchers.IO) {
        runCatching {
            val body = json.encodeToString(SendCodeBody.serializer(), SendCodeBody(email.trim()))
                .toRequestBody(JSON)
            val req = Request.Builder()
                .url("${BuildConfig.LICENSE_BASE_URL}/auth/send-code")
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val r = runCatching {
                    json.decodeFromString(SendCodeResp.serializer(), text)
                }.getOrElse { throw LicenseException("服务返回异常（${resp.code}）") }

                if (!r.ok) throw LicenseException(r.message ?: "验证码发送失败")
                SendCodeResult(r.expiresIn, r.devCode)
            }
        }
    }

    /** 校验验证码，成功后本机记住邮箱登录态 */
    suspend fun verifyCode(context: Context, email: String, code: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = json.encodeToString(
                    VerifyBody.serializer(),
                    VerifyBody(email.trim(), code.trim())
                ).toRequestBody(JSON)
                val req = Request.Builder()
                    .url("${BuildConfig.LICENSE_BASE_URL}/auth/verify")
                    .post(body)
                    .build()

                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val r = runCatching {
                        json.decodeFromString(VerifyResp.serializer(), text)
                    }.getOrElse { throw LicenseException("服务返回异常（${resp.code}）") }

                    if (!r.ok || r.accountToken.isNullOrBlank()) {
                        throw LicenseException(r.message ?: "验证失败")
                    }
                    val mail = r.email ?: email.trim().lowercase()

                    val appContext = context.applicationContext
                    val vault = load(appContext)
                    save(appContext, vault.copy(accountToken = r.accountToken, loginEmail = mail))
                    mail
                }
            }
        }

    /** 把当前卡密绑到刚验证过的邮箱上 */
    suspend fun bindEmail(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val vault = load(appContext)
            if (vault.token.isBlank()) throw LicenseException("请先激活卡密")
            if (vault.accountToken.isBlank()) throw LicenseException("请先验证邮箱")

            val body = json.encodeToString(
                AccountBody.serializer(),
                AccountBody(vault.token, vault.accountToken)
            ).toRequestBody(JSON)
            val req = Request.Builder()
                .url("${BuildConfig.LICENSE_BASE_URL}/account/bind")
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val r = runCatching {
                    json.decodeFromString(AccountResp.serializer(), text)
                }.getOrElse { throw LicenseException("服务返回异常（${resp.code}）") }

                if (!r.ok) throw LicenseException(r.message ?: "绑定失败")
                val mail = r.email ?: vault.loginEmail

                val latest = load(appContext)
                save(appContext, latest.copy(boundEmail = mail, loginEmail = mail))
                mail
            }
        }
    }

    /** 新设备用邮箱找回：把账号名下的额度接到本机，不计换绑次数 */
    suspend fun restoreByEmail(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val vault = load(appContext)
            if (vault.accountToken.isBlank()) throw LicenseException("请先验证邮箱")

            val body = json.encodeToString(
                RestoreBody.serializer(),
                RestoreBody(vault.accountToken, deviceId(appContext), deviceInfo())
            ).toRequestBody(JSON)
            val req = Request.Builder()
                .url("${BuildConfig.LICENSE_BASE_URL}/account/restore")
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val r = runCatching {
                    json.decodeFromString(AccountResp.serializer(), text)
                }.getOrElse { throw LicenseException("服务返回异常（${resp.code}）") }

                if (!r.ok || r.token.isNullOrBlank()) {
                    throw LicenseException(r.message ?: "没有找到可用的卡密")
                }
                val mail = r.email ?: vault.loginEmail

                val latest = load(appContext)
                save(
                    appContext,
                    latest.copy(
                        token = r.token,
                        code = r.code ?: latest.code,
                        planName = r.plan?.name ?: latest.planName,
                        total = r.total,
                        remaining = r.remaining,
                        expireAt = r.expireAt,
                        boundEmail = r.accountEmail ?: mail,
                        loginEmail = mail,
                        // 旧设备攒的队列不能带到新设备，否则会重复记账
                        pending = emptyList(),
                        lastSessionId = "",
                        lastConsumeAt = 0L,
                        lastServerTime = r.serverTime.takeIf { it > 0 } ?: latest.lastServerTime
                    )
                )
                mail
            }
        }
    }

    fun signOut(context: Context) {
        SecureStore.clear(context)
        _state.value = State()
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    @Serializable
    private data class PlansResp(val ok: Boolean = false, val plans: List<PlanDto> = emptyList())
}
