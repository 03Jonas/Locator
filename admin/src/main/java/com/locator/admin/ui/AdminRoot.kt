package com.locator.admin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.locator.admin.data.Api
import com.locator.admin.data.Plan
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Canvas
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary

private enum class Tab(
    val label: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    Dashboard("概览", "概览", "卡密与授权状态一览", Icons.Rounded.SpaceDashboard),
    Codes("卡密", "卡密管理", "生成、筛选、解绑与删除", Icons.Rounded.Key),
    Plans("套餐", "套餐配置", "价格、次数与有效期", Icons.Rounded.Category),
    Logs("日志", "操作日志", "后台每一步都留痕", Icons.Rounded.History)
}

@Composable
fun AdminRoot(onLoggedOut: () -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.Dashboard) }
    var refreshTick by remember { mutableStateOf(0) }
    var focusCode by remember { mutableStateOf<String?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }

    // 套餐编辑是二级页面：独立顶栏与返回，不叠在列表上
    var planEditing by remember { mutableStateOf<Plan?>(null) }
    var planCreating by remember { mutableStateOf(false) }
    val inPlanEditor = planCreating || planEditing != null

    fun closePlanEditor() {
        planCreating = false
        planEditing = null
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    // token 有 12 小时有效期，冷启动先验一次，过期就回登录页而不是满屏报错
    LaunchedEffect(Unit) {
        if (Api.hasToken() && !Api.verifyToken()) {
            Api.logout()
            onLoggedOut()
        }
    }

    // 返回键：二级页先退回列表，其次从其它 tab 回概览
    BackHandler(enabled = inPlanEditor || tab != Tab.Dashboard) {
        if (inPlanEditor) closePlanEditor() else tab = Tab.Dashboard
    }

    Scaffold(
        containerColor = Canvas,
        topBar = {
            if (inPlanEditor) {
                SubTopBar(
                    title = if (planCreating) "新增套餐" else "编辑套餐",
                    subtitle = if (planCreating) "参数会快照到新生成的卡密" else "改动只影响之后生成的卡密",
                    onBack = { closePlanEditor() }
                )
            } else {
                TopBar(
                    title = tab.title,
                    subtitle = tab.subtitle,
                    onRefresh = { refreshTick++ },
                    onLogout = { confirmLogout = true }
                )
            }
        },
        bottomBar = {
            // 二级页面不显示底部导航，避免误以为还能切 tab
            if (!inPlanEditor) {
                NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(t.label, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = BrandBlue,
                                selectedTextColor = BrandBlue,
                                indicatorColor = BrandBlueSoft,
                                unselectedIconColor = InkTertiary,
                                unselectedTextColor = InkTertiary
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (inPlanEditor) {
                PlanEditPage(plan = planEditing) { msg ->
                    toast(msg)
                    closePlanEditor()
                    tab = Tab.Plans
                    refreshTick++
                }
            } else when (tab) {
                Tab.Dashboard -> DashboardScreen(
                    refreshTick = refreshTick,
                    onOpenCode = { code ->
                        focusCode = code
                        tab = Tab.Codes
                    }
                )

                Tab.Codes -> CodesScreen(
                    refreshTick = refreshTick,
                    focusCode = focusCode,
                    onFocusHandled = { focusCode = null },
                    onToast = ::toast
                )

                Tab.Plans -> PlansScreen(
                    refreshTick = refreshTick,
                    onToast = ::toast,
                    onEdit = { p ->
                        planEditing = p
                        planCreating = p == null
                    }
                )
                Tab.Logs -> LogsScreen(refreshTick = refreshTick)
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = Color.White,
            title = { Text("退出登录？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "退出后需要重新输入管理密码。下次进入还要再输一次服务器地址吗？不用，地址会保留。",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    Api.logout()
                    onLoggedOut()
                }) { Text("退出", color = Danger, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }
}

/** 二级页顶栏：左侧返回 + 标题，没有刷新/退出，避免和表单里的「保存」抢注意力 */
@Composable
private fun SubTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopIcon(Icons.AutoMirrored.Rounded.ArrowBack, onBack)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    letterSpacing = (-0.2).sp
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, color = InkTertiary)
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline)
    )
}

@Composable
private fun TopBar(
    title: String,
    subtitle: String,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .statusBarsPadding()
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    letterSpacing = (-0.3).sp
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, color = InkTertiary)
            }
            TopIcon(Icons.Rounded.Refresh, onRefresh)
            Spacer(Modifier.size(4.dp))
            TopIcon(Icons.AutoMirrored.Rounded.Logout, onLogout)
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline)
    )
}

@Composable
private fun TopIcon(icon: ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .background(Canvas, androidx.compose.foundation.shape.RoundedCornerShape(11.dp))
            .clickableNoRipple(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = InkSecondary, modifier = Modifier.size(18.dp))
    }
}
