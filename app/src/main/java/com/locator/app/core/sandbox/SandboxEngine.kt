package com.locator.app.core.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import java.text.Collator
import java.util.Locale
import com.locator.app.core.mock.MockState
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager

/**
 * 沙盒引擎。App 内唯一允许直接触碰 Bcore 的出口，UI 层只依赖这一层。
 *
 * 虚拟定位走 Bcore 的 fake 层（[BLocationManager] → `IBLocationManagerService`），
 * 不是 Xposed。目标 App 通过 `ILocationManager` 拿到的坐标在这一层就被替换，
 * 且生成的 Location 不调 `setMock()`，因此 `isFromMockProvider` 天然为 false。
 *
 * 三种模式（与 Bcore 对齐）：
 * - 关闭：目标 App 读真实位置
 * - 全局：沙盒内所有 App 共用同一坐标
 * - 单包：只对指定包生效，其余读真实位置
 */
object SandboxEngine {

    /** Bcore 的用户空间，0 = 主用户。多开场景才需要别的值 */
    const val USER = 0

    private const val TAG = "LocatorSandbox"

    /**
     * 各厂商系统应用/组件的包名前缀。末尾带点，避免误伤
     * （`com.mi.` 不会匹配 `com.microsoft.*`）。
     */
    private val SYSTEM_PREFIXES = listOf(
        "android.",
        "com.android.",
        "com.google.",
        "com.miui.",
        "com.mi.",
        "com.xiaomi.",
        "com.mipay.",
        "com.duokan.",
        "com.iflytek.",
        "cn.miui.",
        "com.qualcomm.",
        "com.qti.",
        "com.mediatek.",
        "org.codeaurora.",
        "com.sec.",
        "com.samsung.",
        "com.huawei.",
        "com.hihonor.",
        "com.oppo.",
        "com.coloros.",
        "com.oplus.",
        "com.vivo.",
        "com.bbk.",
        "com.oneplus.",
        "com.realme."
    )

    data class Entry(
        val pkg: String,
        val label: String,
        val inSandbox: Boolean,
        val system: Boolean
    )

    // ---------------- 查询 ----------------

    /** 沙盒内已安装的应用 */
    fun listSandboxApps(): List<Entry> =
        runCatching {
            BlackBoxCore.get()
                .getInstalledApplications(PackageManager.GET_META_DATA, USER)
                .map { Entry(it.packageName, resolveLabel(it, BlackBoxCore.getContext().packageManager), inSandbox = true, system = false) }
                .sortedBy { it.label }
        }.getOrElse { emptyList() }

    /** 系统已安装、可加进沙盒的应用（排除自身和沙盒内已有的） */
    /** 可加入沙盒的应用：只要用户自己装的，系统组件一律不出现 */
    fun listInstallable(
        ctx: Context,
        inBox: Set<String> = emptySet()
    ): List<Entry> {
        // 优先用 attach 阶段抓好的快照（见 precacheInstallable）
        val all = cachedInstallable ?: collectInstallable(ctx)
        return all.filter { it.pkg !in inBox }
    }

    /**
     * 系统应用列表快照，必须在 [BlackBoxCore.doAttachBaseContext] **之前**抓。
     *
     * 新版内核的 installSystemHooks() 对宿主主进程同样生效，之后宿主再调用
     * packageManager 查询，拿到的是虚拟 PM 的结果（宿主视角下沙盒外应用为 0 个），
     * 「添加应用」页会变成「没有可添加的应用」。所以提前查一次并缓存。
     */
    private var cachedInstallable: List<Entry>? = null

    /**
     * 每个应用的真正启动入口（系统解析结果）。
     *
     * BlackBox 自带的 getLaunchIntentForPackage 对大众点评这类多入口 App 会选到
     * 推送过渡页（HPActivity），它 onCreate 后自己 finish，表现就是「点了没反应」。
     * 这里在 Bcore 接管前用系统 PM 解析一次，启动时优先走显式组件。
     */
    private val cachedLaunchComponents = mutableMapOf<String, android.content.ComponentName>()

    fun precacheInstallable(ctx: Context) {
        if (cachedInstallable == null) {
            cachedInstallable = collectInstallable(ctx)
        }
    }

