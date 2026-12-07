package com.locator.hook;

import android.location.Location;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.telephony.TelephonyManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/**
 * 定位注入模块。
 *
 * 三层改写，对齐 FakeLoc / 竞品思路：
 *  1. 位置层：Location 的经纬度 getter 全局改写（兜底一切回调）
 *  2. 标记层：isFromMockProvider / isMock 恒 false
 *  3. 网络定位层：掐断 WiFi 扫描与基站信息，逼 SDK 退回系统定位
 *
 * 坐标从 /sdcard/locator_target.conf 读，格式 `lat,lon`（GCJ-02）。
 * 读不到时用默认值（北京天安门）。
 */
public class LocationHook implements IXposedHookLoadPackage {

    private static final String TAG = "LocatorHook";

    /**
     * 配置候选路径，按顺序探测。
     *
     * 沙盒会把目标 App 的 `/sdcard` 重定向到虚拟目录，直接读 /sdcard 可能拿到空文件。
     * 所以同时探测几个不会被重定向的位置，谁先读到用谁。
     */
    private static final String[] CONF_PATHS = {
            "/sdcard/locator_target.conf",
            "/storage/emulated/0/locator_target.conf",
            "/data/data/top.niunaijun.blackboxa64/files/locator_target.conf",
    };
    /** App 改坐标时发的广播。文件名那套在沙盒里读不到，这是唯一可靠的通道 */
    private static final String ACTION_SET_TARGET = "com.locator.app.SET_TARGET";

    private static final String LOG_PATH = "/sdcard/locator_hook.log";

    /** 作用目标：大众点评。后续加钉钉/企微只需往这里补包名 */
    private static final String[] TARGETS = {"com.dianping.v1"};

    /**
     * BlackBox 的虚拟 PackageManager 会把大众点评的 launcher 解析成
     * com.dianping.userreach.common.HPActivity（推送模块的过渡页），
     * 它自己 finish() 后不会跳主页，表现就是"点了没反应"。
     * 真正的入口是 .NovaMainActivity（系统 resolve-activity 可验证）。
     */
    private static final String DP_PKG = "com.dianping.v1";
    private static final String DP_WRONG = "com.dianping.userreach.common.HPActivity";
    private static final String DP_REAL = "com.dianping.v1.NovaMainActivity";

    private static volatile double sLat = 39.908722;
    private static volatile double sLon = 116.397499;
    private static volatile boolean sLoaded = false;

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if (!isTarget(lp.packageName)) return;

        loadConfig();
        log("attach pkg=" + lp.packageName + " target=" + sLat + "," + sLon);

        hookLocationGetters(lp.classLoader);
        hookLocationManager(lp.classLoader);
        hookMockFlags(lp.classLoader);
        hookNetworkFingerprint(lp.classLoader);
        hookLauncherBounce(lp.classLoader);
        hookConfigReceiver(lp.classLoader);

