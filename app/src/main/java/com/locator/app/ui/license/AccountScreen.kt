package com.locator.app.ui.license

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.app.core.license.License
import com.locator.app.ui.theme.BrandBlue
import com.locator.app.ui.theme.Canvas
import com.locator.app.ui.theme.Danger
import com.locator.app.ui.theme.Hairline
import com.locator.app.ui.theme.Ink
import com.locator.app.ui.theme.InkSecondary
import com.locator.app.ui.theme.InkTertiary
import com.locator.app.ui.theme.Success
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AccountMode { BIND, RESTORE }

private enum class Step { EMAIL, CODE, DONE }

/**
 * 邮箱账号页。
 *
 * 两种模式共用一套「邮箱 → 验证码 → 动作」流程：
 * - BIND：把当前卡密挂到邮箱上，之后换机免换绑
 * - RESTORE：新设备用邮箱把额度接过来
 *
 * 卡密本身不依赖账号，所以这里从不强制登录，只是一个可选入口。
 */
@Composable
fun AccountScreen(
    mode: AccountMode,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val state by License.state.collectAsState()

    var step by remember { mutableStateOf(Step.EMAIL) }
    var email by remember { mutableStateOf(state.loginEmail) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var devCode by remember { mutableStateOf<String?>(null) }
    var cooldown by remember { mutableIntStateOf(0) }
    var doneText by remember { mutableStateOf("") }

    // 60 秒重发倒计时
    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    fun send() {
        if (busy) return
        keyboard?.hide()
        scope.launch {
            busy = true
            error = null
            License.sendCode(email)
                .onSuccess {
                    devCode = it.devCode
                    step = Step.CODE
                    cooldown = 60
                    code = ""
                }
                .onFailure { error = it.message }
            busy = false
        }
    }

    fun confirm() {
        if (busy) return
        keyboard?.hide()
        scope.launch {
            busy = true
            error = null
            License.verifyCode(context, email, code)
                .onSuccess {
                    val action = if (mode == AccountMode.BIND) {
                        License.bindEmail(context)
                    } else {
                        License.restoreByEmail(context)
                    }
                    action
                        .onSuccess { mail ->
                            doneText = if (mode == AccountMode.BIND) {
                                "已绑定 $mail\n以后换手机或重装，用这个邮箱就能把次数找回来。"
                            } else {
                                "已找回，剩余 ${License.state.value.remaining} 次\n这台设备已经接上原来的额度。"
                            }
                            step = Step.DONE
                        }
                        .onFailure { error = it.message }
                }
                .onFailure { error = it.message }
            busy = false
        }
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
        IconButton(onClick = if (step == Step.DONE) onDone else onBack, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            when {
                mode == AccountMode.BIND && step != Step.DONE -> "绑定邮箱"
                mode == AccountMode.RESTORE && step != Step.DONE -> "用邮箱找回"
                else -> "完成"
            },
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Ink,
            letterSpacing = (-0.4).sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                step == Step.DONE -> "这一步是可选操作，你也可以随时退出。"
                mode == AccountMode.BIND ->
                    "绑定后，换手机或重装 App 都能用这个邮箱把剩余次数找回来，不消耗换绑次数。\n不绑定也能继续用，只是换设备要靠卡密本身。"
                else ->
                    "输入购买时绑定的邮箱，把这台设备接上原来的额度。\n只要还有剩余次数和有效期，就能找回来。"
            },
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = InkSecondary
        )

        Spacer(Modifier.height(24.dp))

        when (step) {
            Step.EMAIL -> {
                MailField(
                    value = email,
                    enabled = !busy,
                    onValueChange = {
                        email = it.trim()
                        error = null
                    }
                )

                error?.let { ErrLine(it) }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { send() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    enabled = email.contains("@") && email.contains(".") && !busy
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("发送中", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("获取验证码", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Step.CODE -> {
                Text(
                    "验证码已发送至 $email",
                    fontSize = 13.sp,
                    color = InkSecondary
                )
                Spacer(Modifier.height(14.dp))

                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.filter(Char::isDigit).take(6)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("6 位验证码", color = InkTertiary, fontSize = 16.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrandBlue,
                        unfocusedBorderColor = Hairline,
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White
                    )
                )

                if (devCode != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "开发模式（服务端未配置 SMTP）：验证码 $devCode",
                        fontSize = 12.sp,
                        color = BrandBlue,
                        lineHeight = 18.sp
                    )
                }

                error?.let { ErrLine(it) }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { confirm() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    enabled = code.length == 6 && !busy
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("处理中", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            if (mode == AccountMode.BIND) "确认绑定" else "找回我的额度",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = { send() },
                        enabled = cooldown == 0 && !busy
                    ) {
                        Text(
                            if (cooldown > 0) "${cooldown}s 后可重新发送" else "重新发送验证码",
                            fontSize = 12.5.sp,
                            color = if (cooldown > 0) InkTertiary else BrandBlue
                        )
                    }
                }
            }

            Step.DONE -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Success,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        doneText,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = Ink,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(28.dp))

                Button(
                    onClick = onDone,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Text("完成", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun MailField(value: String, enabled: Boolean, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("你常用的邮箱", color = InkTertiary, fontSize = 15.sp) },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BrandBlue,
            unfocusedBorderColor = Hairline,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White
        )
    )
}

@Composable
private fun ErrLine(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(text, fontSize = 12.5.sp, color = Danger, lineHeight = 18.sp)
}
