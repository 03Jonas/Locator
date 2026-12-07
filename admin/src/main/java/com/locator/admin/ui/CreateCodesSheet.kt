package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.data.Api
import com.locator.admin.data.CreatedBatch
import com.locator.admin.data.Plan
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import kotlinx.coroutines.launch

private val QUICK_COUNTS = listOf(10, 50, 100, 500)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateCodesSheet(
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var plans by remember { mutableStateOf<List<Plan>?>(null) }
    var selectedId by remember { mutableStateOf("") }
    var countText by remember { mutableStateOf("10") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<CreatedBatch?>(null) }

    LaunchedEffect(Unit) {
        runCatching { Api.plans() }
            .onSuccess { list ->
                plans = list
                selectedId = list.firstOrNull { it.active }?.id.orEmpty()
            }
            .onFailure { error = it.message ?: "套餐加载失败" }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 打开即接近全屏：手机上详情/表单内容多，半屏要一直往上拖才看得到操作按钮
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp)
        ) {
            val done = result
            if (done != null) {
                CreatedResult(
                    batch = done,
                    onCopyAll = {
                        copyToClipboard(context, joinCodes(done.codes), onToast)
                    },
                    onFinish = onDismiss
                )
            } else {
                Text("生成卡密", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text("生成的卡密会立刻记入库存，未使用前不扣次数", fontSize = 12.sp, color = InkTertiary)
                Spacer(Modifier.height(18.dp))

                Text("选择套餐", fontSize = 12.sp, color = InkSecondary)
                Spacer(Modifier.height(8.dp))

                val list = plans
                when {
                    list == null && error == null -> LoadingBox(height = 120)
                    list == null -> Text(error!!, fontSize = 13.sp, color = Danger)
                    list.isEmpty() -> Text("还没有可用套餐，请先到「套餐」里新增", fontSize = 13.sp, color = Danger)
                    else -> list.forEach { p ->
                        PlanOption(
                            plan = p,
                            selected = p.id == selectedId,
                            onClick = { if (p.active) selectedId = p.id }
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }

                Spacer(Modifier.height(12.dp))

                AdminField(
                    label = "生成数量（1–2000）",
                    value = countText,
                    onValueChange = { countText = it.filter { c -> c.isDigit() }.take(4) },
                    numeric = true,
                    placeholder = "10"
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QUICK_COUNTS.forEach { n ->
                        QuickCountChip("$n 张") { countText = n.toString() }
                    }
                }

                Spacer(Modifier.height(16.dp))

                AdminField(
                    label = "备注（可选）",
                    value = note,
                    onValueChange = { note = it.take(200) },
                    placeholder = "例如 淘宝 12 月批次"
                )

                if (error != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(error!!, fontSize = 12.5.sp, color = Danger)
                }

                Spacer(Modifier.height(20.dp))

                val enabled = !busy && selectedId.isNotBlank()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clickableNoRipple {
                            if (!enabled) return@clickableNoRipple
                            val n = countText.toIntOrNull()
                            if (n == null || n < 1) {
                                error = "数量要填一个大于 0 的整数"
                                return@clickableNoRipple
                            }
                            busy = true
                            error = null
                            scope.launch {
                                runCatching { Api.createCodes(selectedId, n, note) }
                                    .onSuccess {
                                        result = it
                                        onCreated()
                                    }
                                    .onFailure { error = it.message ?: "生成失败" }
                                busy = false
                            }
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = if (enabled) BrandBlue else BrandBlue.copy(alpha = 0.4f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            if (busy) "生成中…" else "生成",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanOption(plan: Plan, selected: Boolean, onClick: () -> Unit) {
    val disabled = !plan.active
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickableNoRipple(onClick),
        shape = RoundedCornerShape(13.dp),
        color = when {
            disabled -> Color(0xFFF7F8FA)
            selected -> BrandBlueSoft
            else -> Color.White
        },
        border = BorderStroke(
            1.dp,
            when {
                disabled -> Hairline
                selected -> BrandBlue.copy(alpha = 0.5f)
                else -> Hairline
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        plan.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (disabled) InkTertiary else Ink
                    )
                    Spacer(Modifier.size(8.dp))
                    if (disabled) {
                        StatusChip("disabled", "已停用")
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    "${fmtMoney(plan.price)} · ${plan.total} 次 · ${plan.days} 天",
                    fontSize = 12.sp,
                    color = if (disabled) InkTertiary else InkSecondary
                )
            }
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun QuickCountChip(text: String, onClick: () -> Unit) {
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

@Composable
private fun CreatedResult(
    batch: CreatedBatch,
    onCopyAll: () -> Unit,
    onFinish: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(BrandBlueSoft, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Check, null, tint = BrandBlue, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.size(10.dp))
        Column {
            Text("已生成 ${batch.created} 张", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Text(
                "${batch.planName} · 批次 ${batch.batchId}",
                fontSize = 11.5.sp,
                color = InkTertiary
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp),
        shape = RoundedCornerShape(13.dp),
        color = Color(0xFFF7F8FA)
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(13.dp)
        ) {
            batch.codes.forEach { c ->
                Text(
                    c,
                    fontSize = 13.sp,
                    color = Ink,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
            }
        }
    }

    Spacer(Modifier.height(18.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clickableNoRipple(onCopyAll),
            shape = RoundedCornerShape(12.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Hairline)
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ContentCopy, null, tint = Ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("复制全部", fontSize = 13.5.sp, color = Ink)
            }
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clickableNoRipple(onFinish),
            shape = RoundedCornerShape(12.dp),
            color = BrandBlue
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("完成", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}
