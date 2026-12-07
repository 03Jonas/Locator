package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.data.Api
import com.locator.admin.data.CodeItem
import com.locator.admin.data.CodePage
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import com.locator.admin.ui.theme.Warn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val STATUS_FILTERS = listOf(
    "" to "全部",
    "unused" to "未使用",
    "active" to "使用中",
    "exhausted" to "已用尽",
    "expired" to "已过期",
    "disabled" to "已禁用"
)

@Composable
fun CodesScreen(
    refreshTick: Int,
    focusCode: String?,
    onFocusHandled: () -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<CodePage?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    var q by remember { mutableStateOf("") }
    var qDebounced by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(1) }
    var reload by remember { mutableStateOf(0) }

    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var detailCode by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    // 关键词防抖：每敲一个字都打接口，手机上很容易把并发打满
    LaunchedEffect(q) {
        delay(350)
        if (q != qDebounced) {
            qDebounced = q
            page = 1
        }
    }

    // 从概览「即将到期」跳过来的卡密，直接展开详情
    LaunchedEffect(focusCode) {
        if (!focusCode.isNullOrBlank()) {
            detailCode = focusCode
            onFocusHandled()
        }
    }

    LaunchedEffect(refreshTick, qDebounced, status, page, reload) {
        loading = true
        error = null
        runCatching { Api.codes(q = qDebounced, status = status, page = page, size = 20) }
            .onSuccess { data = it; loading = false }
            .onFailure { error = it.message ?: "加载失败"; loading = false }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ---- 搜索与筛选
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                SearchBar(
                    value = q,
                    onValueChange = { q = it },
                    onClear = { q = "" }
                )
                Spacer(Modifier.height(10.dp))
                FilterRow(
                    current = status,
                    selectMode = selectMode,
                    onSelect = {
                        status = it
                        page = 1
                    },
                    onToggleSelect = {
                        selectMode = !selectMode
                        selected = emptySet()
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            // ---- 列表
            val d = data
            when {
                error != null && d == null -> Box(Modifier.padding(16.dp)) { ErrorBox(error!!) { reload++ } }
                d == null -> LoadingBox(Modifier.fillMaxSize(), 0)
                d.items.isEmpty() -> Box(Modifier.fillMaxSize()) {
                    EmptyState(
                        if (qDebounced.isBlank() && status.isBlank()) "还没有卡密" else "没有符合条件的卡密",
                        hint = if (qDebounced.isBlank() && status.isBlank()) "点右下角生成一批" else "换个关键词或状态试试",
                        action = if (qDebounced.isBlank() && status.isBlank()) {
                            {
                                SmallButton("生成卡密") { showCreate = true }
                            }
                        } else null
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(d.items) { item ->
                        CodeRow(
                            item = item,
                            selecting = selectMode,
                            checked = selected.contains(item.code),
                            onClick = {
                                if (selectMode) {
                                    selected = if (selected.contains(item.code)) selected - item.code
                                    else selected + item.code
                                } else {
                                    detailCode = item.code
                                }
                            }
                        )
                    }
                    item {
                        Spacer(Modifier.height(4.dp))
                        Pager(
                            data = d,
                            onPrev = { if (page > 1) page -= 1 },
                            onNext = { if (page < d.pages) page += 1 }
                        )
                    }
                }
            }
        }

        // ---- 批量操作条
        if (selectMode) {
            BulkBar(
                count = selected.size,
                modifier = Modifier.align(Alignment.BottomCenter).imePadding(),
                onCancel = {
                    selectMode = false
                    selected = emptySet()
                },
                onDelete = {
                    if (selected.isEmpty()) {
                        onToast("先勾选卡密")
                    } else {
                        scope.launch {
                            runCatching { Api.deleteCodes(selected.toList()) }
                                .onSuccess {
                                    onToast("已删除 $it 张")
                                    selectMode = false
                                    selected = emptySet()
                                    reload++
                                }
                                .onFailure { onToast(it.message ?: "删除失败") }
                        }
                    }
                }
            )
        } else {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp),
                containerColor = BrandBlue,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp),
                icon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(19.dp)) },
                text = { Text("生成卡密", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold) }
            )
        }
    }

    // ---- 详情弹层
    val code = detailCode
    if (code != null) {
        CodeDetailSheet(
            code = code,
            onDismiss = { detailCode = null },
            onChanged = { reload++ },
            onToast = onToast
        )
    }

    // ---- 生成弹层
    if (showCreate) {
        CreateCodesSheet(
            onDismiss = { showCreate = false },
            // 只刷新列表，不关弹层：生成后要停下来给用户看「已生成 N 张 + 卡密清单」
            onCreated = { reload++ },
            onToast = onToast
        )
    }
}

