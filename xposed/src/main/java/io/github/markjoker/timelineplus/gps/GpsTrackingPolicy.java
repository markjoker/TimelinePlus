package io.github.markjoker.timelineplus.gps;

import io.github.markjoker.timelineplus.ModuleSettings;

/** GPS 打点的进程判断和取值校验（不依赖 Android / Xposed），方便单元测试。 */
public final class GpsTrackingPolicy {
    static final String GMS_MAIN_PROCESS = "com.google.android.gms";
    /** 与 android.os.UserHandle.PER_USER_RANGE 相同。 */
    private static final int PER_USER_RANGE = 100000;

    private GpsTrackingPolicy() {
    }

    /**
     * 只在主用户（user 0）的 GMS 主进程里运行。GMS 的融合定位和时间轴都在这个进程；
     * 小米双开空间（user 999）也有一份 GMS，没必要再开一路 GPS。
     */
    public static boolean shouldRunIn(String processName, int uid) {
        return GMS_MAIN_PROCESS.equals(processName) && uid / PER_USER_RANGE == 0;
    }

    public static int clampInterval(int seconds) {
        return clamp(seconds, ModuleSettings.MIN_GPS_INTERVAL_SECONDS,
                ModuleSettings.MAX_GPS_INTERVAL_SECONDS);
    }

    public static int clampAccuracy(int meters) {
        return clamp(meters, 0, ModuleSettings.MAX_GPS_ACCURACY_METERS);
    }

    public static int clampRetry(int seconds) {
        return clamp(seconds, 0, ModuleSettings.MAX_GPS_RETRY_SECONDS);
    }

    public static int clampTimeout(int seconds) {
        return clamp(seconds, 0, ModuleSettings.MAX_GPS_TIMEOUT_SECONDS);
    }

    public static int clampHeartbeat(int minutes) {
        return clamp(minutes, 0, ModuleSettings.MAX_GPS_HEARTBEAT_MINUTES);
    }

    public static int clampTrackDistance(int meters) {
        return clamp(meters, 0, ModuleSettings.MAX_GPS_TRACK_DISTANCE_METERS);
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
