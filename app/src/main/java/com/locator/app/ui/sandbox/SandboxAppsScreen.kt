package com.locator.app.ui.sandbox

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.core.net.GeoApi
import com.locator.app.core.sandbox.SandboxEngine
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BottomBarSpace
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import java.util.Locale

/** 坐标 → 地址名的内存缓存，最多 32 条。切换 tab 不会重复打逆地理接口。 */
private val addressCache = android.util.LruCache<String, String>(32)

private fun cacheKey(lat: Double, lon: Double) = String.format(Locale.US, "%.4f,%.4f", lat, lon)

/**
 * 沙盒首页：已装进容器的应用。
 *
 * 点击启动，长按出菜单（启动 / 移除）。右上角 + 进入系统应用选择页。
 * 顶部那条是可点击的目标位置，点进「定位」页改坐标。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SandboxAppsScreen(
    refreshKey: Int,
    onAdd: () -> Unit,
    onOpenTarget: () -> Unit,
    onLaunch: (String) -> Unit,
    onUninstall: (String) -> Unit
) {
    val apps = remember(refreshKey) { SandboxEngine.listSandboxApps() }
    val target = remember(refreshKey) { SandboxEngine.currentTarget() }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var address by remember(target) { mutableStateOf<String?>(null) }
    var resolving by remember(target) { mutableStateOf(false) }

    // 目标位置显示地址名而不是经纬度：坐标对用户没有意义，地址才能确认选对了地方
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        val key = cacheKey(t.first, t.second)
        addressCache.get(key)?.let {
            address = it
            return@LaunchedEffect
        }
        resolving = true
        address = GeoApi.reverse(t.second, t.first).getOrNull()
        resolving = false
        address?.let { addressCache.put(key, it) }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {

        // 标题栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 56.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "沙盒应用",
                    fontSize = 26.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    color = Ink
                )
                Text(
                    if (apps.isEmpty()) "把一个 App 放进来，就能改它的定位" else "${apps.size} 个应用在沙盒中运行",
                    fontSize = 13.sp,
                    color = InkTertiary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(BrandBlue)
                    .combinedClickable(onClick = onAdd, onLongClick = onAdd),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, "添加应用", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

        // 目标位置条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(BrandBlueSoft)
                .combinedClickable(onClick = onOpenTarget, onLongClick = onOpenTarget)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Place, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text("目标位置", fontSize = 11.sp, color = InkTertiary, letterSpacing = 0.4.sp)
                Text(
                    when {
                        target == null -> "未设置，点这里选点"
                        address != null -> address!!
                        resolving -> "正在识别位置…"
                        else -> "已选位置"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (target == null) InkTertiary else Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
            Text("去设置", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
        }

        if (apps.isEmpty()) {
            EmptyHint(onAdd = onAdd, modifier = Modifier.weight(1f))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(
                    start = 12.dp, end = 12.dp, top = 8.dp,
                    bottom = BottomBarSpace + 16.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(apps, key = { it.pkg }) { app ->
                    Box {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .combinedClickable(
                                    onClick = { onLaunch(app.pkg) },
                                    onLongClick = { menuFor = app.pkg }
                                )
                                .padding(vertical = 6.dp, horizontal = 2.dp)
                        ) {
                            val icon = rememberAppIcon(app.pkg)
                            if (icon != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = icon,
                                    contentDescription = app.label,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Canvas),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        app.label.take(1),
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = InkTertiary
                                    )
                                }
                            }
                            Text(
                                app.label,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                color = Ink,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 7.dp, start = 2.dp, end = 2.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = menuFor == app.pkg,
                            onDismissRequest = { menuFor = null }
                        ) {
                            DropdownMenuItem(
                                text = { Text("启动") },
                                onClick = { menuFor = null; onLaunch(app.pkg) }
                            )
                            DropdownMenuItem(
                                text = { Text("移除", color = com.locator.app.ui.theme.Danger) },
                                onClick = { menuFor = null; onUninstall(app.pkg) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Canvas),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Add, null, tint = InkTertiary, modifier = Modifier.size(30.dp))
        }
        Text(
            "还没有应用",
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            "从手机已安装的应用里选一个加进来。\n它在沙盒里运行，定位由你决定。",
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = InkTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(BrandBlue)
                .clickable(onClick = onAdd)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(
                "添加应用",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}
