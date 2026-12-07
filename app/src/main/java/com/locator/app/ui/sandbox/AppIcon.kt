package com.locator.app.ui.sandbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap

/**
 * 取应用图标。沙盒内的包名在系统里也真实存在，所以直接用宿主 PM 拿。
 * 拿不到（被卸载、包不可见）时返回 null，由调用方画占位方块。
 */
@Composable
fun rememberAppIcon(pkg: String, sizeDp: Int = 56): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(pkg, sizeDp) {
        runCatching {
            val px = (sizeDp * ctx.resources.displayMetrics.density).toInt()
            ctx.packageManager.getApplicationIcon(pkg)
                .toBitmap(width = px, height = px)
                .asImageBitmap()
        }.getOrNull()
    }
}
