package top.niunaijun.blackbox.utils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 美团系 App（点评 / 美团）路由框架 Arbiter 的兼容补丁。
 *
 * <p>背景：Arbiter 的页面跳转会在 intent 里带一个 {@code intentKey}，
 * 由 {@code com.sankuai.meituan.router.h.b()} 校验：
 * <pre>
 *   TextUtils.equals(e.b(context), intent.getStringExtra("intentKey"))
 * </pre>
 * {@code e.b()} 的值存在 CIPStorage（美团的多进程共享存储）里，读不到就现场生成一个
 * UUID 再写回。沙盒里目标 App 的多个子进程看不到同一份存储，于是发送方和接收方各算
 * 各的，校验永远不相等，{@code ArbiterLoadingActivity} 校验失败后直接 finish ——
 * 表现就是「点任何入口都闪一下回到首页」。
 *
 * <p>做法：在目标进程创建 Application 之前，把这个缓存字段钉成固定值。
 * 字段非空时 {@code e.b()} 会直接返回它，不再去读写共享存储，
 * 所有进程拿到的值因此天然一致，校验通过。
 *
 * <p>只对美团系包生效，其它 App 直接跳过。
 */
public final class RouterCompat {

    private static final String TAG = "RouterCompat";

    /** 缓存 key 的类：com.sankuai.meituan.router.e */
    private static final String CACHE_CLASS = "com.sankuai.meituan.router.e";

    /** 钉住的值。内容不重要，只要各进程一致即可 */
    private static final String PINNED_KEY = "blackbox-shared-router-key";

    private RouterCompat() {
    }

    public static void pinRouterKey(String packageName, ClassLoader classLoader) {
        if (packageName == null || classLoader == null) {
            return;
        }
        if (!isMeituanFamilyInternal(packageName)) {
            return;
        }
        try {
            Class<?> cacheClass = Class.forName(CACHE_CLASS, false, classLoader);
            // 该字段是 public static volatile String；不按混淆后的名字匹配，
            // 避免 App 升级后字段名变化导致补丁失效
            Field target = null;
            for (Field field : cacheClass.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (Modifier.isStatic(mod)
                        && Modifier.isVolatile(mod)
                        && field.getType() == String.class) {
                    target = field;
                    break;
                }
            }
            if (target == null) {
                Slog.w(TAG, "router cache field not found in " + packageName);
                return;
            }
            target.setAccessible(true);
            target.set(null, PINNED_KEY);
            Slog.d(TAG, "router key pinned for " + packageName + ", field=" + target.getName());
        } catch (ClassNotFoundException e) {
            // 没有 Arbiter 的版本，正常现象，不刷日志
        } catch (Throwable t) {
            Slog.w(TAG, "pin router key failed for " + packageName + ": " + t);
        }
    }

    private static boolean isMeituanFamilyInternal(String pkg) {
        return pkg.startsWith("com.dianping")
                || pkg.startsWith("com.sankuai")
                || pkg.startsWith("com.meituan");
    }

    public static boolean isMeituanFamily(String pkg) {
        return pkg != null && isMeituanFamilyInternal(pkg);
    }

    /**
     * 补上路由校验字段。
     *
     * <p>沙盒里美团路由构造的 intent 没带 {@code intentKey}（走的是内部跳转分支），
     * 占位页 {@code ArbiterLoadingActivity} 一进 onCreate 就校验失败并 finish。
     * 进程已被 {@link #pinRouterKey} 钉成固定值，这里补同样的值即可让校验通过。
     */
    public static void ensureRouterKey(android.content.Intent intent) {
        if (intent == null) {
            return;
        }
        android.os.Bundle extras = intent.getExtras();
        if (extras == null || extras.containsKey("intentKey")) {
            return;
        }
        extras.putString("intentKey", PINNED_KEY);
        Slog.d(TAG, "intentKey injected");
    }
}
