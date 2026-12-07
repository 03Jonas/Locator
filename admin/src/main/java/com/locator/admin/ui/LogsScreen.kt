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
import androidx.compose.material.icons.rounded.History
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
import com.locator.admin.data.AuditItem
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import com.locator.admin.ui.theme.SuccessSoft
import com.locator.admin.ui.theme.Warn
import com.locator.admin.ui.theme.WarnSoft

@Composable
fun LogsScreen(refreshTick: Int) {
    var items by remember { mutableStateOf<List<AuditItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(refreshTick, reload) {
        error = null
        runCatching { Api.audit(120) }
            .onSuccess { items = it }
            .onFailure { error = it.message ?: "加载失败" }
    }

    Box(Modifier.fillMaxSize()) {
        val list = items
        when {
            error != null && list == null -> Box(Modifier.padding(16.dp)) { ErrorBox(error!!) { reload++ } }
            list == null -> LoadingBox(Modifier.fillMaxSize(), 0)
            list.isEmpty() -> Box(Modifier.fillMaxSize()) {
                EmptyState("还没有操作记录", hint = "发卡、改套餐、删卡密都会记在这里", icon = Icons.Rounded.History)
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "最近 ${list.size} 条后台操作，来自所有登录过的设备。",
                        fontSize = 11.5.sp,
                        color = InkTertiary
                    )
                }
                items(list) { item ->
                    LogRow(item)
                }
            }
        }
    }
}

@Composable
private fun LogRow(item: AuditItem) {
    val tone = toneOf(item.action)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Row(
            modifier = Modifier.padding(13.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(tone.second, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    item.action.take(1),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = tone.first
                )
            }
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.action,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Ink
                    )
                    Spacer(Modifier.weight(1f))
                    Text(fmtDateTime(item.t), fontSize = 11.sp, color = InkTertiary)
                }
                if (item.detail.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        item.detail,
                        fontSize = 12.sp,
                        color = InkSecondary,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(
                        item.target.takeIf { it.isNotBlank() && it != item.detail },
                        item.ip.takeIf { it.isNotBlank() }?.let { "IP $it" }
                    ).joinToString(" · "),
                    fontSize = 10.5.sp,
                    color = InkTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

/** 按动作类型上色，让「删除/禁用」这类危险操作在时间线里一眼能挑出来 */
private fun toneOf(action: String): Pair<Color, Color> = when {
    action.contains("删除") || action.contains("禁用") -> Danger to DangerSoft
    action.contains("生成") || action.contains("创建") -> BrandBlue to BrandBlueSoft
    action.contains("修改") || action.contains("调整") || action.contains("解绑") -> Warn to WarnSoft
    else -> Success to SuccessSoft
}
