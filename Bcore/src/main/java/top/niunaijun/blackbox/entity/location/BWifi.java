package top.niunaijun.blackbox.entity.location;

import android.os.Parcel;
import android.os.Parcelable;

/**
 * 沙盒内要呈现给目标 App 的 Wi-Fi 热点。
 *
 * 只保留定位反查真正会用到的字段：SSID/BSSID 决定"这是哪个热点"，
 * level/frequency 决定扫描结果看起来是否合理。capabilities 用最常见的
 * WPA2 组合，避免出现空加密方式这种一眼假的数据。
 */
public class BWifi implements Parcelable {

    public String ssid = "";
    public String bssid = "";
    public String capabilities = "[WPA2-PSK-CCMP][ESS]";
    /** dBm，常见范围 -30 ~ -90 */
    public int level = -48;
    /** MHz，2.4G 常用 2437（6 信道），5G 常用 5180 */
    public int frequency = 2437;
    /** 微秒级时间戳；0 表示由 fake 层在返回时补当前时间 */
    public long timestamp = 0L;

    public BWifi() {
    }

    public BWifi(String ssid, String bssid) {
        this.ssid = ssid;
        this.bssid = bssid;
    }

    public BWifi(String ssid, String bssid, int level, int frequency) {
        this.ssid = ssid;
        this.bssid = bssid;
        this.level = level;
        this.frequency = frequency;
    }

    protected BWifi(Parcel in) {
        this.ssid = in.readString();
        this.bssid = in.readString();
        this.capabilities = in.readString();
        this.level = in.readInt();
        this.frequency = in.readInt();
        this.timestamp = in.readLong();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(this.ssid);
        dest.writeString(this.bssid);
        dest.writeString(this.capabilities);
        dest.writeInt(this.level);
        dest.writeInt(this.frequency);
        dest.writeLong(this.timestamp);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Creator<BWifi> CREATOR = new Creator<BWifi>() {
        @Override
        public BWifi createFromParcel(Parcel source) {
            return new BWifi(source);
        }

        @Override
        public BWifi[] newArray(int size) {
            return new BWifi[size];
        }
    };

    @Override
    public String toString() {
        return "BWifi{" +
                "ssid='" + ssid + '\'' +
                ", bssid='" + bssid + '\'' +
                ", level=" + level +
                ", frequency=" + frequency +
                '}';
    }
}
