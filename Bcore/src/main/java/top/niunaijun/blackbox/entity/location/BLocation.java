
package top.niunaijun.blackbox.entity.location;

import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;


public class BLocation implements Parcelable {

    private double mLatitude = 0.0;
    private double mLongitude = 0.0;
    private double mAltitude = 0.0f;
    private float mSpeed = 0.0f;
    private float mBearing = 0.0f;
    private float mAccuracy = 0.0f;





    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeDouble(this.mLatitude);
        dest.writeDouble(this.mLongitude);
        dest.writeDouble(this.mAltitude);
        dest.writeFloat(this.mSpeed);
        dest.writeFloat(this.mBearing);
        dest.writeFloat(this.mAccuracy);
    }

    public double getLatitude() {
        return mLatitude;
    }

    public double getLongitude() {
        return mLongitude;
    }

    public double getAltitude() {
        return mAltitude;
    }

    public float getSpeed() {
        return mSpeed;
    }

    public float getBearing() {
        return mBearing;
    }

    public float getAccuracy() {
        return mAccuracy;
    }

    public void setAltitude(double altitude) {
        this.mAltitude = altitude;
    }

    public void setSpeed(float speed) {
        this.mSpeed = speed;
    }

    public void setBearing(float bearing) {
        this.mBearing = bearing;
    }

    public void setAccuracy(float accuracy) {
        this.mAccuracy = accuracy;
    }

    /** 一次性写入运动学字段，供路线播放 / 摇杆下发 */
    public void setMotion(float speed, float bearing, float accuracy) {
        this.mSpeed = speed;
        this.mBearing = bearing;
        this.mAccuracy = accuracy;
    }

    public BLocation() {
    }

    public BLocation(double latitude, double mLongitude) {
        this.mLatitude = latitude;
        this.mLongitude = mLongitude;
    }

    public BLocation(Parcel in) {
        this.mLatitude = in.readDouble();
        this.mLongitude = in.readDouble();
        this.mAltitude = in.readDouble();
        this.mAccuracy = in.readFloat();
        this.mSpeed = in.readFloat();
        this.mBearing = in.readFloat();
    }

    public boolean isEmpty() {
        return mLatitude == 0 && mLongitude == 0;
    }

    public static final Parcelable.Creator<BLocation> CREATOR = new Parcelable.Creator<BLocation>() {
        @Override
        public BLocation createFromParcel(Parcel source) {
            return new BLocation(source);
        }

        @Override
        public BLocation[] newArray(int size) {
            return new BLocation[size];
        }
    };

    @Override
    public String toString() {
        return "BLocation{" +
                "latitude: " + mLatitude +
                ", longitude: " + mLongitude +
                ", altitude: " + mAltitude +
                ", speed: " + mSpeed +
                ", bearing: " + mBearing +
                ", accuracy: " + mAccuracy +
                '}';
    }

    public Location convert2SystemLocation() {
        Location location = new Location(LocationManager.GPS_PROVIDER);
        location.setLatitude(mLatitude);
        location.setLongitude(mLongitude);
        location.setAltitude(mAltitude != 0 ? mAltitude : 32.0);
        location.setSpeed(mSpeed);
        location.setBearing(mBearing);
        location.setAccuracy(mAccuracy > 0 ? mAccuracy : 8f);
        location.setTime(System.currentTimeMillis());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        }
        Bundle extraBundle = new Bundle();
        // 高德/百度/腾讯 SDK 会把缺少卫星数的 GPS 结果判为伪造并直接丢弃，
        // 这几个 key 是国内定位 SDK 实际读取的名字，全部给上。
        int satelliteCount = 12;
        extraBundle.putInt("satellites", satelliteCount);
        extraBundle.putInt("satellitesvalue", satelliteCount);
        extraBundle.putInt("gps_satellites", satelliteCount);
        extraBundle.putFloat("gpsAccuracy", location.getAccuracy());
        location.setExtras(extraBundle);
        return location;
    }
}
