package top.niunaijun.blackbox.fake.service;

import android.telephony.CellIdentityGsm;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellSignalStrengthGsm;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import black.android.telephony.BRCellIdentityGsm;
import black.android.telephony.BRCellInfoGsm;
import black.android.telephony.BRCellSignalStrengthGsm;
import top.niunaijun.blackbox.entity.location.BCell;

/**
 * 把沙盒里的 BCell 预设翻译成系统真正能接受的 CellInfo。
 *
 * 上游 Bcore 的 ITelephonyManagerProxy 直接返回 List&lt;BCell&gt;，而
 * TelephonyManager.getAllCellInfo 的签名是 List&lt;CellInfo&gt;，调用方一遍历就
 * ClassCastException。这里全部构造 android.telephony.CellInfoGsm，
 * 并用 black-reflection 填隐藏字段（公开构造器在 Android 15 上是 package-private）。
 */
public final class CellInfoFaker {

    private static final String TAG = "CellInfoFaker";

    private CellInfoFaker() {
    }

    public static List<CellInfo> buildAll(List<BCell> cells) {
        List<CellInfo> result = new ArrayList<>();
        if (cells == null) {
            return result;
        }
        for (BCell cell : cells) {
            CellInfoGsm info = build(cell);
            if (info != null) {
                result.add(info);
            }
        }
        return result;
    }

    public static CellInfoGsm build(BCell cell) {
        if (cell == null) {
            return null;
        }
        try {
            CellInfoGsm info = BRCellInfoGsm.get()._new();
            CellIdentityGsm identity = buildIdentity(cell);
            if (identity == null) {
                return null;
            }
            BRCellInfoGsm.get(info)._set_mCellIdentityGsm(identity);
            CellSignalStrengthGsm strength = buildStrength(cell);
            if (strength != null) {
                BRCellInfoGsm.get(info)._set_mCellSignalStrengthGsm(strength);
            }
            // 注册态：部分 App 只认 isRegistered()==true 的小区
            setField(info, "mRegistered", Boolean.TRUE);
            return info;
        } catch (Throwable e) {
            Log.w(TAG, "build CellInfoGsm failed", e);
            return null;
        }
    }

    public static CellIdentityGsm buildIdentity(BCell cell) {
        if (cell == null) {
            return null;
        }
        try {
            CellIdentityGsm identity = BRCellIdentityGsm.get()._new();
            // Android 11+ 的 MCC/MNC 是 String 且字段名随版本变化：
            // 旧版 mMcc/mMnc，Android 13+ 多为 mMccStr/mMncStr，按字段真实类型写
            setIntOrString(identity, "mMcc", cell.MCC);
            setIntOrString(identity, "mMnc", cell.MNC);
            setIntOrString(identity, "mMccStr", cell.MCC);
            setIntOrString(identity, "mMncStr", cell.MNC);
            setInt(identity, "mLac", cell.LAC);
            setInt(identity, "mCid", cell.CID);
            setInt(identity, "mArfcn", 45);
            setInt(identity, "mBsic", 0);
            return identity;
        } catch (Throwable e) {
            Log.w(TAG, "build CellIdentityGsm failed", e);
            return null;
        }
    }

    /**
     * 没有任何基站预设时返回的空身份。
     *
     * TelephonyManager.getCellLocation() 在 Android 13+ 上直接对返回值调用
     * asCellLocation()，返回 null 会触发 NPE。真实设备无卡时也是给一个空
     * CellIdentity，而不是 null。
     */
    public static CellIdentityGsm emptyIdentity() {
        try {
            return BRCellIdentityGsm.get()._new();
        } catch (Throwable e) {
            Log.w(TAG, "build empty CellIdentityGsm failed", e);
            return null;
        }
    }

    private static CellSignalStrengthGsm buildStrength(BCell cell) {
        try {
            CellSignalStrengthGsm strength = BRCellSignalStrengthGsm.get()._new();
            // 不同 ROM 的字段名不一样：老版 mSignalStrength（dBm），Android 11+ 是 mRssi。
            // 填不上不影响身份信息，异常直接忽略。
            setInt(strength, "mSignalStrength", -75);
            setInt(strength, "mRssi", -75);
            setInt(strength, "mTa", 0);
            setInt(strength, "mBitErrorRate", 0);
            return strength;
        } catch (Throwable e) {
            Log.w(TAG, "build CellSignalStrengthGsm failed", e);
            return null;
        }
    }

    private static Field findField(Object target, String name) {
        Class<?> clazz = target.getClass();
        while (clazz != null && clazz != Object.class) {
            try {
                return clazz.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            }
        }
        return null;
    }

    private static void setField(Object target, String name, Object value) {
        Field field = findField(target, name);
        if (field == null) {
            return;
        }
        try {
            field.setAccessible(true);
            field.set(target, value);
        } catch (Throwable e) {
            Log.w(TAG, "set field " + name + " failed: " + e);
        }
    }

    private static void setInt(Object target, String name, int value) {
        Field field = findField(target, name);
        if (field == null) {
            return;
        }
        try {
            field.setAccessible(true);
            if (field.getType() == int.class) {
                field.setInt(target, value);
            } else {
                field.set(target, value);
            }
        } catch (Throwable e) {
            Log.w(TAG, "set int field " + name + " failed: " + e);
        }
    }

    private static void setIntOrString(Object target, String name, int value) {
        Field field = findField(target, name);
        if (field == null) {
            return;
        }
        try {
            field.setAccessible(true);
            if (field.getType() == String.class) {
                field.set(target, String.valueOf(value));
            } else if (field.getType() == int.class) {
                field.setInt(target, value);
            } else {
                field.set(target, value);
            }
        } catch (Throwable e) {
            Log.w(TAG, "set int/string field " + name + " failed: " + e);
        }
    }
}
