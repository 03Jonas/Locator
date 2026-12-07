package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.data.Api
import com.locator.admin.data.Plan
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 套餐新增/编辑页（二级页面）。
 *
 * 不做成底部弹层：套餐有 6 个字段，弹层里键盘一弹就把字段和保存按钮挤到看不见，
 * 手机上得反复往上拖。独立页面有固定顶栏返回 + 固定底部保存，滚动与键盘互不干扰。
 *
 * @param plan 传 null 表示新增
 */
@Composable
fun PlanEditPage(
    plan: Plan?,
    onSaved: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val isNew = plan == null

    var name by remember { mutableStateOf(plan?.name.orEmpty()) }
    var price by remember { mutableStateOf(plan?.price?.let { trimMoney(it) } ?: "") }
    var total by remember { mutableStateOf(plan?.total?.toString() ?: "") }
    var days by remember { mutableStateOf(plan?.days?.toString() ?: "") }
    var tagline by remember { mutableStateOf(plan?.tagline.orEmpty()) }
    var highlight by remember { mutableStateOf(plan?.highlight ?: false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    // 报错在表单末尾，字段多时可能滚出屏幕，直接带用户看一眼
    LaunchedEffect(error) {
        if (error != null) scroll.animateScrollTo(scroll.maxValue)
    }

    // 实时算单次成本，定价时心里有个数
    val unitHint = run {
        val p = price.toDoubleOrNull()
        val t = total.toIntOrNull()
        if (p != null && t != null && t > 0) "单次约 ¥%.3f".format(p / t) else ""
    }

    fun save() {
        if (busy) return
        val p = price.toDoubleOrNull()
        val t = total.toIntOrNull()
        val d = days.toIntOrNull()
        error = when {
            name.isBlank() -> "套餐名称不能为空"
            p == null || p < 0 -> "价格填错了"
            t == null || t < 1 -> "次数要大于 0"
            d == null || d < 1 -> "有效天数要大于 0"
            else -> null
        }
        if (error != null) return

        busy = true
        scope.launch {
            val body = buildJsonObject {
                put("name", name.trim())
                put("price", p!!)
                put("total", t!!)
                put("days", d!!)
                put("tagline", tagline.trim())
                put("highlight", highlight)
            }
            runCatching {
                if (isNew) Api.createPlan(body) else Api.updatePlan(plan!!.id, body)
            }.onSuccess {
                onSaved(if (isNew) "套餐已创建" else "已保存")
            }.onFailure { error = it.message ?: "保存失败" }
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp, bottom = 22.dp)
        ) {
            GroupLabel("基本参数")
            Spacer(Modifier.height(10.dp))

            AdminField(
                label = "套餐名称",
                value = name,
                onValueChange = { name = it.take(20) },
                placeholder = "例如 高频包"
            )
            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminField(
                    label = "价格（元）",
                    value = price,
                    onValueChange = { price = it.filter { c -> c.isDigit() || c == '.' }.take(6) },
                    numeric = true,
                    decimal = true,
                    placeholder = "15",
                    modifier = Modifier.weight(1f)
                )
                AdminField(
                    label = "次数",
                    value = total,
                    onValueChange = { total = it.filter { c -> c.isDigit() }.take(6) },
                    numeric = true,
                    placeholder = "80",
                    modifier = Modifier.weight(1f)
                )
                AdminField(
                    label = "有效天数",
                    value = days,
                    onValueChange = { days = it.filter { c -> c.isDigit() }.take(5) },
                    numeric = true,
                    placeholder = "30",
                    modifier = Modifier.weight(1f)
                )
            }

            if (unitHint.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(unitHint, fontSize = 11.5.sp, color = InkTertiary)
            }

            Spacer(Modifier.height(20.dp))
            GroupLabel("客户端展示")
            Spacer(Modifier.height(10.dp))

            AdminField(
                label = "一句话卖点",
                value = tagline,
                onValueChange = { tagline = it.take(24) },
                placeholder = "例如 重度使用最划算"
            )
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(12.dp))
                    .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                    .clickableNoRipple { highlight = !highlight }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("标记为推荐", fontSize = 14.sp, color = Ink)
                    Spacer(Modifier.height(2.dp))
                    Text("客户端会高亮这个套餐", fontSize = 11.5.sp, color = InkTertiary)
                }
                Surface(
                    modifier = Modifier.size(22.dp),
                    shape = RoundedCornerShape(7.dp),
                    color = if (highlight) BrandBlue else Color.White,
                    border = if (highlight) null else BorderStroke(1.dp, Hairline)
                ) {
                    if (highlight) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "✓",
                                fontSize = 13.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (!isNew) {
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF7F8FA), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text("套餐 ID：${plan!!.id}", fontSize = 11.5.sp, color = InkTertiary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "该套餐已生成 ${plan!!.codes} 张卡密。改动只影响之后生成的卡密，已售卡密按购买时的快照走。",
                        fontSize = 11.5.sp,
                        color = InkSecondary,
                        lineHeight = 17.sp
                    )
                }
            } else {
                Spacer(Modifier.height(16.dp))
                Text(
                    "套餐参数会快照到新生成的卡密里，之后改价不影响已售卡密。",
                    fontSize = 11.5.sp,
                    color = InkTertiary,
                    lineHeight = 17.sp
                )
            }

            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, fontSize = 12.5.sp, color = Danger)
            }
        }

        // 固定底部操作区：不随内容滚动，键盘弹起时被顶到键盘上方
        Column(Modifier.background(Color.White)) {
            HLine()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(50.dp)
                    .clickableNoRipple { save() },
                shape = RoundedCornerShape(14.dp),
                color = if (busy) BrandBlue.copy(alpha = 0.7f) else BrandBlue
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            busy -> "保存中…"
                            isNew -> "创建套餐"
                            else -> "保存修改"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = InkSecondary
    )
}

/** 15.0 → "15"，9.90 → "9.9"，避免编辑时输入框里出现多余的 0 */
private fun trimMoney(v: Double): String {
    val rounded = Math.round(v * 100) / 100.0
    return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString()
    else rounded.toString()
}
