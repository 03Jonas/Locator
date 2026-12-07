package com.locator.app.ui.route

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.locator.app.core.route.GpxCodec
import com.locator.app.core.route.RoutePoints
import com.locator.app.data.db.RouteEntity
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Danger
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 路线列表。
 *
 * 路线是「一串点 + 速度」，用于让模拟位置真的动起来。
 * 这里只管理列表，画点与参数在 [RouteEditScreen]。
 */
@Composable
fun RoutesScreen(
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as LocatorApp
    val scope = rememberCoroutineScope()
    val routeDao = remember { app.database.routeDao() }
    val routes by remember { routeDao.observeAll() }.collectAsState(emptyList())

    var pendingDelete by remember { mutableStateOf<RouteEntity?>(null) }
    var importing by remember { mutableStateOf(false) }

    /** 从文件管理器读 GPX：解析成功后直接入库并进编辑页，省一次确认 */
    fun importGpx(uri: android.net.Uri) {
        scope.launch {
            importing = true
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                Toast.makeText(context, "读不到文件内容", Toast.LENGTH_SHORT).show()
                importing = false
                return@launch
            }

            runCatching { GpxCodec.parse(text) }
                .onSuccess { track ->
                    val displayName = withContext(Dispatchers.IO) { queryFileName(context, uri) }
                        ?.substringBeforeLast('.')
                        ?.takeIf { it.isNotBlank() }
                    val name = track.name.ifBlank { displayName ?: "导入的路线" }
                    val id = withContext(Dispatchers.IO) {
                        routeDao.insert(
                            RouteEntity(
                                name = name.take(40),
                                points = RoutePoints.encode(track.points),
                                // 导入时不知道用户想走多快，默认按步行速度，进编辑页可改
                                speedKmh = 5.0,
                                loop = false,
                                distanceMeters = RoutePoints.distance(track.points),
                                fromGpx = true
                            )
                        )
                    }
                    Toast.makeText(context, "已导入 ${track.points.size} 个点", Toast.LENGTH_SHORT).show()
                    importing = false
                    onEdit(id)
                }
                .onFailure {
                    Toast.makeText(context, it.message ?: "GPX 解析失败", Toast.LENGTH_LONG).show()
                    importing = false
                }
        }
    }

    val pickGpx = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importGpx(it) } }

    Column(modifier = modifier.fillMaxSize().background(Canvas).statusBarsPadding()) {

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
            }
            Spacer(Modifier.size(4.dp))
            Text("路线", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.weight(1f))
            if (importing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = BrandBlue
                )
                Spacer(Modifier.size(12.dp))
            } else {
                Text(
                    "导入 GPX",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = BrandBlue,
                    modifier = Modifier
                        .clickable { pickGpx.launch(arrayOf("*/*")) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "按路线移动位置，适合通勤、巡检、运动轨迹这类场景",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = InkTertiary,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(6.dp))

        if (routes.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(64.dp))
                Icon(
                    Icons.Rounded.Route,
                    contentDescription = null,
                    tint = InkTertiary,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text("还没有路线", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "在地图上依次点出几个点，就能让位置沿着它们移动。\n也可以直接导入现成的 GPX 轨迹。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = InkTertiary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onNew,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("新建路线", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(routes, key = { it.id }) { route ->
                    RouteRow(
                        route = route,
                        onClick = { onEdit(route.id) },
                        onDelete = { pendingDelete = route }
                    )
                }
            }

            // 列表底部固定「新建」，滚到哪都能点到
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Button(
                    onClick = onNew,
                    modifier = Modifier.fillMaxWidth().height(48.dp).navigationBarsPadding(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("新建路线", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    pendingDelete?.let { route ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条路线？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "「${route.name}」会被删除，正在模拟中的位置不受影响。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = InkSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { routeDao.deleteById(route.id) }
                    pendingDelete = null
                }) { Text("删除", color = Danger, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }
}

@Composable
private fun RouteRow(route: RouteEntity, onClick: () -> Unit, onDelete: () -> Unit) {
    val count = remember(route.points) { RoutePoints.decode(route.points).size }

    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(38.dp).background(BrandBlueSoft, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Route,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    route.name.ifBlank { "未命名路线" },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append("$count 个点")
                        append(" · ")
                        append(distanceText(route.distanceMeters))
                        append(" · ")
                        append(speedText(route.speedKmh))
                        if (route.loop) append(" · 循环")
                        if (route.fromGpx) append(" · GPX")
                    },
                    fontSize = 11.5.sp,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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

internal fun distanceText(meters: Double): String = when {
    meters < 1000 -> "${meters.toInt()} m"
    meters < 100_000 -> String.format(Locale.US, "%.1f km", meters / 1000)
    else -> "${(meters / 1000).toInt()} km"
}

internal fun speedText(kmh: Double): String = when {
    kmh < 8 -> "步行 ${trimNum(kmh)} km/h"
    kmh < 14 -> "跑步 ${trimNum(kmh)} km/h"
    kmh < 30 -> "骑行 ${trimNum(kmh)} km/h"
    else -> "${trimNum(kmh)} km/h"
}

private fun trimNum(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

/** 从 content Uri 里取文件名，取不到就返回 null */
private fun queryFileName(context: android.content.Context, uri: android.net.Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return@use null
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx < 0) null else c.getString(idx)
            }
    }.getOrNull()
}
