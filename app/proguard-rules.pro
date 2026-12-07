# MapLibre 的 OkHttp 客户端由 MapNetwork.install() 反射式挂到 native 层，
# R8 会把这条链优化掉，表现是 release 包地图只剩底色、瓦片一条都不请求。
-keep class org.maplibre.** { *; }
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-dontwarn org.maplibre.**
-dontwarn okhttp3.**

# Room
-keep class com.locator.app.data.db.** { *; }

# JS bridge
-keepclassmembers class com.locator.app.ui.map.MapBridge {
    public *;
}

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---------------------------------------------------------------- 沙盒内核
# android-mirror 生成的镜像类是按「系统类的全限定名」去反射查找的
# （例如拿 android.app.ActivityThread 的镜像 black.android.app.ActivityThread），
# 类名一旦被 R8 改写，运行时全部找不到，表现为沙盒一启动就崩，且日志里看不出原因。
-keep class black.** { *; }
-dontwarn black.**

# 内核对自身的 ProxyActivity / DaemonService / Stub 组件同样按类名反射加载
-keep class top.niunaijun.** { *; }
-keepnames class top.niunaijun.blackbox.proxy.** { *; }
-dontwarn top.niunaijun.**

# pine 是 native inline hook，方法签名与 JNI 符号必须原样保留
-keep class top.canyie.pine.** { *; }
-dontwarn top.canyie.**

-keepclasseswithmembernames class * {
    native <methods>;
}

# Bcore 里大量用到反射读写字段，泛型签名与注解不能丢
-keepattributes Signature, Exceptions, EnclosingMethod

