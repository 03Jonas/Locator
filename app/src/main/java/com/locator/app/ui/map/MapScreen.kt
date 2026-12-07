package com.locator.app.ui.map

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.BuildConfig
import com.locator.app.LocatorApp
import com.locator.app.core.geo.Geo
import com.locator.app.core.geo.GeoPoint
import com.locator.app.core.license.ConsumeOutcome
import com.locator.app.core.license.License
import com.locator.app.core.location.DeviceLocation
import com.locator.app.core.mock.LocationPushService
import com.locator.app.core.mock.MockState
import com.locator.app.core.net.GeoApi
import com.locator.app.core.net.Poi
import com.locator.app.data.db.FavoriteEntity
import com.locator.app.data.db.HistoryEntity
import com.locator.app.ui.theme.BottomBarSpace
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.Danger
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import com.locator.app.ui.theme.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

@Composable
fun MapScreen(
    onOpenPermissions: () -> Unit,
    onOpenActivation: () -> Unit,
    onOpenPlaces: () -> Unit = {},
    onOpenRoutes: () -> Unit = {},
    /** 从收藏/历史点回来时要定位的坐标，消费后通过 onPendingConsumed 清掉 */
    pendingPoint: GeoPoint? = null,
    pendingLabel: String? = null,
    onPendingConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = context.applicationContext as LocatorApp
    val scope = rememberCoroutineScope()
    val mock by MockState.state.collectAsState()
    val license by License.state.collectAsState()
    val handle = rememberMapHandle()
    val sessionId = remember { UUID.randomUUID().toString() }

    var selected by remember { mutableStateOf<GeoPoint?>(null) }
    var selectedLabel by remember { mutableStateOf<String?>(null) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var starting by remember { mutableStateOf(false) }
    // 定位到设备当前位置（不是模拟点）
    var locating by remember { mutableStateOf(false) }
    // 当前选中的点是否已收藏
    var faved by remember { mutableStateOf(false) }

    fun locateNow() {
        if (locating) return
        locating = true
        scope.launch {
            val t0 = System.currentTimeMillis()
            val r = DeviceLocation.current(context)
            android.util.Log.d("Locate", "耗时 ${System.currentTimeMillis() - t0}ms 结果=$r")
            locating = false
            r.onSuccess { fix ->
                handle.showMe(fix.point)
                handle.centerOn(fix.point, 16.0)
                if (fix.source == DeviceLocation.FixSource.IP) {
                    Toast.makeText(
                        context,
                        "用的是网络粗定位（城市级），误差可能较大",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure {
                Toast.makeText(context, it.message ?: "定位失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val locatePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            locateNow()
        } else {
            Toast.makeText(context, "没有定位权限，无法定位到当前位置", Toast.LENGTH_SHORT).show()
        }
    }

    val simulatePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "没有定位权限，系统不会采纳模拟位置", Toast.LENGTH_LONG).show()
        }
    }

    // 搜索状态
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Poi>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    // 搜索发出时的镜头中心，用来给结果算距离（不随地图移动跳动）
    var searchOrigin by remember { mutableStateOf<GeoPoint?>(null) }
    // 这批结果是不是视野外退回全国搜出来的
    var nationalResult by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // 从结果里点进来的坐标是否需要反过来查地名
    fun recordHistory(point: GeoPoint, label: String?, kind: String) {
        scope.launch {
            val dao = app.database.historyDao()
            val last = withContext(Dispatchers.IO) { dao.latest() }
            // 同一个地方反复点不重复记：5 米内视为同一个点
            if (last != null &&
                Geo.distanceMeters(GeoPoint(last.lat, last.lon), point) < 5.0
            ) return@launch
            withContext(Dispatchers.IO) {
                dao.insert(
                    HistoryEntity(
                        name = label.orEmpty().take(60),
                        lat = point.lat,
                        lon = point.lon,
                        kind = kind
                    )
                )
                dao.trim(200)
            }
        }
    }

    fun toggleFavorite(p: GeoPoint) {
        scope.launch {
            val dao = app.database.favoriteDao()
            val existing = withContext(Dispatchers.IO) { dao.findNear(p.lat, p.lon) }
            if (existing != null) {
                withContext(Dispatchers.IO) { dao.deleteById(existing.id) }
                faved = false
                Toast.makeText(context, "已取消收藏", Toast.LENGTH_SHORT).show()
            } else {
                withContext(Dispatchers.IO) {
                    dao.insert(
                        FavoriteEntity(
                            name = selectedLabel.orEmpty().take(60),
                            lat = p.lat,
                            lon = p.lon
                        )
                    )
                }
                faved = true
                Toast.makeText(context, "已收藏", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun applyPoint(
        point: GeoPoint,
        label: String?,
        fly: Boolean,
        kind: String = "pick",
        record: Boolean = true
    ) {
        selected = point
        selectedLabel = label
        handle.moveMarker(point)
        if (fly) handle.centerOn(point)
        // 选中后收起键盘和搜索面板，否则面板会一直挡在地图上
        focusManager.clearFocus()
        keyboard?.hide()
        if (record) recordHistory(point, label, kind)
        if (label == null) {
            scope.launch {
                GeoApi.reverse(point.lon, point.lat).onSuccess { name ->
                    if (name.isNotBlank() && selected == point) selectedLabel = name
                }
            }
        }
    }

    // 从收藏 / 历史点回来时自动定位过去
    LaunchedEffect(pendingPoint) {
        pendingPoint?.let {
            applyPoint(it, pendingLabel, fly = true, record = false)
            onPendingConsumed()
        }
    }

    // 选中点变化时查有没有收藏过。模拟中点每秒都在抖，这时不查也不显示星标
    LaunchedEffect(selected, mock.running) {
        val p = selected
        faved = if (p != null && !mock.running) {
            withContext(Dispatchers.IO) { app.database.favoriteDao().findNear(p.lat, p.lon) } != null
        } else {
            false
        }
    }

    // 输入停顿 400ms 再查，避免逐字打请求
    LaunchedEffect(query) {
        val kw = query.trim()
        if (kw.length < 2) {
            results = emptyList()
            searchError = null
            searching = false
            return@LaunchedEffect
        }
        if (parseCoordinate(kw) != null) {
            results = emptyList()
            searchError = null
            return@LaunchedEffect
        }
        delay(400)
        searching = true
        searchError = null
        // 带上当前视野，让眼前这片区域的结果排前面；视野内没命中时服务端会自动退回全国搜
        searchOrigin = handle.center()
        GeoApi.search(kw, bound = handle.mapBound())
            .onSuccess {
                results = it.pois
                nationalResult = it.isNational
            }
            .onFailure {
                results = emptyList()
                nationalResult = false
                searchError = it.message ?: "搜索失败"
            }
        searching = false
    }

    LaunchedEffect(mock.running) {
        elapsed = 0L
        while (mock.running) {
            delay(1000)
            elapsed += 1
        }
    }

    // 运行中展示真实注入点，便于确认抖动是否生效
    val shown: GeoPoint? = if (mock.running) {
        mock.point?.let { GeoPoint(it.lat, it.lon) } ?: selected
    } else {
        selected
    }

    Box(modifier = modifier.fillMaxSize().background(Color.White)) {

        MapLibreView(
            modifier = Modifier.fillMaxSize(),
            handle = handle,
            onPick = { point, name ->
                applyPoint(point, name, fly = false)
            }
        )

        // ---------- 顶部搜索 ----------
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, Hairline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = InkTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    "搜索地点或粘贴坐标",
                                    fontSize = 14.5.sp,
                                    color = InkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontSize = 14.5.sp,
                                    color = Ink,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(BrandBlue),
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Search,
                                    keyboardType = KeyboardType.Text
                                ),
                                keyboardActions = KeyboardActions(
                                    onSearch = { keyboard?.hide() }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { searchFocused = it.isFocused }
                            )
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "清空",
                                tint = InkTertiary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        query = ""
                                        results = emptyList()
                                        searchError = null
                                    }
                            )
                        }
                    }
                }
                SquareIconButton(
                    icon = { Icon(Icons.Rounded.Settings, null, tint = InkSecondary, modifier = Modifier.size(19.dp)) },
                    onClick = onOpenPermissions
                )
            }

            // ---------- 搜索结果 ----------
            val coordHit = parseCoordinate(query)
            val hotMode = query.isBlank() && searchFocused
            val showPanel = hotMode || (query.isNotBlank() &&
                (coordHit != null || results.isNotEmpty() || searching || searchError != null))
            if (showPanel) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(vertical = 6.dp)
                            // 键盘弹起后留给面板的空间有限，限高再滚动，避免条目被盖住
                            .heightIn(max = 268.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        when {
                            hotMode -> {
                                HOT_CITIES.forEach { (name, lat, lon) ->
                                    SearchRow(
                                        title = name,
                                        subtitle = "跳转到${name}",
                                        onClick = {
                                            applyPoint(GeoPoint(lat, lon), "$name 市中心", fly = true, kind = "search")
                                            keyboard?.hide()
                                            query = ""
                                        }
                                    )
                                }
                            }

                            coordHit != null -> {
                                SearchRow(
                                    title = "使用坐标 ${formatCoord(coordHit)}",
                                    subtitle = "直接把这个坐标设为模拟位置",
                                    onClick = {
                                        applyPoint(coordHit, null, fly = true, kind = "coord")
                                        keyboard?.hide()
                                        query = ""
                                    }
                                )
                            }

                            searching && results.isEmpty() -> {
                                SearchHint("正在搜索…")
                            }

                            searchError != null -> {
                                SearchHint(searchError!!)
                            }

                            results.isEmpty() -> {
                                SearchHint("没有找到匹配的地点")
                            }

                            else -> {
                                val origin = searchOrigin
                                if (nationalResult) {
                                    // 视野内没命中、结果是全国搜来的，说清楚免得用户以为搜错了
                                    Text(
                                        "当前地图范围没找到，以下为全国结果",
                                        fontSize = 11.sp,
                                        color = InkTertiary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                }
                                results.take(8).forEach { poi ->
                                    val p = GeoPoint(poi.lat, poi.lon)
                                    SearchRow(
                                        title = poi.name,
                                        subtitle = poi.address.ifBlank { formatCoord(p) },
                                        trailing = origin?.let { formatDistance(Geo.distanceMeters(it, p)) },
                                        onClick = {
                                            applyPoint(p, poi.name, fly = true, kind = "search")
                                            keyboard?.hide()
                                            query = ""
                                            results = emptyList()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---------- 运行状态胶囊 ----------
        if (mock.running) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 72.dp)
                    .background(Color(0xFF0F172A), RoundedCornerShape(19.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(Success, CircleShape)
                )
                Text("模拟中", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("·", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                Text(
                    formatDuration(elapsed),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // ---------- 右侧工具 ----------
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SquareIconButton(
                icon = {
                    if (locating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = BrandBlue
                        )
                    } else {
                        Icon(
                            Icons.Rounded.MyLocation,
                            contentDescription = "定位到我的位置",
                            tint = InkSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                },
                onClick = {
                    if (DeviceLocation.hasPermission(context)) {
                        locateNow()
                    } else {
                        locatePermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                }
            )

            SquareIconButton(
                icon = {
                    Icon(
                        Icons.Rounded.Bookmark,
                        contentDescription = "我的地点",
                        tint = InkSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                },
                onClick = onOpenPlaces
            )

            SquareIconButton(
                icon = {
                    Icon(
                        Icons.Rounded.Route,
                        contentDescription = "路线",
                        tint = InkSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                },
                onClick = onOpenRoutes
            )
        }

        // ---------- 底部卡片 ----------
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = BottomBarSpace + 8.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 14.dp,
            border = BorderStroke(1.dp, Hairline)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {

                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (mock.running) "当前位置" else "目标位置",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkTertiary,
                            letterSpacing = 0.6.sp
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            shown?.let { String.format(Locale.US, "%.6f, %.6f", it.lat, it.lon) }
                                ?: "点击地图选择位置",
                            fontSize = if (shown == null) 15.sp else 19.sp,
                            fontWeight = if (shown == null) FontWeight.Normal else FontWeight.SemiBold,
                            color = if (shown == null) InkTertiary else Ink
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            shown?.let { selectedLabel ?: "已选坐标" } ?: "支持地图点选与坐标输入",
                            fontSize = 12.5.sp,
                            color = InkTertiary
                        )
                    }

                    // 模拟中不显示：这时坐标每秒都在抖，收藏没有意义
                    val target = shown
                    if (target != null && !mock.running) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(
                                    if (faved) Color(0xFFFFF3D6) else Color(0xFFF4F5F7),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { toggleFavorite(target) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (faved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = if (faved) "取消收藏" else "收藏这个位置",
                                tint = if (faved) Color(0xFFE09B00) else InkSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (mock.running) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Metric("${String.format(Locale.US, "%.1f", (mock.point?.speed ?: 0f) * 3.6f)} km/h", "速度")
                        Metric("${mock.point?.accuracy?.toInt() ?: 5} m", "精度")
                        Metric("${mock.providers} / 3", "Provider")
                        Metric("正常", "状态", valueColor = Success)
                    }
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = { LocationPushService.stop(context) },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.5.dp, Danger.copy(alpha = 0.35f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)
                    ) {
                        Icon(Icons.Rounded.Stop, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("停止模拟", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            when {
                                BuildConfig.SKIP_LICENSE -> "调试模式 · 不计次"
                                license.activated -> "剩余 ${license.remaining} 次 · ${license.planName}"
                                else -> "未激活"
                            },
                            fontSize = 11.5.sp,
                            color = InkTertiary
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (license.activated) "续费" else "激活",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandBlue,
                            modifier = Modifier.clickable { onOpenActivation() }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val target = selected
                            when {
                                target == null -> Toast.makeText(
                                    context,
                                    "请先在地图上选择目标位置",
                                    Toast.LENGTH_SHORT
                                ).show()

                                ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.ACCESS_FINE_LOCATION
                                ) != PackageManager.PERMISSION_GRANTED ->
                                    simulatePermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)

                                starting -> Unit

                                else -> scope.launch {
                                    starting = true
                                    when (val r = License.consume(context, sessionId)) {
                                        is ConsumeOutcome.Allowed ->
                                            LocationPushService.start(context, target)

                                        is ConsumeOutcome.Denied -> {
                                            Toast.makeText(
                                                context,
                                                r.message,
                                                Toast.LENGTH_LONG
                                            ).show()
                                            onOpenActivation()
                                        }
                                    }
                                    starting = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        enabled = shown != null && !starting
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("开始模拟", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                mock.error?.let { err ->
                    Spacer(Modifier.height(10.dp))
                    Text(err, fontSize = 12.sp, color = Danger, lineHeight = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun SquareIconButton(
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Box(contentAlignment = Alignment.Center) { icon() }
    }
}

@Composable
private fun RowScope.Metric(value: String, label: String, valueColor: Color = Ink) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 10.5.sp, color = InkTertiary, maxLines = 1)
    }
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

private fun formatCoord(p: GeoPoint): String =
    String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon)

/** 搜索框空态的热门城市，省得用户打第一个字之前一片空白 */
private val HOT_CITIES = listOf(
    Triple("北京", 39.9042, 116.4074),
    Triple("上海", 31.2304, 121.4737),
    Triple("广州", 23.1291, 113.2644),
    Triple("深圳", 22.5431, 114.0579),
    Triple("成都", 30.5728, 104.0668),
    Triple("杭州", 30.2741, 120.1551)
)

/**
 * 解析用户粘贴的坐标。国内习惯「纬度, 经度」，
 * 但很多人从地图 App 复制出来是「经度, 纬度」，所以按数值范围反推。
 */
private fun parseCoordinate(raw: String): GeoPoint? {
    val parts = raw.split(',', '，', ' ', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (parts.size != 2) return null
    val a = parts[0].toDoubleOrNull() ?: return null
    val b = parts[1].toDoubleOrNull() ?: return null
    if (a.isNaN() || b.isNaN()) return null

    // 纬度绝对值不可能超过 90：第一个数超过 90 就说明它是经度
    val lat: Double
    val lon: Double
    if (kotlin.math.abs(a) <= 90 && kotlin.math.abs(b) > 90) {
        lat = a
        lon = b
    } else if (kotlin.math.abs(b) <= 90 && kotlin.math.abs(a) <= 180) {
        lat = a
        lon = b
    } else {
        return null
    }
    if (kotlin.math.abs(lat) > 90 || kotlin.math.abs(lon) > 180) return null
    if (lat == 0.0 && lon == 0.0) return null
    return GeoPoint(lat, lon)
}

@Composable
private fun SearchRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 11.5.sp,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                trailing,
                fontSize = 11.5.sp,
                color = InkTertiary,
                maxLines = 1
            )
        }
    }
}

/** 把米数说成「320m」「1.4km」「230km」这种，比一长串数字好读 */
private fun formatDistance(meters: Double): String = when {
    meters < 1000 -> "${meters.toInt()}m"
    meters < 100_000 -> String.format(Locale.US, "%.1fkm", meters / 1000)
    else -> "${(meters / 1000).toInt()}km"
}

@Composable
private fun SearchHint(text: String) {
    Text(
        text,
        fontSize = 12.5.sp,
        color = InkTertiary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}
