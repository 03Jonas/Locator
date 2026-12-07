package com.locator.admin

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.locator.admin.core.Prefs
import com.locator.admin.data.Api
import com.locator.admin.ui.AdminRoot
import com.locator.admin.ui.LoginScreen
import com.locator.admin.ui.theme.LocatorAdminTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        Prefs.init(this)
        Api.load()

        val main = Handler(Looper.getMainLooper())
        var forceLogout: (() -> Unit)? = null
        // 服务端 token 12 小时过期，任何请求 401 都直接回登录页，
        // 否则用户会看到一堆「登录已失效」的错误框却不知道该怎么办
        Api.onUnauthorized = {
            main.post { forceLogout?.invoke() }
        }

        setContent {
            LocatorAdminTheme {
                var loggedIn by remember { mutableStateOf(Api.hasToken()) }
                forceLogout = {
                    if (loggedIn) {
                        Api.logout()
                        loggedIn = false
                    }
                }

                if (loggedIn) {
                    AdminRoot(onLoggedOut = { loggedIn = false })
                } else {
                    LoginScreen(onLoggedIn = { loggedIn = true })
                }
            }
        }
    }
}
