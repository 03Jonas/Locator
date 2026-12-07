package top.niunaijun.blackbox.utils.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;

import black.android.content.pm.BRParceledListSlice;

public class ParceledListSliceCompat {

	public static boolean isReturnParceledListSlice(Method method) {
		return method != null && method.getReturnType() == BRParceledListSlice.getRealClass();
	}

	public static boolean isParceledListSlice(Object obj) {
		return obj != null && obj.getClass() == BRParceledListSlice.getRealClass();
	}

	public static Object create(List<?> list) {
		Object slice = BRParceledListSlice.get()._new(list);
		if (slice != null) {
			return slice;
		} else {
			slice = BRParceledListSlice.get()._new();
		}
		for (Object item : list) {
			BRParceledListSlice.get(slice).append(item);
		}
		BRParceledListSlice.get(slice).setLastSlice(true);
		return slice;
	}

	/**
	 * 按方法声明返回类型装箱。
	 *
	 * Android 15 的 Wi-Fi 服务用的是 modules-utils 里的
	 * {@code com.android.wifi.x.com.android.modules.utils.ParceledListSlice}，
	 * 和 android.content.pm 下那个不是同一个类，必须按返回类型动态构造，
	 * 否则调用方会报 "Couldn't convert result of type ArrayList"。
	 */
	public static Object createLike(Class<?> returnType, List<?> list) {
		if (returnType == null || List.class.isAssignableFrom(returnType)) {
			return list;
		}
		try {
			Constructor<?> constructor = returnType.getDeclaredConstructor(List.class);
			constructor.setAccessible(true);
			return constructor.newInstance(list);
		} catch (Throwable ignored) {
		}
		try {
			Constructor<?> constructor = returnType.getDeclaredConstructor();
			constructor.setAccessible(true);
			Object slice = constructor.newInstance();
			Method append = returnType.getMethod("append", Object.class);
			Method setLastSlice = returnType.getMethod("setLastSlice", boolean.class);
			append.setAccessible(true);
			setLastSlice.setAccessible(true);
			for (Object item : list) {
				append.invoke(slice, item);
			}
			setLastSlice.invoke(slice, true);
			return slice;
		} catch (Throwable ignored) {
		}
		return list;
	}
}
