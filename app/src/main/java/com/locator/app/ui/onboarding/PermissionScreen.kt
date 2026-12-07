package com.locator.app.ui.onboarding

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import com.locator.app.ui.theme.Success
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private data class StepState(
    val index: Int,
    val title: String,
    val desc: String,
    val done: Boolean
)

@Composable
fun PermissionScreen(
    onBack: () -> Unit,
    onAllDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val locatePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "未授予定位权限，系统不会采纳模拟位置", Toast.LENGTH_LONG).show()
        }
    }

    // 用户从系统设置返回后需要自动刷新状态，这里用轻量轮询代替生命周期监听
    LaunchedEffect(Unit) {
        while (true) {
            delay(800)
            tick++
        }
    }

    val batteryOk = remember(tick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    val mockOk = remember(tick) { isMockLocationAllowed(context) }
    val overlayOk = remember(tick) { Settings.canDrawOverlays(context) }
    val locationOk = remember(tick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }

    val steps = listOf(
        StepState(1, "允许后台运行", "避免模拟被系统省电策略中断", batteryOk),
        StepState(2, "选择模拟位置信息应用", "开发者选项 → 模拟位置信息应用 → 选择 Locator", mockOk),
        StepState(3, "允许精确位置", "写入模拟位置的必要权限，缺了会静默失败", locationOk),
        StepState(4, "允许显示在其他应用上层", "悬浮摇杆与状态浮层需要此权限", overlayOk)
    )
    val doneCount = steps.count { it.done }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.weight(1f).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(24.dp))
                Text(
                    "开始前，还需要\n4 项系统配置",
                fontSize = 26.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                letterSpacing = (-0.4).sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Android 不允许应用自行开启模拟定位，需要你在系统设置中手动授权。全部只需做一次。",
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
                color = InkSecondary
            )

            Spacer(Modifier.height(20.dp))

            steps.forEach { step ->
                StepCard(
                    step = step,
                    onClick = {
                        when (step.index) {
                            1 -> openBatterySettings(context)
                            2 -> openDeveloperSettings(context)
                            3 -> locatePermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                            4 -> openOverlaySettings(context)
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "未找到「开发者选项」？\n进入 设置 → 关于手机 → 连续点击「版本号」7 次即可解锁。",
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                color = InkTertiary
            )
        }

        Box(modifier = Modifier.padding(12.dp).fillMaxWidth()) {
            Button(
                onClick = {
                    when {
                        !locationOk -> locatePermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        !mockOk -> {
                            Toast.makeText(context, "请先完成第 2 项：选择模拟位置信息应用", Toast.LENGTH_SHORT).show()
                            openDeveloperSettings(context)
                        }
                        else -> onAllDone()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (doneCount == 4) BrandBlue else BrandBlue.copy(alpha = 0.4f)
                )
            ) {
                Text(
                    if (doneCount == 4) "完成配置" else "完成配置（$doneCount/4）",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun StepCard(step: StepState, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (step.done) Color(0xFFF7FBF9) else Color.White,
        border = BorderStroke(
            1.dp,
            if (step.done) Color(0xFFD3EFE0) else Hairline
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(
                        if (step.done) Color(0xFFDCF5E7) else BrandBlueSoft,
                        RoundedCornerShape(9.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (step.done) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Success,
                        modifier = Modifier.size(15.dp)
                    )
                } else {
                    Text(
                        step.index.toString(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue
                    )
                }
            }
            Spacer(Modifier.size(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(step.title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(step.desc, fontSize = 12.5.sp, lineHeight = 18.sp, color = InkTertiary)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                if (step.done) "已开启" else "去设置",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (step.done) Success else BrandBlue
            )
        }
    }
}

/** 通过 AppOps 判断本应用是否已被选为「模拟位置信息应用」 */
private fun isMockLocationAllowed(context: Context): Boolean {
    return try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION,
                android.os.Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION,
                android.os.Process.myUid(),
                context.packageName
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) {
        false
    }
}

private fun openBatterySettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
    )
    launchFirstAvailable(context, intents)
}

private fun openDeveloperSettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )
    launchFirstAvailable(context, intents)
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    )
    launchFirstAvailable(context, listOf(intent, Intent(Settings.ACTION_SETTINGS)))
}

private fun launchFirstAvailable(context: Context, intents: List<Intent>) {
    for (intent in intents) {
        val ok = runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        if (ok) return
    }
    Toast.makeText(context, "无法打开系统设置，请手动前往", Toast.LENGTH_SHORT).show()
}