        log("hooks installed");
    }

    private static boolean isTarget(String pkg) {
        if (pkg == null) return false;
        for (String t : TARGETS) if (t.equals(pkg)) return true;
        return false;
    }

    // ---------------- 1. 位置层 ----------------

    private void hookLocationGetters(ClassLoader cl) {
        // 兜底：无论 Location 对象从哪来（getLastKnownLocation / listener 回调 / SDK 内部构造），
        // 读经纬度都返回目标值
        safeHook("Location.getLatitude", () ->
                XposedHelpers.findAndHookMethod(Location.class, "getLatitude", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        p.setResult(sLat);
                    }
                }));

        safeHook("Location.getLongitude", () ->
                XposedHelpers.findAndHookMethod(Location.class, "getLongitude", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        p.setResult(sLon);
                    }
                }));
    }

    private void hookLocationManager(ClassLoader cl) {
        safeHook("getLastKnownLocation", () ->
                XposedHelpers.findAndHookMethod(LocationManager.class,
                        "getLastKnownLocation", String.class, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                Location orig = (Location) p.getResult();
                                p.setResult(fake(orig));
                                log("getLastKnownLocation provider=" + p.args[0] + " -> " + sLat + "," + sLon);
                            }
                        }));

        // API 30+ 的异步取点
        if (Build.VERSION.SDK_INT >= 30) {
            safeHook("getCurrentLocation", () ->
                    XposedHelpers.findAndHookMethod(LocationManager.class, "getCurrentLocation",
                            String.class, android.os.CancellationSignal.class,
                            java.util.concurrent.Executor.class, java.util.function.Consumer.class,
                            new XC_MethodHook() {
                                @Override
                                protected void afterHookedMethod(MethodHookParam p) {
                                    log("getCurrentLocation called");
                                }
                            }));
        }
    }

    // ---------------- 2. 标记层 ----------------

    private void hookMockFlags(ClassLoader cl) {
        safeHook("isFromMockProvider", () ->
                XposedHelpers.findAndHookMethod(Location.class, "isFromMockProvider",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                p.setResult(false);
                            }
                        }));

        // Android 12 新增
        safeHook("isMock", () ->
                XposedHelpers.findAndHookMethod(Location.class, "isMock",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                p.setResult(false);
                            }
                        }));
    }

    // ---------------- 3. 网络定位层 ----------------

    private void hookNetworkFingerprint(ClassLoader cl) {
        // WiFi 扫描列表置空：SDK 无法用 BSSID 指纹反查真实位置，只能退回系统定位
        safeHook("WifiManager.getScanResults", () ->
                XposedHelpers.findAndHookMethod(WifiManager.class, "getScanResults",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                if (p.getResult() == null) return;
                                p.setResult(new ArrayList<ScanResult>());
                                logOnce("wifi scan cleared");
                            }
                        }));

        // 基站信息置空
        safeHook("TelephonyManager.getAllCellInfo", () ->
                XposedHelpers.findAndHookMethod(TelephonyManager.class, "getAllCellInfo",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                if (p.getResult() == null) return;
                                p.setResult(null);
                                logOnce("cell info cleared");
                            }
                        }));
    }

    // ---------------- 4. 启动入口纠偏 ----------------

    /**
     * BlackBox 把点评的 launcher 解析成 HPActivity，它 finish 后不会跳主页。
     * 在目标进程内拦截：HPActivity 一创建就转去 NovaMainActivity。
     * 纯 Java hook，不依赖宿主进程，也不需要改 BlackBox 源码。
     */
    private void hookLauncherBounce(ClassLoader cl) {
        safeHook("HPActivity bounce", () ->
                XposedHelpers.findAndHookMethod(DP_WRONG, cl, "onCreate", Bundle.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                final android.app.Activity act = (android.app.Activity) p.thisObject;
                                act.runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        new android.os.Handler(android.os.Looper.getMainLooper())
                                                .postDelayed(new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        try {
                                                            android.content.Intent i =
                                                                    new android.content.Intent(android.content.Intent.ACTION_MAIN);
                                                            i.setClassName(DP_PKG, DP_REAL);
                                                            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                                                            act.startActivity(i);
                                                            log("bounce -> " + DP_REAL);
                                                            act.finish();
                                                        } catch (Throwable t) {
                                                            log("bounce failed: " + t);
                                                        }
                                                    }
                                                }, 300);
                                    }
                                });
                            }
                        }));
    }

    // ---------------- 5. 配置通道 ----------------

    /**
     * 沙盒把目标 App 的文件访问整体重定向到了虚拟目录，
     * 实测 Java File 与 Runtime.exec 都读不到 /sdcard 上的真实文件（exists 恒 false）。
     * 所以改用广播：App 改坐标时发一条，这里更新内存值，目标 App 不需要重启。
     */
    private void hookConfigReceiver(ClassLoader cl) {
        safeHook("config receiver", () ->
                XposedHelpers.findAndHookMethod(
                        android.app.Instrumentation.class, "callApplicationOnCreate",
                        android.app.Application.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                Object arg = p.args == null || p.args.length == 0 ? null : p.args[0];
                                if (!(arg instanceof android.app.Application)) return;
                                android.app.Application app = (android.app.Application) arg;
                                try {
                                    android.content.IntentFilter f =
                                            new android.content.IntentFilter(ACTION_SET_TARGET);
                                    app.registerReceiver(new android.content.BroadcastReceiver() {
                                        @Override
                                        public void onReceive(android.content.Context c,
                                                              android.content.Intent i) {
                                            if (i == null) return;
                                            double la = i.getDoubleExtra("lat", Double.NaN);
                                            double lo = i.getDoubleExtra("lon", Double.NaN);
                                            if (Double.isNaN(la) || Double.isNaN(lo)) return;
                                            if (Math.abs(la) > 90 || Math.abs(lo) > 180) return;
                                            sLat = la;
                                            sLon = lo;
                                            // 广播到达即视为已初始化，避免后续被文件探测覆盖
                                            sLoaded = true;
                                            log("broadcast -> " + la + "," + lo);
                                        }
                                    }, f);
                                    log("config receiver registered");
                                } catch (Throwable t) {
                                    log("receiver fail: " + t);
                                }
                            }
                        }));
    }

    // ---------------- 工具 ----------------

    /** 造一个干净 Location：改坐标 + 补齐 SDK 会校验的字段 */
    private static Location fake(Location src) {
        Location l = (src == null) ? new Location(LocationManager.GPS_PROVIDER) : new Location(src);
        l.setLatitude(sLat);
        l.setLongitude(sLon);
        l.setAccuracy(5.0f);
        l.setAltitude(35.0);
        l.setSpeed(0.4f);
        l.setBearing(195.7f);
        l.setTime(System.currentTimeMillis());
        if (Build.VERSION.SDK_INT >= 17) {
            l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        }
        // 高德/腾讯/美团 SDK 会检查卫星数，缺失则判为伪造直接丢弃
        Bundle b = new Bundle();
        b.putInt("satellites", 12);
        l.setExtras(b);
        return l;
    }

    private static void loadConfig() {
        if (sLoaded) return;
        synchronized (LocationHook.class) {
            if (sLoaded) return;
            for (String path : CONF_PATHS) {
                // Java File API 在沙盒里被重定向，全部 exists=false，所以先试 shell
                String line = readViaShell(path);
                if (line == null) {
                    line = readViaFile(path);
                }
                if (line == null) continue;
                String[] parts = line.trim().split("[,\\s]+");
                if (parts.length < 2) continue;
                try {
                    double la = Double.parseDouble(parts[0]);
                    double lo = Double.parseDouble(parts[1]);
                    if (Math.abs(la) <= 90 && Math.abs(lo) <= 180) {
                        sLat = la;
                        sLon = lo;
                        sLoaded = true;
                        log("config loaded from " + path + " -> " + la + "," + lo);
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
            sLoaded = true;
            log("no config readable, fallback " + sLat + "," + sLon);
        }
    }

    /** 走 shell 读。沙盒重定向的是 Java 层路径映射，exec 有时能绕过 */
    private static String readViaShell(String path) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"sh", "-c", "cat " + path});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = r.readLine();
            r.close();
            p.waitFor();
            if (line != null && !line.isBlank()) {
                log("shell read ok " + path);
                return line;
            }
        } catch (Throwable t) {
            log("shell read fail " + path + ": " + t);
        } finally {
            if (p != null) p.destroy();
        }
        return null;
    }

    private static String readViaFile(String path) {
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return null;
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line = r.readLine();
            r.close();
            return line;
        } catch (Throwable t) {
            return null;
        }
    }

    private interface HookTask {
        void run() throws Throwable;
    }

    private static void safeHook(String name, HookTask task) {
        try {
            task.run();
        } catch (Throwable t) {
            log("hook FAILED " + name + ": " + t);
        }
    }

    private static final List<String> sLoggedOnce = new ArrayList<>();

    private static void logOnce(String msg) {
        synchronized (sLoggedOnce) {
            if (sLoggedOnce.contains(msg)) return;
            sLoggedOnce.add(msg);
        }
        log(msg);
    }

    private static void log(String msg) {
        String line = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                + " [" + TAG + "] " + msg;
        try {
            XposedBridge.log(line);
        } catch (Throwable ignored) {
        }
        // 同时落文件，方便 adb 之外也能复盘（沙盒进程拿得到 /sdcard 写权限时）
        try {
            FileOutputStream fos = new FileOutputStream(LOG_PATH, true);
            fos.write((line + "\n").getBytes());
            fos.close();
        } catch (Throwable ignored) {
        }
    }
}
