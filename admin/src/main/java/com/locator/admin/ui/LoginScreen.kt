package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.data.Api
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import kotlinx.coroutines.launch

/**
 * 登录页：服务器地址 + 管理密码。
 *
 * 地址单独可改，是因为后台要能在内网、公网、测试机三种环境之间切；
 * 把地址硬编码进包里，换一次服务器就得重新发版。
 */
@Composable
fun LoginScreen(onLoggedIn: (usingDefaultPassword: Boolean) -> Unit) {
    var baseUrl by remember { mutableStateOf(Api.baseUrl) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var okHint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy) return
        if (password.isBlank()) {
            error = "请输入管理密码"
            return
        }
        error = null
        okHint = null
        busy = true
        scope.launch {
            try {
                Api.setBaseUrl(baseUrl)
                val r = Api.login(password)
                busy = false
                onLoggedIn(r.usingDefaultPassword)
            } catch (e: Exception) {
                busy = false
                error = e.message ?: "登录失败"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(64.dp))

        Box(
            modifier = Modifier
                .size(52.dp)
                .background(BrandBlue, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Key, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "Locator 授权后台",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Ink,
            letterSpacing = (-0.4).sp
        )
        Spacer(Modifier.height(6.dp))
        Text("卡密生成 · 套餐配置 · 用量看板", fontSize = 13.sp, color = InkTertiary)

        Spacer(Modifier.height(34.dp))

        AdminField(
            label = "服务器地址",
            value = baseUrl,
            onValueChange = { baseUrl = it },
            placeholder = "license.example.com:8443"
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "填服务器 IP 和端口即可，不用带 http:// 或 /v1",
            fontSize = 11.5.sp,
            color = InkTertiary
        )

        Spacer(Modifier.height(18.dp))

        AdminField(
            label = "管理密码",
            value = password,
            onValueChange = { password = it },
            placeholder = "请输入管理密码",
            secret = !showPassword,
            trailing = {
                Icon(
                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    null,
                    tint = InkTertiary,
                    modifier = Modifier
                        .size(20.dp)
                        .clickableNoRipple { showPassword = !showPassword }
                )
            }
        )

        if (error != null) {
            Spacer(Modifier.height(14.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = DangerSoft) {
                Text(
                    error!!,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    fontSize = 12.5.sp,
                    color = Danger,
                    lineHeight = 18.sp
                )
            }
        }
        if (okHint != null) {
            Spacer(Modifier.height(14.dp))
            Text(okHint!!, fontSize = 12.5.sp, color = Success)
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { submit() },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
            enabled = !busy
        ) {
            if (busy) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(19.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else {
                Text("登 录", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BrandBlueSoft, RoundedCornerShape(12.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("i", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
            Text(
                "这个 App 能发卡、改套餐、删卡密，等同于收银台。请只在自己的手机上登录，不要把密码发给他人。",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = InkSecondary
            )
        }

        Spacer(Modifier.height(40.dp))
    }
}