    /** 实际查询逻辑，供缓存与兜底共用 */
    private fun collectInstallable(ctx: Context): List<Entry> {
        val self = ctx.packageName
        val pm = ctx.packageManager
        // 一次解析就把「有哪些桌面入口 + 各自的组件名」都拿到。
        // 不能只留包名再去调 getLaunchIntentForPackage：attachBaseContext 阶段
        // 系统服务尚未完全就绪，该调用会返回 null，release 包里因此拿不到组件，
        // 启动时回退到 BlackBox 自带的 launchApk，多入口的 App（点评等）被选到
        // 推送过渡页，表现就是「点了打不开」。
        val launchers = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0
            )
        }.getOrElse { emptyList() }

        val launchable = launchers.mapNotNull { it.activityInfo?.packageName }.toSet()
        val launchComponents = launchers
            .mapNotNull { it.activityInfo }
            .filter { it.packageName != self }
            .associate { it.packageName to ComponentName(it.packageName, it.name) }

        return runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .asSequence()
                .filter { it.packageName != self }
                .filter { it.packageName in launchable }
                .filterNot { isSystemLike(it.packageName) }
                .map { Entry(it.packageName, resolveLabel(it, pm), inSandbox = false, system = false) }
                .sortedWith(compareBy(Collator.getInstance(Locale.CHINA)) { it.label })
                .toList()
                .also { list ->
                    // 记录每个应用的真实入口，供 launch 走显式组件
                    list.forEach { entry ->
                        cachedLaunchComponents[entry.pkg] = launchComponents[entry.pkg]
                            ?: runCatching {
                                pm.getLaunchIntentForPackage(entry.pkg)?.component
                            }.getOrNull()
                            ?: return@forEach
                    }
                    Log.i(
                        TAG,
                        "collectInstallable: launchable=${launchable.size} " +
                            "installable=${list.size} components=${cachedLaunchComponents.size}"
                    )
                }
        }.getOrElse {
            Log.w(TAG, "collectInstallable failed", it)
            emptyList()
        }
    }

    /**
     * 判定「系统自带」。
     *
     * 不能用 `ApplicationInfo.FLAG_SYSTEM`：MIUI 等国产 ROM 把预装应用（笔记、计算器、邮件）
     * 装进 `/data/app`，flags 里根本没有 SYSTEM，和用户自己装的一模一样；
     * 走 APK 路径判断同样失效（都在 /data/app）。
     * 所以只能按包名前缀识别，这是唯一在真机上稳定的信号。
     */
    private fun isSystemLike(pkg: String): Boolean =
        SYSTEM_PREFIXES.any { pkg.startsWith(it) }

    fun isInSandbox(pkg: String): Boolean =
        runCatching { BlackBoxCore.get().isInstalled(pkg, USER) }.getOrDefault(false)

    // ---------------- 生命周期 ----------------

    /** 返回 null 表示成功，否则是错误信息 */
    fun install(pkg: String): String? = runCatching {
        // Binder 调用偶发返回 null（:black_box 进程刚被系统回收、或安装服务尚未就绪），
        // 直接取 r.success 会抛 NPE，界面上只会显示一串混淆后的堆栈。
        // 这里转成人能看懂的提示，用户退出重进即可恢复。
        val r = BlackBoxCore.get().installPackageAsUser(pkg, USER)
            ?: return@runCatching "安装服务未响应，请退出应用重进后再试"
        if (r.success) {
            // 模拟进行中才装进来的应用默认 pattern=CLOSE，会读到真实位置。
            // 继承全局模拟状态：已有应用在模拟，就把新应用一起打开并给当前坐标。
            applyRunningTargetTo(pkg)
            null
        } else {
            (r.msg ?: "安装失败")
        }
    }.getOrElse { it.message ?: "安装异常" }

    fun uninstall(pkg: String) {
        runCatching { BlackBoxCore.get().uninstallPackageAsUser(pkg, USER) }
    }

    /**
     * 模拟进行中安装的新应用，继承当前全局坐标与开关。
     *
     * LocationPushService 的 syncSandbox 只在装应用之前枚举过一次列表，
     * 之后新应用永远不会被 setPattern，表现就是「Locator 显示深圳，目标 App 还在真实位置」。
     */
    private fun applyRunningTargetTo(pkg: String) {
        runCatching {
            val mgr = BLocationManager.get()
            val running = listSandboxApps().any { it.pkg != pkg && patternOf(it.pkg) != 0 }
            if (!running) return@runCatching
            val location = mgr.globalLocation ?: return@runCatching
            mgr.setGlobalLocation(location)
            mgr.setPattern(USER, pkg, BLocationManager.GLOBAL_MODE)
            Log.i(TAG, "applyRunningTargetTo $pkg lat=${location.latitude} lon=${location.longitude}")
        }.onFailure { Log.w(TAG, "applyRunningTargetTo failed", it) }
    }

    fun launch(pkg: String): Boolean =
        runCatching {
            reapplyTargetIfSimulating()
            val component = cachedLaunchComponents[pkg]
            if (component != null) {
                // 用系统解析到的真实入口，绕开 BlackBox 解析多入口 App 时选错 Activity 的问题
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    this.component = component
                    // LauncherActivity 靠 intent.getPackage() 取目标包名，只设 component 会是 null
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                }
                BlackBoxCore.get().startActivity(intent, USER)
                true
            } else {
                BlackBoxCore.get().launchApk(pkg, USER)
            }
        }.getOrDefault(false)

    // ---------------- 虚拟定位 ----------------

    /**
     * 模拟进行中时，启动目标 App 前补一次下发。
     *
     * 宿主进程被系统回收后，`:black` 里的 BLocationManagerService 可能拿到空配置，
     * 目标进程就会读到 pattern=0（真实位置）。只要服务在跑，这里把当前坐标重写一遍。
     */
    private fun reapplyTargetIfSimulating() {
        if (!MockState.state.value.running) return
        runCatching {
            val mgr = BLocationManager.get()
            val apps = listSandboxApps()
            if (apps.isEmpty()) return@runCatching
            if (apps.any { patternOf(it.pkg) != BLocationManager.CLOSE_MODE }) return@runCatching
            val location = mgr.globalLocation ?: return@runCatching
            mgr.setGlobalLocation(location)
            apps.forEach { mgr.setPattern(USER, it.pkg, BLocationManager.GLOBAL_MODE) }
            Log.i(TAG, "reapplyTarget lat=${location.latitude} lon=${location.longitude} apps=${apps.size}")
        }.onFailure { Log.w(TAG, "reapplyTarget failed", it) }
    }

    /** pkg 为 null 时对所有沙盒应用生效 */
    fun setTarget(lat: Double, lon: Double, pkg: String? = null) {
        val loc = BLocation(lat, lon)
        val mgr = BLocationManager.get()
        if (pkg == null) {
            mgr.setGlobalLocation(loc)
            listSandboxApps().forEach { mgr.setPattern(USER, it.pkg, BLocationManager.GLOBAL_MODE) }
        } else {
            mgr.setPattern(USER, pkg, BLocationManager.OWN_MODE)
            mgr.setLocation(USER, pkg, loc)
        }
    }

    fun clearTarget(pkg: String? = null) {
        val mgr = BLocationManager.get()
        if (pkg == null) {
            listSandboxApps().forEach { mgr.setPattern(USER, it.pkg, BLocationManager.CLOSE_MODE) }
        } else {
            mgr.setPattern(USER, pkg, BLocationManager.CLOSE_MODE)
        }
    }

    /**
     * 读回当前生效的坐标，供 UI 回显。
     *
     * 不能直接读全局坐标：`clearTarget` 只把 pattern 置为关闭，全局坐标作为"上次用过什么"
     * 仍留在配置里。所以要先确认至少有一个沙盒应用处于开启状态，否则返回 null。
     */
    fun currentTarget(): Pair<Double, Double>? =
        runCatching {
            val apps = listSandboxApps()
            if (apps.isEmpty()) return null
            if (apps.none { patternOf(it.pkg) != 0 }) return null
            BLocationManager.get().globalLocation?.let { it.latitude to it.longitude }
        }.getOrNull()

    /** 0=关闭 1=全局 2=单包，-1 表示读取失败 */
    fun patternOf(pkg: String): Int =
        runCatching { BLocationManager.get().getPattern(USER, pkg) }.getOrDefault(-1)

    // ---------------- 工具 ----------------

    /**
     * 应用名解析。
     *
     * 必须显式传入 PackageManager：缓存发生在 doAttachBaseContext 之前，
     * 那时 BlackBoxCore.getContext() 还是 null，用它会让所有应用名回退成包名
     * （界面上就是一串 cn.xxx.xxx）。
     */
    private fun resolveLabel(
        info: android.content.pm.ApplicationInfo,
        pm: android.content.pm.PackageManager
    ): String =
        runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName)
}
