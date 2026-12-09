package top.niunaijun.blackbox.fake.frameworks;

import android.os.IBinder;
import android.os.RemoteException;

import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.location.BLocationManagerService;
import top.niunaijun.blackbox.core.system.location.IBLocationManagerService;
import top.niunaijun.blackbox.entity.location.BCell;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.entity.location.BWifi;


public class BLocationManager extends BlackManager<IBLocationManagerService> {
    private static final BLocationManager sLocationManager = new BLocationManager();

    public static final int CLOSE_MODE = 0;
    public static final int GLOBAL_MODE = 1;
    public static final int OWN_MODE = 2;

    public static BLocationManager get() {
        return sLocationManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.LOCATION_MANAGER;
    }

    public static boolean isFakeLocationEnable() {
        int pattern = get().getPattern(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
        top.niunaijun.blackbox.utils.Slog.d("BLocationManager", "isFakeLocationEnable pkg="
                + BActivityThread.getAppPackageName() + " userId=" + BActivityThread.getUserId()
                + " pattern=" + pattern);
        return pattern != CLOSE_MODE;
    }

    public static void disableFakeLocation(int userId,String pkg){
        get().setPattern(userId,pkg,CLOSE_MODE);
    }

    public void setPattern(int userId, String pkg, int pattern) {
        try {
            getService().setPattern(userId, pkg, pattern);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public int getPattern(int userId, String pkg) {
        try {
            int pattern = getService().getPattern(userId, pkg);
            if (pattern != CLOSE_MODE) {
                return pattern;
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        // 次要进程可能持有空的本地服务实例，退回读同一份配置文件
        try {
            BLocationManagerService.get().reloadIfChanged();
            return BLocationManagerService.get().getPattern(userId, pkg);
        } catch (Throwable e) {
            return CLOSE_MODE;
        }
    }

    public void setCell(int userId, String pkg, BCell cell) {
        try {
            getService().setCell(userId, pkg, cell);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setAllCell(int userId, String pkg, List<BCell> cells) {
        try {
            getService().setAllCell(userId, pkg, cells);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public List<BCell> getNeighboringCell(int userId, String pkg) {
        try {
            return getService().getNeighboringCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getGlobalNeighboringCell() {
        try {
            return getService().getGlobalNeighboringCell();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public void setNeighboringCell(int userId, String pkg, List<BCell> cells) {
        try {
            getService().setNeighboringCell(userId, pkg, cells);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setGlobalCell(BCell cell) {
        try {
            getService().setGlobalCell(cell);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setGlobalAllCell(List<BCell> cells) {
        try {
            getService().setGlobalAllCell(cells);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setGlobalNeighboringCell(List<BCell> cells) {
        try {
            getService().setGlobalNeighboringCell(cells);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public BCell getCell(int userId, String pkg) {
        try {
            return getService().getCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getAllCell(int userId, String pkg) {
        try {
            return getService().getAllCell(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public BCell getGlobalCell() {
        try {
            return getService().getGlobalCell();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getGlobalAllCell() {
        try {
            return getService().getGlobalAllCell();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public void setWifi(int userId, String pkg, BWifi wifi) {
        try {
            getService().setWifi(userId, pkg, wifi);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setAllWifi(int userId, String pkg, List<BWifi> wifis) {
        try {
            getService().setAllWifi(userId, pkg, wifis);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public BWifi getWifi(int userId, String pkg) {
        try {
            return getService().getWifi(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BWifi> getAllWifi(int userId, String pkg) {
        try {
            return getService().getAllWifi(userId, pkg);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public void setGlobalWifi(BWifi wifi) {
        try {
            getService().setGlobalWifi(wifi);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void setGlobalAllWifi(List<BWifi> wifis) {
        try {
            getService().setGlobalAllWifi(wifis);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public BWifi getGlobalWifi() {
        try {
            return getService().getGlobalWifi();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BWifi> getGlobalAllWifi() {
        try {
            return getService().getGlobalAllWifi();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public void setLocation(int userId, String pkg, BLocation location) {
        try {
            getService().setLocation(userId, pkg, location);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public BLocation getLocation(int userId, String pkg) {
        try {
            BLocation location = getService().getLocation(userId, pkg);
            if (location != null) {
                return location;
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        try {
            BLocationManagerService.get().reloadIfChanged();
            return BLocationManagerService.get().getLocation(userId, pkg);
        } catch (Throwable e) {
            return null;
        }
    }

    public void setGlobalLocation(BLocation location) {
        try {
            getService().setGlobalLocation(location);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public BLocation getGlobalLocation() {
        try {
            return getService().getGlobalLocation();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public void requestLocationUpdates(IBinder listener) {
        try {
            getService().requestLocationUpdates(listener, BActivityThread.getAppPackageName(), BActivityThread.getUserId());
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void removeUpdates(IBinder listener) {
        try {
            getService().removeUpdates(listener);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }
}