@Composable
private fun SearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .background(Color.White, RoundedCornerShape(12.dp))
                .androidxBorder()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Search,
                null,
                tint = InkTertiary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.size(8.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = Ink),
                cursorBrush = SolidColor(BrandBlue),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text("搜卡密 / 设备号 / 备注", fontSize = 14.sp, color = InkTertiary)
                        }
                        inner()
                    }
                }
            )
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    null,
                    tint = InkTertiary,
                    modifier = Modifier
                        .size(17.dp)
                        .clickableNoRipple(onClear)
                )
            }
        }
    }
}

/** 统一的 1px 发丝边框，省得每处重复写圆角 */
private fun Modifier.androidxBorder(): Modifier =
    this.border(1.dp, Hairline, RoundedCornerShape(12.dp))

@Composable
private fun FilterRow(
    current: String,
    selectMode: Boolean,
    onSelect: (String) -> Unit,
    onToggleSelect: () -> Unit
) {
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(STATUS_FILTERS) { (key, label) ->
            val active = key == current
            Box(
                modifier = Modifier
                    .background(
                        if (active) Ink else Color.White,
                        RoundedCornerShape(9.dp)
                    )
                    .androidxBorder()
                    .clickableNoRipple { onSelect(key) }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    label,
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) Color.White else InkSecondary
                )
            }
        }
        item {
            Box(
                modifier = Modifier
                    .background(
                        if (selectMode) BrandBlueSoft else Color.White,
                        RoundedCornerShape(9.dp)
                    )
                    .androidxBorder()
                    .clickableNoRipple(onToggleSelect)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    if (selectMode) "完成" else "批量",
                    fontSize = 12.5.sp,
                    color = if (selectMode) BrandBlue else InkSecondary,
                    fontWeight = if (selectMode) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun CodeRow(
    item: CodeItem,
    selecting: Boolean,
    checked: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickableNoRipple(onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, if (checked) BrandBlue.copy(alpha = 0.55f) else Hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(
                            if (checked) BrandBlue else Color.White,
                            CircleShape
                        )
                        .androidxBorder20(),
                    contentAlignment = Alignment.Center
                ) {
                    if (checked) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.size(12.dp))
            }

            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.code,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        letterSpacing = 0.2.sp
                    )
                    Spacer(Modifier.size(8.dp))
                    StatusChip(item.status)
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${item.planName} · 剩 ${item.remaining}/${item.total} 次",
                        fontSize = 12.sp,
                        color = InkSecondary
                    )
                    if (item.expireAt != null) {
                        Text(" · ", fontSize = 12.sp, color = InkTertiary)
                        val left = daysLeft(item.expireAt)
                        Text(
                            if (left == null) "" else if (left <= 0) "今天到期" else "$left 天后到期",
                            fontSize = 12.sp,
                            color = when {
                                left == null -> InkTertiary
                                left <= 3 -> Danger
                                left <= 7 -> Warn
                                else -> InkTertiary
                            }
                        )
                    }
                }
                if (!item.note.isBlank() || item.deviceId != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        listOfNotNull(
                            item.note.takeIf { it.isNotBlank() },
                            item.deviceId?.let { "设备 ${maskDevice(it)}" }
                        ).joinToString(" · "),
                        fontSize = 11.sp,
                        color = InkTertiary,
                        maxLines = 1
                    )
                }
            }

            Text(
                "›",
                fontSize = 18.sp,
                color = InkTertiary
            )
        }
    }
}

private fun Modifier.androidxBorder20(): Modifier =
    this.border(1.dp, Hairline, CircleShape)

@Composable
private fun Pager(data: CodePage, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            "共 ${data.total} 条 · ${data.page}/${data.pages} 页",
            fontSize = 12.sp,
            color = InkTertiary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PagerButton("上一页", enabled = data.page > 1, onClick = onPrev)
            PagerButton("下一页", enabled = data.page < data.pages, onClick = onNext)
        }
    }
}

@Composable
private fun PagerButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                if (enabled) Color.White else Color(0xFFF4F5F7),
                RoundedCornerShape(9.dp)
            )
            .androidxBorder()
            .clickableNoRipple { if (enabled) onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = if (enabled) InkSecondary else InkTertiary
        )
    }
}

@Composable
private fun BulkBar(
    count: Int,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        shape = RoundedCornerShape(16.dp),
        color = Ink,
        shadowElevation = 12.dp
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "已选 $count 张",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "取消",
                    fontSize = 12.5.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.clickableNoRipple(onCancel)
                )
            }
            Spacer(Modifier.height(12.dp))
            BulkAction("删除", Color(0xFF7A271A), Color(0xFFFDA29B), Modifier.fillMaxWidth(), onDelete)
        }
    }
}

@Composable
private fun BulkAction(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .background(bg, RoundedCornerShape(10.dp))
            .clickableNoRipple(onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(BrandBlue, RoundedCornerShape(10.dp))
            .clickableNoRipple(onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}
