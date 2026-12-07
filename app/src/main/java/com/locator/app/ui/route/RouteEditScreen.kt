package com.locator.app.ui.route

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.LocatorApp
import com.locator.app.core.geo.GeoPoint
import com.locator.app.core.license.ConsumeOutcome
import com.locator.app.core.license.License
import com.locator.app.core.mock.LocationPushService
import com.locator.app.core.route.GpxCodec
import com.locator.app.core.route.RoutePoints
import com.locator.app.data.db.RouteEntity
import com.locator.app.ui.map.MapLibreView
import com.locator.app.ui.map.rememberMapHandle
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
import java.util.UUID

/**
 * 路线编辑。
 *
 * 交互刻意做成「点地图就加点」而不是拖拽排序：
 * 手机上拖地图上的点非常难对准，而模拟路线本来就允许重复、允许绕路，
 * 所以「点错就撤销、点漏就补一个」比精确编辑更实际。
 */
@Composable
fun RouteEditScreen(
    routeId: Long,
    onBack: () -> Unit,
    onStarted: () -> Unit,
    onNeedActivate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as LocatorApp
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val routeDao = remember { app.database.routeDao() }
    val handle = rememberMapHandle()
    val sessionId = remember { UUID.randomUUID().toString() }

    var currentId by remember { mutableStateOf(routeId) }
    var name by remember { mutableStateOf("") }
    var points by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var speed by remember { mutableFloatStateOf(5f) }
    var loop by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var mapReady by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var showNameDialog by remember { mutableStateOf(false) }

    // 载入已有路线；新建时给个默认名，用户不改进列表里也能认出来
    LaunchedEffect(routeId) {
        if (routeId > 0L) {
            val entity = withContext(Dispatchers.IO) { routeDao.get(routeId) }
            if (entity != null) {
                name = entity.name
                points = RoutePoints.decode(entity.points)
                speed = entity.speedKmh.toFloat()
                loop = entity.loop
            }
        } else {
            name = "新路线"
        }
        loading = false
    }

    // 地图 ready 之前 source 还是 null，画了也会丢，所以等 ready 再画
    LaunchedEffect(mapReady, points) {
        if (!mapReady) return@LaunchedEffect
        handle.drawRoute(points)
        if (points.isEmpty()) handle.clearMarker() else handle.moveMarker(points.last())
    }

    // 首次进入已有路线时把镜头对到起点，否则用户看到的是默认的北京
    LaunchedEffect(mapReady, loading) {
        if (mapReady && !loading && points.isNotEmpty()) {
            handle.centerOn(points.first(), 14.0)
        }
    }

    fun addPoint(p: GeoPoint) {
        if (points.size >= GpxCodec.MAX_POINTS) {
            Toast.makeText(context, "一条路线最多 ${GpxCodec.MAX_POINTS} 个点", Toast.LENGTH_SHORT).show()
            return
        }
        points = points + p
    }

    fun undo() {
        if (points.isEmpty()) return
        points = points.dropLast(1)
        val last = points.lastOrNull()
        if (last == null) handle.clearMarker() else handle.moveMarker(last)
    }

    suspend fun persist(): Long {
        val encoded = RoutePoints.encode(points)
        val distance = RoutePoints.distance(points)
        val now = System.currentTimeMillis()
        return withContext(Dispatchers.IO) {
            val id = currentId
            if (id > 0L) {
                val old = routeDao.get(id)
                if (old != null) {
                    routeDao.update(
                        old.copy(
                            name = name.ifBlank { "未命名路线" },
                            points = encoded,
                            speedKmh = speed.toDouble(),
                            loop = loop,
                            distanceMeters = distance,
                            updatedAt = now
                        )
                    )
                    id
                } else {
                    routeDao.insert(
                        RouteEntity(
                            name = name.ifBlank { "未命名路线" },
                            points = encoded,
                            speedKmh = speed.toDouble(),
                            loop = loop,
                            distanceMeters = distance
                        )
                    )
                }
            } else {
                routeDao.insert(
                    RouteEntity(
                        name = name.ifBlank { "未命名路线" },
                        points = encoded,
                        speedKmh = speed.toDouble(),
                        loop = loop,
                        distanceMeters = distance
                    )
                )
            }
        }
    }

    fun save(quiet: Boolean = false) {
        if (points.isEmpty()) {
            if (!quiet) Toast.makeText(context, "先在地图上点几个位置", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            currentId = persist()
            if (!quiet) Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
        }
    }

    val exportGpx = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)
                        ?.use { it.write(GpxCodec.build(name, points)) }
                }.isSuccess
            }
            Toast.makeText(
                context,
                if (ok) "已导出 ${points.size} 个点" else "导出失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun start() {
        if (points.size < 2) {
            Toast.makeText(context, "至少需要 2 个点才能按路线移动", Toast.LENGTH_SHORT).show()
            return
        }
        if (starting) return
        scope.launch {
            starting = true
            currentId = persist()
            when (val r = License.consume(context, sessionId)) {
                is ConsumeOutcome.Allowed -> {
                    LocationPushService.startRoute(context, points, speed.toDouble(), loop)
                    starting = false
                    onStarted()
                }

                is ConsumeOutcome.Denied -> {
                    starting = false
                    Toast.makeText(context, r.message, Toast.LENGTH_LONG).show()
                    onNeedActivate()
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.White)) {
        MapLibreView(
            modifier = Modifier.fillMaxSize(),
            handle = handle,
            onPick = { p, _ -> addPoint(p) },
            onReady = { mapReady = true }
        )

        // ---------- 顶栏 ----------
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 4.dp,
            border = BorderStroke(1.dp, Hairline)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showNameDialog = true }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        name.ifBlank { "未命名路线" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("点击改名", fontSize = 10.5.sp, color = InkTertiary)
                }
                IconButton(
                    onClick = {
                        if (points.isEmpty()) {
                            Toast.makeText(context, "还没有点可以导出", Toast.LENGTH_SHORT).show()
                        } else {
                            exportGpx.launch("${safeFileName(name)}.gpx")
                        }
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.FileDownload,
                        contentDescription = "导出 GPX",
                        tint = InkSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                TextButton(onClick = { save() }) {
                    Text("保存", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = BrandBlue)
                }
            }
        }

        // ---------- 底部面板 ----------
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 14.dp,
            border = BorderStroke(1.dp, Hairline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (loading) "加载中…" else "${points.size} 个点 · ${distanceText(RoutePoints.distance(points))}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ink
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "点击地图添加点，按顺序连成折线",
                            fontSize = 11.sp,
                            color = InkTertiary
                        )
                    }
                    TextButton(onClick = { undo() }, enabled = points.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (points.isNotEmpty()) InkSecondary else InkTertiary
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            "撤销",
                            fontSize = 12.5.sp,
                            color = if (points.isNotEmpty()) InkSecondary else InkTertiary
                        )
                    }
                }

                if (points.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(points) { index, p ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${index + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = BrandBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon),
                                    fontSize = 11.5.sp,
                                    color = InkSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "删除这个点",
                                    tint = InkTertiary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            points = points.filterIndexed { i, _ -> i != index }
                                        }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text("移动速度", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = InkTertiary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPEED_PRESETS.forEach { preset ->
                        val selected = kotlin.math.abs(speed - preset) < 0.01f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .background(
                                    if (selected) BrandBlueSoft else Color(0xFFF4F5F7),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { speed = preset },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                speedLabel(preset),
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) BrandBlue else InkSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("循环", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Ink)
                        Text(
                            if (loop) "走完最后一点回到第一点，继续循环" else "走到最后一点就停在原地",
                            fontSize = 10.5.sp,
                            color = InkTertiary
                        )
                    }
                    Switch(
                        checked = loop,
                        onCheckedChange = { loop = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = BrandBlue,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0xFFD6D8DE)
                        )
                    )
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = { start() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    enabled = points.size >= 2 && !starting
                ) {
                    if (starting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.size(10.dp))
                        Text("启动中", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(
                            if (points.size >= 2) "开始模拟这条路线" else "至少需要 2 个点",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showNameDialog) {
        var draft by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text("路线名称", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(40) },
                    singleLine = true,
                    placeholder = { Text("例如：上班通勤", fontSize = 14.sp, color = InkTertiary) },
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        keyboard?.hide()
                        name = draft.trim()
                        showNameDialog = false
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrandBlue,
                        unfocusedBorderColor = Hairline
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    name = draft.trim().ifBlank { "未命名路线" }
                    showNameDialog = false
                }) { Text("确定", color = BrandBlue, fontSize = 14.sp) }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) {
                    Text("取消", color = InkSecondary, fontSize = 14.sp)
                }
            }
        )
    }
}

private val SPEED_PRESETS = listOf(3f, 5f, 10f, 20f)

private fun speedLabel(v: Float): String = when (v) {
    3f -> "散步 3"
    5f -> "步行 5"
    10f -> "跑步 10"
    20f -> "骑行 20"
    else -> "${v.toInt()}"
}

private fun safeFileName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|\s]"""), "_").ifBlank { "route" }.take(40)
