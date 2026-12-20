@echo off
REM 装到当前连接的设备并启动
REM
REM 关于服务端地址：debug 包用的是编译时探测到的开发机局域网 IP，
REM 手机通过 WiFi 直连，不需要 adb reverse，也不再怕 adb server 重启。
REM 如果自动探测的 IP 不对（多网卡 / 虚拟机网卡），在 local.properties 里加一行：
REM     server.host=192.168.x.x
REM 然后重新编译即可。
REM
REM 仍然保留 reverse 作为兜底：万一手机没连同一个 WiFi，手动跑一次
REM     adb reverse tcp:8787 tcp:8787
REM 再把 App 的服务地址当成 127.0.0.1 用是不行的（base 已写死局域网 IP），
REM 这种情况请改用 server.host=127.0.0.1 重新编译。
setlocal
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Java\jdk-17"
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"

cd /d "%~dp0.."

"%ADB%" devices
echo.
echo 正在安装...
"%ADB%" install -r app\build\outputs\apk\debug\app-debug.apk
if errorlevel 1 (
    echo [FAILED] 安装失败：检查手机是否开启 USB 调试、是否弹窗授权
    exit /b 1
)

echo.
echo 启动 App...
"%ADB%" shell am start -n com.locator.app.debug/com.locator.app.MainActivity

echo.
echo 提示：搜索和卡密依赖电脑上的 node 服务（端口 8787）。
echo       手机需与电脑在同一 WiFi，且服务已用 node src\index.js 启动。
endlocal
