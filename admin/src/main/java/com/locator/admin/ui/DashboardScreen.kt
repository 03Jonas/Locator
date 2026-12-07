package com.locator.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.data.Api
import com.locator.admin.data.Dashboard
import com.locator.admin.data.Plan
import com.locator.admin.data.TrendPoint
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import com.locator.admin.ui.theme.Warn

@Composable
fun DashboardScreen(refreshTick: Int, onOpenCode: (String) -> Unit) {
    var data by remember { mutableStateOf<Dashboard?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(refreshTick) {
        loading = data == null
        error = null
        runCatching { Api.dashboard() }
            .onSuccess { data = it; loading = false }
            .onFailure { error = it.message ?: "加载失败"; loading = false }
    }

    Box(Modifier.fillMaxSize()) {
        val d = data
        when {
            loading && d == null -> LoadingBox(Modifier.fillMaxSize(), 0)
            error != null && d == null -> Box(Modifier.padding(16.dp)) {
                ErrorBox(error!!) { loading = true }
            }

            d != null -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (d.usingDefaultPassword) {
                    item { DefaultPasswordBanner() }
                }
                item { OverviewGrid(d) }
                item { TodayRow(d) }
                item { TrendCard(d.trend) }
                item { PlanBreakdownCard(d.plans) }
                item { ExpiringCard(d, onOpenCode) }
            }
        }
    }
}

@Composable
private fun DefaultPasswordBanner() {
    Surface(shape = RoundedCornerShape(14.dp), color = DangerSoft) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Text("!", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Danger)
            Spacer(Modifier.size(8.dp))
            Text(
                "正在使用默认管理密码。任何人猜到它都能发卡，请尽快在服务端 .env 把 ADMIN_PASSWORD 改掉。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Danger
            )
        }
    }
}

@Composable
private fun OverviewGrid(d: Dashboard) {
    SectionCard(title = "卡密总览", subtitle = "共 ${d.totals.total} 张，已激活 ${d.totals.activated} 张") {
        Row(Modifier.fillMaxWidth()) {
            StatTile("未使用", "${d.totals.unused}", Modifier.weight(1f), hint = "可售", valueColor = BrandBlue)
            StatTile("使用中", "${d.totals.active}", Modifier.weight(1f), hint = "正常在用", valueColor = Success)
            StatTile("已用尽", "${d.totals.exhausted}", Modifier.weight(1f), hint = "次数耗尽", valueColor = Warn)
        }
        Spacer(Modifier.height(16.dp))
        HLine()
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            StatTile("剩余次数", "${d.totals.remainingTimes}", Modifier.weight(1f), hint = "全库可用")
            StatTile("已用次数", "${d.totals.usedTimes}", Modifier.weight(1f), hint = "累计消耗")
            StatTile("累计收入", fmtMoney(d.totals.revenue), Modifier.weight(1f), hint = "已激活卡密")
        }
    }
}

@Composable
private fun TodayRow(d: Dashboard) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("今日激活", fontSize = 11.5.sp, color = InkTertiary)
                Spacer(Modifier.height(5.dp))
                Text(
                    "${d.today.activate}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
                Spacer(Modifier.height(3.dp))
                Text("次", fontSize = 11.5.sp, color = InkTertiary)
            }
        }
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("今日消耗", fontSize = 11.5.sp, color = InkTertiary)
                Spacer(Modifier.height(5.dp))
                Text(
                    "${d.today.consume}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
                Spacer(Modifier.height(3.dp))
                Text("次定位", fontSize = 11.5.sp, color = InkTertiary)
            }
        }
    }
}

@Composable
private fun TrendCard(trend: List<TrendPoint>) {
    SectionCard(title = "近 7 天走势", subtitle = "蓝=激活 · 绿=消耗") {
        if (trend.isEmpty()) {
            EmptyState("还没有数据")
            return@SectionCard
        }
        val max = maxOf(1, trend.maxOf { maxOf(it.activate, it.consume) })
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            trend.forEach { p ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Bar(p.activate, max, BrandBlue)
                        Spacer(Modifier.size(3.dp))
                        Bar(p.consume, max, Success)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(p.date, fontSize = 10.sp, color = InkTertiary, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Bar(value: Int, max: Int, color: Color) {
    val ratio = if (max <= 0) 0f else (value.toFloat() / max).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .size(width = 9.dp, height = (6 + ratio * 66).dp)
            .background(color.copy(alpha = if (value == 0) 0.15f else 1f), RoundedCornerShape(3.dp))
    )
}

@Composable
private fun PlanBreakdownCard(plans: List<Plan>) {
    SectionCard(title = "套餐分布", subtitle = "按卡密数量排序") {
        if (plans.isEmpty()) {
            EmptyState("还没有套餐")
            return@SectionCard
        }
        plans.forEachIndexed { i, p ->
            val total = plans.sumOf { it.codes }.coerceAtLeast(1)
            val ratio = p.codes.toFloat() / total
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink)
                        if (!p.active) {
                            Spacer(Modifier.size(6.dp))
                            StatusChip("disabled", "已停用")
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .background(Color(0xFFF2F4F7), RoundedCornerShape(3.dp))
                    ) {
                        if (ratio > 0f) {
                            Box(
                                Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(BrandBlue, RoundedCornerShape(3.dp))
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "未使用 ${p.codes - p.activated} · 已激活 ${p.activated}",
                        fontSize = 11.sp,
                        color = InkTertiary
                    )
                }
                Spacer(Modifier.size(12.dp))
                Text(
                    "${p.codes}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkSecondary
                )
            }
            if (i != plans.lastIndex) {
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun ExpiringCard(d: Dashboard, onOpenCode: (String) -> Unit) {
    SectionCard(title = "7 天内到期", subtitle = "还剩次数但快过期的卡密") {
        if (d.expiring.isEmpty()) {
            EmptyState("近期没有到期的卡密", icon = Icons.Rounded.Inbox)
            return@SectionCard
        }
        d.expiring.forEachIndexed { i, e ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickableNoRipple { onOpenCode(e.code) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Inbox,
                    null,
                    tint = Warn,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        e.code,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Ink
                    )
                    Text(
                        "${e.planName} · 剩 ${e.remaining} 次",
                        fontSize = 11.5.sp,
                        color = InkTertiary
                    )
                }
                val left = daysLeft(e.expireAt) ?: 0
                Text(
                    if (left <= 0) "今天" else "$left 天",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Warn
                )
            }
        }
    }
}
