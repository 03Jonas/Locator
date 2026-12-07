package com.locator.app.ui.license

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.core.license.License
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.BrandBlueSoft
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Danger
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import com.locator.app.ui.theme.Success
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 卡密页。
 *
 * 交互顺序刻意做成「先输入 → 再展示套餐」：
 * 卡密本身已经绑定了套餐，用户不需要也不能在激活前选套餐，
 * 提前摆出价目表只会让人误以为在挑套餐。所以未激活时只有输入框，
 * 激活成功后才把这张卡密对应的套餐内容（名称、次数、有效期、绑定设备）展开。
 */
@Composable
fun ActivateScreen(
    onActivated: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val state by License.state.collectAsState()

    var code by remember { mutableStateOf("") }
    var accountMode by remember { mutableStateOf<AccountMode?>(null) }
    val deviceId = remember { License.deviceId(context) }

    // 邮箱页做成整屏替换，避免弹层在小屏上被键盘顶掉
    accountMode?.let { mode ->
        AccountScreen(
            mode = mode,
            onBack = { accountMode = null },
            onDone = { accountMode = null },
            modifier = modifier
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Canvas)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Ink
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (state.activated) "我的卡密" else "输入卡密",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Ink,
            letterSpacing = (-0.4).sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (state.activated) {
                "这张卡密已绑定本机。绑定邮箱后，换手机或重装也能把次数找回来。"
            } else {
                "填写卡密后即可激活，套餐内容会在激活后显示。\n每次启动模拟消耗 1 次，停止后 30 分钟内重新开始不重复计次。"
            },
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = InkSecondary
        )

        Spacer(Modifier.height(20.dp))

        if (state.activated) {
            PlanDetailCard(
                planName = state.planName,
                total = state.total,
                remaining = state.remaining,
                expireAt = state.expireAt,
                deviceId = deviceId,
                code = state.code
            )

            Spacer(Modifier.height(14.dp))

            AccountCard(
                boundEmail = state.accountEmail,
                onBind = { accountMode = AccountMode.BIND },
                onRestore = { accountMode = AccountMode.RESTORE }
            )

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = onActivated,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) {
                Text("开始使用", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    License.signOut(context)
                    code = ""
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Hairline),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White)
            ) {
                Text(
                    "更换卡密",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkSecondary
                )
            }
        } else {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.uppercase().take(20) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text("LOC-XXXX-XXXX-XXXX", color = InkTertiary, fontSize = 15.sp)
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BrandBlue,
                    unfocusedBorderColor = Hairline,
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                )
            )

            state.error?.let { err ->
                Spacer(Modifier.height(10.dp))
                Text(err, fontSize = 12.5.sp, color = Danger, lineHeight = 18.sp)
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = {
                    keyboard?.hide()
                    scope.launch {
                        // 激活成功后不跳走，留在本页让用户先看到套餐内容
                        License.activate(context, code)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                enabled = code.filter { it.isLetterOrDigit() }.length >= 8 && !state.busy
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("激活中", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("激活", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(4.dp))

            TextButton(
                onClick = { accountMode = AccountMode.RESTORE },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (state.loginEmail.isNotBlank()) {
                        "已登录 ${state.loginEmail}，点此找回额度"
                    } else {
                        "已绑定邮箱？用邮箱找回额度"
                    },
                    fontSize = 13.sp,
                    color = BrandBlue
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            if (state.activated) {
                "绑定邮箱前，换机会消耗一次自助换绑机会；绑定后不再消耗。\n" +
                    "遇到问题请联系客服并提供卡密后四位。"
            } else {
                "还没有卡密？联系客服购买后发放。\n" +
                    "一码一设备，绑了邮箱之后换机可以自助找回额度。\n" +
                    "遇到问题请联系客服并提供卡密后四位。"
            },
            fontSize = 11.5.sp,
            lineHeight = 18.sp,
            color = InkTertiary
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** 激活后展示的这张卡密对应的套餐内容 */
@Composable
private fun PlanDetailCard(
    planName: String,
    total: Int,
    remaining: Int,
    expireAt: Long,
    deviceId: String,
    code: String
) {
    val safeTotal = if (total > 0) total else remaining
    val ratio = if (safeTotal > 0) {
        (remaining.coerceIn(0, safeTotal).toFloat() / safeTotal.toFloat())
    } else 0f

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    planName.ifBlank { "已激活套餐" },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink
                )
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .background(BrandBlueSoft, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        "使用中",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BrandBlue
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "$remaining",
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    letterSpacing = (-1).sp
                )
                Text(
                    " 次可用",
                    fontSize = 13.sp,
                    color = InkSecondary,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
                Spacer(Modifier.weight(1f))
                if (safeTotal > 0) {
                    Text(
                        "共 $safeTotal 次",
                        fontSize = 12.sp,
                        color = InkTertiary,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 简易进度条：剩余占比，避免引入额外组件
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(Hairline, RoundedCornerShape(3.dp))
            ) {
                // ratio 为 0 时跳过内层，避免 0 宽度绘制
                if (ratio > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio.coerceIn(0f, 1f))
                            .height(6.dp)
                            .background(if (remaining > 0) Success else Danger, RoundedCornerShape(3.dp))
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Hairline)
            )
            Spacer(Modifier.height(14.dp))

            DetailRow("有效期至", formatExpire(expireAt))
            Spacer(Modifier.height(10.dp))
            DetailRow("绑定设备", maskDevice(deviceId))
            if (code.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                DetailRow("卡密后四位", code.takeLast(4))
            }
        }
    }
}

/**
 * 邮箱区块。
 *
 * 刻意做成「附属信息」而不是主流程：卡密才是商品，邮箱只是换机时的保险。
 * 未绑定时给一个入口，已绑定时只展示，不提供解绑（避免用户手滑把额度锁在旧账号上）。
 */
@Composable
private fun AccountCard(
    boundEmail: String,
    onBind: () -> Unit,
    onRestore: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("邮箱", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.weight(1f))
                if (boundEmail.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .background(Success.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "已绑定",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Success
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (boundEmail.isNotBlank()) {
                Text(boundEmail, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "换手机或重装后，用这个邮箱登录即可找回剩余次数，不消耗换绑机会。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = InkTertiary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "换设备了？在这台机器上登录找回",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = BrandBlue,
                    modifier = Modifier.clickable { onRestore() }
                )
            } else {
                Text(
                    "可选。绑定后换机不丢剩余次数；不绑定也能正常使用。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = InkTertiary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onBind,
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White)
                ) {
                    Text(
                        "绑定邮箱",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = BrandBlue
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.5.sp, color = InkTertiary)
        Text(value, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
    }
}

private fun formatExpire(expireAt: Long): String {
    if (expireAt <= 0L) return "长期有效"
    val fmt = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA)
    return fmt.format(Date(expireAt))
}

/** 只露设备指纹前后各 4 位，够核对、不暴露完整值 */
private fun maskDevice(deviceId: String): String {
    if (deviceId.length < 12) return "本机"
    return "${deviceId.take(4).uppercase()}···${deviceId.takeLast(4).uppercase()}"
}
