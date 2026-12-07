package com.locator.app.core.sandbox

import android.content.Context
import top.niunaijun.blackbox.app.configuration.ClientConfiguration

/**
 * 沙盒宿主配置。
 *
 * 宿主包名必须动态取：debug 构建带 `.debug` 后缀，写死会让 Bcore 的进程名判定
 * （`processName == hostPkg`）失配，宿主被误认为目标 App 客户端进程。
 *
 * 开关含义：
 * - [isHideRoot]：向沙盒内的目标 App 隐藏 root 痕迹。目标 App 反作弊越强越需要开，
 *   但擦除本身有兼容风险，先在真机验证后再逐项打开。
 * - [isEnableDaemonService]：常驻前台服务保活，避免沙盒子进程被系统回收。
 *   代价是一条常驻通知。
 *
 * 注：新版 Bcore 已移除 Xposed 支持，配置里不再有 isHideXposed。
 */
class LocatorClientConfiguration(private val ctx: Context) : ClientConfiguration() {

    override fun getHostPackageName(): String = ctx.packageName

    override fun isHideRoot(): Boolean = false

    override fun isEnableDaemonService(): Boolean = true

    override fun isEnableLauncherActivity(): Boolean = true
}
