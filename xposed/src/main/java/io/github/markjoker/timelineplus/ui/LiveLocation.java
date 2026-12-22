package io.github.markjoker.timelineplus.ui;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.content.ContextCompat;

/**
 * 轨迹页地图上的实时位置：只在地图看得见时每秒请求一次 GPS，像 Google 地图那样让蓝点跟着走。
 *
 * 和记录服务的分轮请求互相独立：这里拿到的定位只用来画蓝点，不写进轨迹，也不影响记录服务的
 * 分轮和精度判断。系统同样会把这些 GPS 定位送给 Google Play 服务的被动监听者，看地图期间
 * Google 时间轴的路线点会更密，不会更少。只用 GPS_PROVIDER，和记录服务一致。
 *
 * 没有精确定位权限时什么都不做（权限在设置页打开轨迹记录时申请）。回调在主线程。
 */
final class LiveLocation {
    interface Listener {
        void onLiveLocation(Location location);
    }

    private static final String TAG = "TimelinePlus";
    private static final long INTERVAL_MS = 1000;

    private final Context context;
    private final LocationManager manager;
    private final Listener listener;
    private boolean running;
    private Location last;

    private final LocationListener callback = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            last = location;
            listener.onLiveLocation(location);
        }

        // 下面三个在旧系统上是抽象方法，必须实现
        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
        }

        @Override
        public void onProviderDisabled(String provider) {
        }
    };

    LiveLocation(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        manager = (LocationManager) this.context.getSystemService(Context.LOCATION_SERVICE);
    }

    void start() {
        if (running || manager == null) return;
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0f, callback,
                    Looper.getMainLooper());
            running = true;
        } catch (SecurityException | IllegalArgumentException e) {
            Log.w(TAG, "live location: request GPS failed", e);
        }
    }

    void stop() {
        if (!running) return;
        try {
            manager.removeUpdates(callback);
        } catch (RuntimeException e) {
            Log.w(TAG, "live location: remove updates failed", e);
        }
        running = false;
    }

    /** 最近一次实时定位；没有时为 null。 */
    Location last() {
        return last;
    }

    /** 定位距现在多久（毫秒），按单调时钟算。 */
    static long ageMillis(Location l) {
        return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000L;
    }
}
