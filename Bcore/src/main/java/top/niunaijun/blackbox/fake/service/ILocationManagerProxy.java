package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import black.android.location.BRILocationListener;
import black.android.location.BRILocationManagerStub;
import black.android.location.provider.BRProviderProperties;
import black.android.location.provider.ProviderProperties;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;


public class ILocationManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocationManagerProxy";

    public ILocationManagerProxy() {
        super(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILocationManagerStub.get().asInterface(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCATION_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {

        MethodParameterUtils.replaceFirstAppPkg(args);
        
        
        String packageName = BActivityThread.getAppPackageName();
        if (packageName != null && packageName.equals("com.google.android.gms")) {
            
            if (method.getName().equals("getLastLocation") || 
                method.getName().equals("getLastKnownLocation") ||
                method.getName().equals("requestLocationUpdates")) {
                Log.w(TAG, "Blocking location request from Google Play Services to prevent crash");
                return null;
            }
        }
        
        return super.invoke(proxy, method, args);
    }

    @ProxyMethod("registerGnssStatusCallback")
    public static class RegisterGnssStatusCallback extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            return true;
        }
    }

    @ProxyMethod("getLastLocation")
    public static class GetLastLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                Location fake = fakeLocationOrNull("getLastLocation");
                if (fake != null) return fake;
            }
            
            
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied, returning null for getLastLocation");
                    return null;
                }
                throw e;
            }
        }
    }

    @ProxyMethod("getLastKnownLocation")
    public static class GetLastKnownLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                Location fake = fakeLocationOrNull("getLastKnownLocation");
                if (fake != null) return fake;
            }
            
            
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied, returning null for getLastKnownLocation");
                    return null;
                }
                throw e;
            }
        }
    }

    /**
     * 一次性取点（Android 11+ 的 getCurrentLocation，美团/高德 SDK 常用）。
     * 直接回一次虚拟坐标，避免它落到真实 provider 上等超时。
     */
    @ProxyMethod("getCurrentLocation")
    public static class GetCurrentLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                IInterface listener = RequestLocationUpdates.findLocationListener(args);
                Location fake = fakeLocationOrNull("getCurrentLocation");
                if (listener != null && fake != null) {
                    try {
                        BRILocationListener.get(listener).onLocationChanged(fake);
                        Slog.d("LocatorLoc", "getCurrentLocation pkg="
                                + BActivityThread.getAppPackageName() + " -> "
                                + fake.getLatitude() + "," + fake.getLongitude());
                        return 0;
                    } catch (Throwable e) {
                        Slog.w(TAG, "getCurrentLocation deliver failed: " + e.getMessage());
                    }
                }
            }
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied for getCurrentLocation, returning");
                    return null;
                }
                throw e;
            }
        }
    }

    /**
     * 取当前包生效的虚拟坐标。配置为空时返回 null（退回真实通道），
     * 并把结果打到 LocatorLoc —— 这是 README 里约定的验证入口。
     */
    private static Location fakeLocationOrNull(String methodName) {
        BLocation location = BLocationManager.get().getLocation(
                BActivityThread.getUserId(), BActivityThread.getAppPackageName());
        if (location == null || location.isEmpty()) {
            Slog.d("LocatorLoc", methodName + " pkg=" + BActivityThread.getAppPackageName() + " -> null");
            return null;
        }
        Slog.d("LocatorLoc", methodName + " pkg=" + BActivityThread.getAppPackageName()
                + " -> " + location.getLatitude() + "," + location.getLongitude());
        return location.convert2SystemLocation();
    }

    // ---------------- 进程内回推，避免依赖 :black 的跨进程回调 ----------------

    private static Handler sPollHandler;
    private static final Map<IBinder, Runnable> sPollers = new ConcurrentHashMap<>();

    private static synchronized Handler pollHandler() {
        if (sPollHandler == null) {
            HandlerThread thread = new HandlerThread("LocatorLocDelivery");
            thread.start();
            sPollHandler = new Handler(thread.getLooper());
        }
        return sPollHandler;
    }

    /** 立刻回一次坐标 + 之后 1Hz 轮询，路线模式也能持续更新 */
    private static void startLocalDelivery(IInterface listener) {
        final IBinder binder = listener.asBinder();
        final String pkg = BActivityThread.getAppPackageName();
        final Location first = fakeLocationOrNull("requestLocationUpdates");
        if (first != null) {
            try {
                BRILocationListener.get(listener).onLocationChanged(first);
                Slog.d("LocatorLoc", "deliver(immediate) pkg=" + pkg
                        + " -> " + first.getLatitude() + "," + first.getLongitude());
            } catch (Throwable e) {
                Slog.w(TAG, "immediate deliver failed: " + e.getMessage());
            }
        }
        if (sPollers.containsKey(binder)) return;
        Runnable poller = new Runnable() {
            @Override
            public void run() {
                if (!binder.pingBinder()) {
                    sPollers.remove(binder);
                    return;
                }
                BLocation location = BLocationManager.get().getLocation(
                        BActivityThread.getUserId(), pkg);
                if (location != null && !location.isEmpty()) {
                    try {
                        BRILocationListener.get(listener)
                                .onLocationChanged(location.convert2SystemLocation());
                    } catch (Throwable ignored) {
                    }
                }
                pollHandler().postDelayed(this, 1000);
            }
        };
        sPollers.put(binder, poller);
        pollHandler().postDelayed(poller, 1000);
    }

    private static void stopLocalDelivery(Object listener) {
        if (!(listener instanceof IInterface)) return;
        IBinder binder = ((IInterface) listener).asBinder();
        Runnable poller = sPollers.remove(binder);
        if (poller != null && sPollHandler != null) {
            sPollHandler.removeCallbacks(poller);
        }
    }

    @ProxyMethod("requestLocationUpdates")
    public static class RequestLocationUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // 不同 AIDL 版本里 listener 的位置不一样：
                // Android 12+ 是 (provider, minTime, minDistance, listener, pkg, tag)，
                // 老版本 / LocationRequest 重载是 (request, listener, pkg, tag)。
                // 按描述符扫参数，避免只认 args[1] 把主流 App 的请求漏掉。
                IInterface listener = findLocationListener(args);
                if (listener != null) {
                    Slog.d("LocatorLoc", "requestLocationUpdates pkg="
                            + BActivityThread.getAppPackageName() + " -> fake");
                    BLocationManager.get().requestLocationUpdates(listener.asBinder());
                    startLocalDelivery(listener);
                    return 0;
                }
                for (Object arg : args) {
                    if (arg instanceof android.app.PendingIntent) {
                        Slog.w(TAG, "PendingIntent location request 暂未注入，pkg="
                                + BActivityThread.getAppPackageName());
                        break;
                    }
                }
                StringBuilder types = new StringBuilder();
                for (Object arg : args) {
                    types.append(arg == null ? "null" : arg.getClass().getSimpleName()).append(',');
                }
                Slog.d("LocatorLoc", "requestLocationUpdates 未找到 listener, args=" + types
                        + " pkg=" + BActivityThread.getAppPackageName());
            }
            
            
            try {
                return method.invoke(who, args);
            } catch (Exception e) {
                if (e.getCause() instanceof SecurityException) {
                    Log.w(TAG, "Location permission denied for requestLocationUpdates, returning 0");
                    return 0;
                }
                throw e;
            }
        }

        static IInterface findLocationListener(Object[] args) {
            for (Object arg : args) {
                if (!(arg instanceof IInterface)) continue;
                IBinder binder = ((IInterface) arg).asBinder();
                try {
                    String descriptor = binder.getInterfaceDescriptor();
                    if ("android.location.ILocationListener".equals(descriptor)) {
                        return (IInterface) arg;
                    }
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    @ProxyMethod("removeUpdates")
    public static class RemoveUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // listener 可能不在 args[0]（Android 12+ 带 packageName/attributionTag），扫一遍更稳
            for (Object arg : args) {
                if (!(arg instanceof IInterface)) continue;
                IBinder binder = ((IInterface) arg).asBinder();
                try {
                    if (!"android.location.ILocationListener".equals(binder.getInterfaceDescriptor())) {
                        continue;
                    }
                } catch (Throwable ignored) {
                    continue;
                }
                IInterface listener = (IInterface) arg;
                BLocationManager.get().removeUpdates(listener.asBinder());
                stopLocalDelivery(listener);
                return 0;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderProperties")
    public static class GetProviderProperties extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object providerProperties = method.invoke(who, args);
            if (BLocationManager.isFakeLocationEnable()) {
                BRProviderProperties.get(providerProperties)._set_mHasNetworkRequirement(false);
                if (BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName()) == null) {
                    BRProviderProperties.get(providerProperties)._set_mHasCellRequirement(false);
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("removeGpsStatusListener")
    public static class RemoveGpsStatusListener extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            
            return 0;
        }
    }

    @ProxyMethod("getBestProvider")
    public static class GetBestProvider extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return LocationManager.GPS_PROVIDER;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllProviders")
    public static class GetAllProviders extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Slog.d("LocatorLoc", "getAllProviders pkg=" + BActivityThread.getAppPackageName());
            return Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER);
        }
    }

    @ProxyMethod("isProviderEnabledForUser")
    public static class isProviderEnabledForUser extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String provider = (String) args[0];
            if (BLocationManager.isFakeLocationEnable()) {
                // 只认 gps 时，高德/点评这类 SDK 会判定「定位服务未开启」直接不发起请求。
                // 三个通道既然都被接管，就都报可用。
                boolean enabled = Objects.equals(provider, LocationManager.GPS_PROVIDER)
                        || Objects.equals(provider, LocationManager.NETWORK_PROVIDER)
                        || Objects.equals(provider, "fused")
                        || Objects.equals(provider, "passive");
                Slog.d("LocatorLoc", "isProviderEnabled " + provider + " -> " + enabled
                        + " pkg=" + BActivityThread.getAppPackageName());
                return enabled;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isLocationEnabledForUser")
    public static class IsLocationEnabledForUser extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                Slog.d("LocatorLoc", "isLocationEnabled -> true pkg=" + BActivityThread.getAppPackageName());
                return true;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("setExtraLocationControllerPackageEnabled")
    public static class setExtraLocationControllerPackageEnabled extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }
}
