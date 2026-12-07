@echo off
REM 本机命令行构建脚本：绕开 Studio，直接出 APK
REM 为什么需要它：Studio 2026.2 自带 JBR 25，而 AGP 8.7.3 / Gradle 8.9 最高支持 JDK 22

setlocal
set "JAVA_HOME=C:\dev\tools\jdk-17.0.21.1+2"
set "ANDROID_HOME=C:\Android\Sdk"
set "PATH=%JAVA_HOME%\bin;%ANDROID_HOME%\platform-tools;%PATH%"

cd /d "%~dp0.."

if /i "%1"=="release" (
    call gradlew.bat assembleRelease
) else (
    call gradlew.bat assembleDebug
)

if errorlevel 1 (
    echo.
    echo [FAILED] 构建失败，看上方报错
    exit /b 1
)

echo.
echo [OK] 产物：
dir /b app\build\outputs\apk\debug\*.apk 2>nul
dir /b app\build\outputs\apk\release\*.apk 2>nul
endlocal
