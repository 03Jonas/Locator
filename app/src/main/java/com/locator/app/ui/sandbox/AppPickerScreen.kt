package com.locator.app.ui.sandbox

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.core.sandbox.SandboxEngine
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 从手机已安装应用里挑一个加进沙盒。
 *
 * 系统应用列表可能有几百项，加载与安装都放到 IO 线程，
 * 否则首帧会卡住（黑盒的 install 是同步 IO，实测单个 0.3–2s）。
 */
@Composable
fun AppPickerScreen(
    onBack: () -> Unit,
    onChanged: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var all by remember { mutableStateOf<List<SandboxEngine.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    // 沙盒名单在主线程取：Bcore 的部分调用依赖主线程 Looper，放到 IO 线程会静默返回空，
    // 表现为「已经在沙盒里的 App 仍然出现在可添加列表」。
    LaunchedEffect(Unit) {
        loading = true
        val inBox = SandboxEngine.listSandboxApps().map { it.pkg }.toSet()
        all = withContext(Dispatchers.IO) { SandboxEngine.listInstallable(ctx, inBox) }
        loading = false
    }

    val filtered = remember(all, query) {
        val q = query.trim()
        if (q.isEmpty()) all
        else all.filter { it.label.contains(q, true) || it.pkg.contains(q, true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {

        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 52.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ArrowBack, "返回", tint = InkSecondary, modifier = Modifier.size(20.dp))
            }
            Text(
                "添加应用",
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        // 搜索
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Canvas)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = InkTertiary, modifier = Modifier.size(18.dp))
            Box(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                if (query.isEmpty()) {
                    Text("搜索应用名或包名", fontSize = 14.sp, color = InkTertiary)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = Ink),
                    cursorBrush = SolidColor(BrandBlue),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        message?.let {
            Text(
                it,
                fontSize = 12.5.sp,
                color = com.locator.app.ui.theme.Danger,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BrandBlue, modifier = Modifier.size(28.dp))
            }

            filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (query.isEmpty()) "没有可添加的应用" else "没有匹配「$query」的应用",
                    fontSize = 13.5.sp,
                    color = InkTertiary
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp
                )
            ) {
                items(filtered, key = { it.pkg }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = busy == null) {
                                busy = entry.pkg
                                message = null
                                scope.launch {
                                    val err = withContext(Dispatchers.IO) {
                                        SandboxEngine.install(entry.pkg)
                                    }
                                    busy = null
                                    if (err == null) onChanged() else message = "添加失败：$err"
                                }
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val icon = rememberAppIcon(entry.pkg, sizeDp = 44)
                        if (icon != null) {
                            Image(
                                bitmap = icon,
                                contentDescription = entry.label,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Canvas),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    entry.label.take(1),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = InkTertiary
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                entry.label,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                entry.pkg,
                                fontSize = 11.5.sp,
                                color = InkTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }

                        if (busy == entry.pkg) {
                            CircularProgressIndicator(
                                color = BrandBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                "添加",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BrandBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(BrandBlueSoft)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
