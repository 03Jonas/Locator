package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import kotlinx.serialization.json.put
import kotlinx.coroutines.launch

@Composable
fun PlansScreen(
    refreshTick: Int,
    onToast: (String) -> Unit,
    onEdit: (Plan?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var plans by remember { mutableStateOf<List<Plan>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Plan?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(refreshTick, reload) {
        error = null
        runCatching { Api.plans() }
            .onSuccess { plans = it }
            .onFailure { error = it.message ?: "加载失败" }
    }

    fun reorder(list: List<Plan>, from: Int, to: Int) {
        if (to < 0 || to > list.lastIndex || busy) return
        val ids = list.map { it.id }.toMutableList()
        val moved = ids.removeAt(from)
        ids.add(to, moved)
        busy = true
        scope.launch {
            runCatching { Api.reorderPlans(ids) }
                .onSuccess { reload++ }
                .onFailure { onToast(it.message ?: "排序失败") }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        val list = plans
        when {
            error != null && list == null -> Box(Modifier.padding(16.dp)) { ErrorBox(error!!) { reload++ } }
            list == null -> LoadingBox(Modifier.fillMaxSize(), 0)
            list.isEmpty() -> Box(Modifier.fillMaxSize()) {
                EmptyState("还没有套餐", hint = "点右下角新增一个")
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "改套餐只影响「以后生成的卡密」，已售卡密按购买时的快照走，不会被改价影响。",
                        fontSize = 11.5.sp,
                        color = InkTertiary,
                        lineHeight = 17.sp
                    )
                }
                items(list.size) { i ->
                    val p = list[i]
                    PlanCard(
                        plan = p,
                        isFirst = i == 0,
                        isLast = i == list.lastIndex,
                        busy = busy,
                        onEdit = { onEdit(p) },
                        onMoveUp = { reorder(list, i, i - 1) },
                        onMoveDown = { reorder(list, i, i + 1) },
                        onToggle = {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        Api.updatePlan(p.id, kotlinx.serialization.json.buildJsonObject {
                                            put("active", !p.active)
                                        })
                                    }.onSuccess {
                                        onToast(if (p.active) "已停用" else "已启用")
                                        reload++
                                    }.onFailure { onToast(it.message ?: "操作失败") }
                                    busy = false
                                }
                            }
                        },
                        onDelete = { deleting = p }
                    )
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { onEdit(null) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp),
            containerColor = BrandBlue,
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            icon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(19.dp)) },
            text = { Text("新增套餐", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold) }
        )
    }

    val del = deleting
    if (del != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Color.White,
            title = { Text("删除套餐「${del.name}」？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    if (del.codes > 0) "该套餐下还有 ${del.codes} 张卡密，服务端会拒绝删除。建议改为「停用」，已有卡密仍能正常使用。"
                    else "删除后不可恢复，且不再出现在客户端套餐列表里。",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { Api.deletePlan(del.id) }
                            .onSuccess { onToast("已删除"); reload++ }
                            .onFailure { onToast(it.message ?: "删除失败") }
                    }
                }) { Text("删除", color = Danger, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消", color = InkSecondary, fontSize = 14.sp) }
            }
        )
    }
}

@Composable
private fun PlanCard(
    plan: Plan,
    isFirst: Boolean,
    isLast: Boolean,
    busy: Boolean,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (plan.active) Color.White else Color(0xFFFAFBFC),
        border = BorderStroke(1.dp, Hairline)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    plan.name,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (plan.active) Ink else InkSecondary
                )
                Spacer(Modifier.size(8.dp))
                if (plan.highlight) StatusChip("unused", "推荐")
                if (!plan.active) {
                    Spacer(Modifier.size(6.dp))
                    StatusChip("disabled", "已停用")
                }
                Spacer(Modifier.weight(1f))
                Text(
                    fmtMoney(plan.price),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (plan.active) Ink else InkSecondary
                )
            }

            if (plan.tagline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(plan.tagline, fontSize = 12.sp, color = InkTertiary)
            }

            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth()) {
                MiniStat("次数", "${plan.total}", Modifier.weight(1f))
                MiniStat("有效期", "${plan.days} 天", Modifier.weight(1f))
                MiniStat("单次", plan.unitPriceText, Modifier.weight(1f))
                MiniStat("卡密", "${plan.codes}", Modifier.weight(1f))
            }

            Spacer(Modifier.height(14.dp))
            HLine()
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.Rounded.ArrowUpward, enabled = !isFirst && !busy, onClick = onMoveUp)
                Spacer(Modifier.size(6.dp))
                IconBtn(Icons.Rounded.ArrowDownward, enabled = !isLast && !busy, onClick = onMoveDown)
                Spacer(Modifier.weight(1f))
                SmallTextButton(if (plan.active) "停用" else "启用", onClick = onToggle)
                Spacer(Modifier.size(8.dp))
                SmallTextButton("编辑", onClick = onEdit)
                Spacer(Modifier.size(8.dp))
                IconBtn(Icons.Rounded.DeleteOutline, enabled = !busy, danger = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, fontSize = 10.5.sp, color = InkTertiary)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Ink)
    }
}

@Composable
private fun IconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(Color(0xFFF7F8FA), RoundedCornerShape(9.dp))
            .clickableNoRipple { if (enabled) onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            null,
            tint = when {
                !enabled -> InkTertiary.copy(alpha = 0.5f)
                danger -> Danger
                else -> InkSecondary
            },
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun SmallTextButton(text: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickableNoRipple(onClick),
        shape = RoundedCornerShape(9.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Text(
            text,
            fontSize = 12.5.sp,
            color = InkSecondary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
