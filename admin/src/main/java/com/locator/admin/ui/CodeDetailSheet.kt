package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.locator.admin.data.CodeItem
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import kotlinx.coroutines.launch

/**
 * 卡密详情：只读 + 删除。
 *
 * 卡密一旦生成就是交易凭证，次数 / 到期 / 备注 / 设备都不允许事后修改，
 * 免得后台一改次数，用户端的账就对不上。需要调整只能删掉重新发。
 *
 * 服务端没有「单条详情」接口，这里用 /codes?q= 精确搜一次拿回记录，
 * 顺带保证看到的是服务端最新状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeDetailSheet(
    code: String,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var item by remember { mutableStateOf<CodeItem?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }

    LaunchedEffect(code, reload) {
        runCatching { Api.codes(q = code, size = 20) }
            .onSuccess { page ->
                item = page.items.firstOrNull { it.code == code } ?: page.items.firstOrNull()
                if (item == null) error = "这张卡密已不存在（可能已被删除）"
            }
            .onFailure { error = it.message ?: "加载失败" }
    }

    fun remove() {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { Api.deleteCode(code) }
                .onSuccess {
                    onToast("已删除")
                    onChanged()
                    onDismiss()
                }
                .onFailure { onToast(it.message ?: "删除失败") }
            busy = false
        }
    }

    fun unbind() {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { Api.unbindCode(code) }
                .onSuccess {
                    onToast("已解绑，用户可在新设备重新激活")
                    reload++
                    onChanged()
                }
                .onFailure { onToast(it.message ?: "解绑失败") }
            busy = false
        }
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
            val it0 = item
            when {
                error != null && it0 == null -> EmptyState(error!!)
                it0 == null -> LoadingBox(height = 180)
                else -> DetailBody(
                    item = it0,
                    busy = busy,
                    onCopy = { copyToClipboard(context, it0.code, onToast) },
                    onUnbind = { confirmUnbind = true },
                    onDelete = { confirmDelete = true }
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Color.White,
            title = { Text("删除这张卡密？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "删除后不可恢复，用户端会立即失效。卡密生成后不支持改次数、改到期或禁用，只是换机的话用「解绑设备」就够了。",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    remove()
                }) { Text("删除", color = Danger, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }

    if (confirmUnbind) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            containerColor = Color.White,
            title = { Text("解绑这台设备？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "解绑后这张卡密与当前设备断开，用户可在新设备重新激活；换绑次数会清零，使用次数和到期时间不受影响。",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnbind = false
                    unbind()
                }) { Text("解绑", color = BrandBlue, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnbind = false }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }
}

@Composable
private fun DetailBody(
    item: CodeItem,
    busy: Boolean,
    onCopy: () -> Unit,
    onUnbind: () -> Unit,
    onDelete: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "卡密详情",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink
        )
        Spacer(Modifier.weight(1f))
        StatusChip(item.status)
    }

    Spacer(Modifier.height(14.dp))

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = BrandBlueSoft
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                item.code,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                letterSpacing = 0.6.sp,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Rounded.ContentCopy,
                null,
                tint = BrandBlue,
                modifier = Modifier
                    .size(19.dp)
                    .clickableNoRipple(onCopy)
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    InfoRow("套餐", "${item.planName}")
    InfoRow("次数", "剩 ${item.remaining} / 共 ${item.total}（已用 ${item.used}）")
    InfoRow("到期", if (item.expireAt == null) "永久有效" else fmtDateTime(item.expireAt))
    InfoRow("绑定设备", if (item.deviceId == null) "未绑定" else maskDevice(item.deviceId))
    InfoRow("生成时间", fmtDateTime(item.createdAt))
    InfoRow("激活时间", if (item.activatedAt == null) "未激活" else fmtDateTime(item.activatedAt))
    if (item.note.isNotBlank()) InfoRow("备注", item.note)
    if (!item.batchId.isNullOrBlank()) InfoRow("批次", item.batchId!!)

    Spacer(Modifier.height(18.dp))

    ActionButton(
        text = if (item.deviceId == null) "解绑设备（未绑定）" else "解绑设备",
        icon = Icons.Rounded.LinkOff,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy && item.deviceId != null,
        onClick = onUnbind
    )

    Spacer(Modifier.height(10.dp))

    ActionButton(
        text = "删除卡密",
        icon = Icons.Rounded.DeleteOutline,
        danger = true,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        onClick = onDelete
    )

    Spacer(Modifier.height(10.dp))

    Text(
        "卡密生成后不支持改次数、到期、备注或禁用，发错了就删掉重新生成。用户换机用「解绑设备」，解绑不动次数和到期。",
        fontSize = 11.5.sp,
        color = InkTertiary,
        lineHeight = 17.sp
    )

    if (busy) {
        Spacer(Modifier.height(12.dp))
        Text("处理中…", fontSize = 12.sp, color = InkTertiary)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, fontSize = 12.5.sp, color = InkTertiary, modifier = Modifier.size(width = 76.dp, height = 18.dp))
        Text(value, fontSize = 13.sp, color = Ink, modifier = Modifier.weight(1f), lineHeight = 19.sp)
    }
}

@Composable
private fun ActionButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = when {
        primary -> BrandBlue
        danger -> DangerSoft
        else -> Color.White
    }
    val fg = when {
        !enabled -> InkTertiary
        primary -> Color.White
        danger -> Danger
        else -> Ink
    }
    Surface(
        modifier = modifier.clickableNoRipple { if (enabled) onClick() },
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = if (primary) null else BorderStroke(1.dp, if (danger) DangerSoft else com.locator.admin.ui.theme.Hairline)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
            }
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
        }
    }
}
