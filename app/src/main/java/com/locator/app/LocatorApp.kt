package com.locator.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.locator.app.core.license.License
import com.locator.app.core.mock.MockProviderController
import com.locator.app.core.net.MapNetwork
import com.locator.app.core.sandbox.LocatorClientConfiguration
import com.locator.app.core.sandbox.SandboxEngine
import com.locator.app.data.db.AppDatabase
import org.maplibre.android.MapLibre
import top.niunaijun.blackbox.BlackBoxCore

/**
 * Locator 同时是沙盒宿主。
 *
 * 进程模型：主进程即宿主，[BlackBoxCore] 在 attachBaseContext 阶段接管 AMS/PMS，
 * 之后通过 LauncherActivity / ProxyActivity 加载沙盒内的目标 App。
 * 目标 App 由 Bcore 派生独立子进程（`<包名>:p0` 等）运行，宿主自身的业务仍在本进程。
 *
 * 顺序约束（不要调换）：
 * 1. doAttachBaseContext —— 必须在 super 之后、任何业务初始化之前，此时才拿得到真实 base
 * 2. doCreate —— 依赖 attach 阶段建立的 ServiceManager
 * 3. 业务初始化 —— MapLibre 在 doCreate 之后，否则 native 库路径可能被沙盒的 IO hook 干扰
 */
class LocatorApp : Application() {

    val database: AppDatabase by lazy { AppDatabase.get(this) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // 必须在 Bcore 接管之前抓应用列表：新版内核的 installSystemHooks() 对宿主主进程
        // 也生效，之后再查 packageManager 只会拿到沙盒内的空结果。
        SandboxEngine.precacheInstallable(base)
        BlackBoxCore.get().doAttachBaseContext(base, LocatorClientConfiguration(base))
    }

    override fun onCreate() {
        super.onCreate()
        BlackBoxCore.get().doCreate()
        License.init(this)
        // MapLibre 必须先全局初始化一次，否则 MapView 创建时找不到 native 库。
        // 注意：13.x 起官方包只支持 Vulkan，部分国产 ROM 会卡在初始化（getMapAsync 不回调），
        // 因此固定使用 11.x（OpenGL）版本。
        MapLibre.getInstance(this)
        // HttpRequestImpl 的静态块依赖上面的初始化，所以只能放在它之后
        MapNetwork.install()
        // 服务被系统杀掉时 test provider 可能残留，让所有 app 一直读到旧模拟点。冷启动时清掉。
        // 只能在宿主主进程做：沙盒里的目标 App 会以本 Application 再走一遍 onCreate，
        // 子进程如果也执行 cleanup，会把主进程刚注册的 test provider 全部删掉，
        // 表现就是「模拟中」但 push 一直报 provider is not a test provider。
        if (isMainProcess()) {
            MockProviderController(this).cleanupStale()
        }

        selfCheck()
    }

    private fun isMainProcess(): Boolean {
        val name = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            runCatching {
                Class.forName("android.app.ActivityThread")
                    .getMethod("currentProcessName")
                    .invoke(null) as? String
            }.getOrNull()
        }
        return name == null || name == packageName
    }

    /**
     * 内核自检。宿主能否真正提供沙盒能力，取决于这几项是否在运行时可达。
     * 上线前保留（一次几毫秒），出问题时是第一个排查入口。
     */
    private fun selfCheck() {
        runCatching {
            val sbApps = SandboxEngine.listSandboxApps()
            Log.i(
                TAG,
                "host=${BlackBoxCore.getHostPkg()} uid=${BlackBoxCore.getHostUid()} " +
                    "sandboxApps=${sbApps.size} target=${SandboxEngine.currentTarget()}"
            )
            sbApps.forEach {
                Log.i(TAG, "  ${it.pkg} pattern=${SandboxEngine.patternOf(it.pkg)}")
            }
        }.onFailure { Log.w(TAG, "selfCheck failed", it) }
    }

    companion object {
        private const val TAG = "LocatorSandbox"
    }
}
