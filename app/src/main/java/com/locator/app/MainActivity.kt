package com.locator.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.core.geo.GeoPoint
import com.locator.app.core.sandbox.SandboxEngine
import com.locator.app.ui.license.ActivateScreen
import com.locator.app.ui.map.MapScreen
import com.locator.app.ui.onboarding.PermissionScreen
import com.locator.app.ui.place.PlacesScreen
import com.locator.app.ui.route.RouteEditScreen
import com.locator.app.ui.route.RoutesScreen
import com.locator.app.ui.sandbox.AppPickerScreen
import com.locator.app.ui.sandbox.SandboxAppsScreen
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.InkTertiary
import com.locator.app.ui.theme.LocatorTheme

/**
 * 一级导航两个 tab：应用（沙盒列表）/ 地图（选点与模拟）。
 *
 * 底部栏是悬浮胶囊，叠在内容之上，所以每个页面要自己让出 `BottomBarSpace`
 * 的底部空间，否则最后一项会被压住。
 *
 * 二级页仍用 sealed interface —— 路线编辑要带 routeId。
 */
private sealed interface Page {
    data object Permissions : Page
    data object Activate : Page
    data object Places : Page
    data object Routes : Page
    data object AppPicker : Page
    data class RouteEdit(val id: Long) : Page
}

/**
 * 一级导航两个 tab：应用（沙盒列表）/ 地图（选点与模拟）。
 */
private enum class Tab(val label: String, val icon: ImageVector) {
    Apps("应用", Icons.Rounded.Apps),
    Map("地图", Icons.Rounded.Map)
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("locator", MODE_PRIVATE)

        setContent {
            LocatorTheme {
                var onboarded by remember { mutableStateOf(prefs.getBoolean(KEY_ONBOARDED, false)) }
                var tab by remember { mutableStateOf(Tab.Apps) }
                var overlay by remember { mutableStateOf<Page?>(null) }
                // 装/卸应用后让列表与计数重新读取，不用重建 Activity
                var refreshKey by remember { mutableIntStateOf(0) }

                var pendingPoint by remember { mutableStateOf<GeoPoint?>(null) }
                var pendingLabel by remember { mutableStateOf<String?>(null) }

                BackHandler(enabled = overlay != null || tab != Tab.Apps) {
                    if (overlay != null) overlay = null else tab = Tab.Apps
                }

                Surface(modifier = Modifier.fillMaxSize(), color = Color.White) {
                    when {
                        !onboarded -> PermissionScreen(
                            onBack = { onboarded = true },
                            onAllDone = {
                                prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                                onboarded = true
                            }
                        )

                        overlay != null -> when (val page = overlay) {

                            Page.Permissions -> PermissionScreen(
                                onBack = { overlay = null },
                                onAllDone = {
                                    prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                                    overlay = null
                                }
                            )

                            Page.Activate -> ActivateScreen(
                                onActivated = { overlay = null },
                                onBack = { overlay = null }
                            )

                            Page.Places -> PlacesScreen(
                                onBack = { overlay = null },
                                onPick = { point, label ->
                                    pendingPoint = point
                                    pendingLabel = label
                                    overlay = null
                                    tab = Tab.Map
                                }
                            )

                            Page.Routes -> RoutesScreen(
                                onBack = { overlay = null },
                                onNew = { overlay = Page.RouteEdit(0L) },
                                onEdit = { overlay = Page.RouteEdit(it) }
                            )

                            Page.AppPicker -> AppPickerScreen(
                                onBack = { overlay = null },
                                onChanged = {
                                    refreshKey++
                                    overlay = null
                                    tab = Tab.Apps
                                }
                            )

                            is Page.RouteEdit -> RouteEditScreen(
                                routeId = page.id,
                                onBack = { overlay = Page.Routes },
                                onStarted = { overlay = null },
                                onNeedActivate = { overlay = Page.Activate }
                            )

                            null -> Unit
                        }

                        else -> Box(modifier = Modifier.fillMaxSize()) {
                            when (tab) {
                                Tab.Apps -> SandboxAppsScreen(
                                    refreshKey = refreshKey,
                                    onAdd = { overlay = Page.AppPicker },
                                    onOpenTarget = { tab = Tab.Map },
                                    onLaunch = { pkg ->
                                        if (!SandboxEngine.launch(pkg)) refreshKey++
                                    },
                                    onUninstall = { pkg ->
                                        SandboxEngine.uninstall(pkg)
                                        refreshKey++
                                    }
                                )

                                Tab.Map -> MapScreen(
                                    onOpenPermissions = { overlay = Page.Permissions },
                                    onOpenActivation = { overlay = Page.Activate },
                                    onOpenPlaces = { overlay = Page.Places },
                                    onOpenRoutes = { overlay = Page.Routes },
                                    pendingPoint = pendingPoint,
                                    pendingLabel = pendingLabel,
                                    onPendingConsumed = {
                                        pendingPoint = null
                                        pendingLabel = null
                                    }
                                )
                            }

                            FloatingBottomBar(
                                current = tab,
                                onSelect = { tab = it },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_ONBOARDED = "onboarded"
    }
}

/**
 * 悬浮胶囊导航。
 *
 * 不贴屏幕底边：两侧留 16dp、底部留 16dp，叠在内容之上。
 * 选中项用浅色块 + 主题色，未选中只有灰色图标与文字。
 */
@Composable
private fun FloatingBottomBar(
    current: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        // percent = 50 让圆角始终等于高度的一半，高度再变也是标准胶囊
        shape = RoundedCornerShape(percent = 50),
        color = Color.White,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Tab.entries.forEach { t ->
                val selected = t == current
                // 外层只负责均分点击区域，高亮块放在内层，宽度贴着图标与文字，
                // 均分整列上色会让两块看着像两条色带（两个 tab 时尤其明显）
                // 选中态只改图标与文字颜色，不加背景块，也不留点击水波纹
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(t) }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            t.icon,
                            contentDescription = t.label,
                            tint = if (selected) BrandBlue else InkTertiary,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            t.label,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) BrandBlue else InkTertiary,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
