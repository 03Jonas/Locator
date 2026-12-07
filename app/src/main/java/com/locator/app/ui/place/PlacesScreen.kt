package com.locator.app.ui.place

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.LocatorApp
import com.locator.app.core.geo.GeoPoint
import com.locator.app.data.db.FavoriteEntity
import com.locator.app.data.db.HistoryEntity
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Danger
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 我的地点：收藏与历史两个页签。
 *
 * 合成一页而不是两个入口，是因为它们回答的是同一个问题——「我刚才/常用的那个地方在哪」。
 * 区别只在写入方式：收藏要手动点星标，历史自动记。
 */
@Composable
fun PlacesScreen(
    onBack: () -> Unit,
    onPick: (GeoPoint, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as LocatorApp
    val scope = rememberCoroutineScope()

    val favoriteDao = remember { app.database.favoriteDao() }
    val historyDao = remember { app.database.historyDao() }
    val favorites by remember { favoriteDao.observeAll() }.collectAsState(emptyList())
    val history by remember { historyDao.observeRecent(200) }.collectAsState(emptyList())

    var tab by remember { mutableStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().background(Canvas).statusBarsPadding()) {

        // ---------- 顶栏 ----------
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
            }
            Spacer(Modifier.size(4.dp))
            Text("我的地点", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            if (tab == 1 && history.isNotEmpty()) {
                Text(
                    "清空",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    modifier = Modifier
                        .clickable { confirmClear = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // ---------- 分段 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .background(Color.White, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Segment("收藏 ${favorites.size}", tab == 0, Modifier.weight(1f)) { tab = 0 }
            Segment("历史 ${history.size}", tab == 1, Modifier.weight(1f)) { tab = 1 }
        }

        Spacer(Modifier.height(4.dp))

        if (tab == 0) {
            if (favorites.isEmpty()) {
                EmptyHint(
                    title = "还没有收藏",
                    subtitle = "在地图上选好位置后，点底部卡片右上角的星标"
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(favorites, key = { it.id }) { item ->
                        PlaceRow(
                            title = item.name.ifBlank { "未命名地点" },
                            subtitle = coordText(item.lat, item.lon),
                            trailing = timeText(item.createdAt),
                            leading = { FavIcon(Icons.Rounded.Star) },
                            onClick = { onPick(GeoPoint(item.lat, item.lon), item.name) },
                            onDelete = { scope.launch { favoriteDao.deleteById(item.id) } }
                        )
                    }
                }
            }
        } else {
            if (history.isEmpty()) {
                EmptyHint(
                    title = "还没有历史记录",
                    subtitle = "在地图上选过的位置会自动记在这里，最多保留 200 条"
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history, key = { it.id }) { item ->
                        PlaceRow(
                            title = item.name.ifBlank { "未命名地点" },
                            subtitle = "${kindText(item.kind)} · ${coordText(item.lat, item.lon)}",
                            trailing = timeText(item.createdAt),
                            leading = { FavIcon(Icons.Rounded.History) },
                            onClick = { onPick(GeoPoint(item.lat, item.lon), item.name) },
                            onDelete = { scope.launch { historyDao.deleteById(item.id) } }
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空历史记录？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "只删除这台设备上的浏览记录，收藏和路线不受影响。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = InkSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { historyDao.clear() }
                    confirmClear = false
                }) { Text("清空", color = Danger, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(36.dp)
            .background(if (selected) BrandBlue else Color.Transparent, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else InkSecondary
        )
    }
}

@Composable
private fun PlaceRow(
    title: String,
    subtitle: String,
    trailing: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leading()
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    subtitle,
                    fontSize = 11.5.sp,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(trailing, fontSize = 11.sp, color = InkTertiary)
            IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "删除",
                    tint = InkTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FavIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(BrandBlueSoft, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun EmptyHint(title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(80.dp))
        Icon(
            Icons.Rounded.Place,
            contentDescription = null,
            tint = InkTertiary,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = InkTertiary,
            textAlign = TextAlign.Center
        )
    }
}

private fun coordText(lat: Double, lon: Double): String =
    String.format(Locale.US, "%.6f, %.6f", lat, lon)

private fun kindText(kind: String): String = when (kind) {
    "search" -> "搜索结果"
    "coord" -> "坐标输入"
    "favorite" -> "收藏"
    else -> "地图选点"
}

/** 今天只显示时分，昨天加个前缀，更早的用月日 */
private fun timeText(ts: Long): String {
    val now = Calendar.getInstance()
    val t = Calendar.getInstance().apply { timeInMillis = ts }

    val sameDay = now.get(Calendar.YEAR) == t.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(ts))

    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val isYesterday = yesterday.get(Calendar.YEAR) == t.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)
    if (isYesterday) return "昨天"

    return SimpleDateFormat("M月d日", Locale.CHINA).format(Date(ts))
}
