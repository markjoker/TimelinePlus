package io.github.markjoker.timelineplus.recorder;


/** 轨迹记录设置的取值校验（不依赖 Android），方便单元测试。 */
public final class GpsTrackingPolicy {
    private GpsTrackingPolicy() {
    }

    public static int clampInterval(int seconds) {
        return clamp(seconds, RecorderPrefs.MIN_GPS_INTERVAL_SECONDS,
                RecorderPrefs.MAX_GPS_INTERVAL_SECONDS);
    }

    public static int clampAccuracy(int meters) {
        return clamp(meters, 0, RecorderPrefs.MAX_GPS_ACCURACY_METERS);
    }

    public static int clampRetry(int seconds) {
        return clamp(seconds, 0, RecorderPrefs.MAX_GPS_RETRY_SECONDS);
    }

    public static int clampTimeout(int seconds) {
        return clamp(seconds, 0, RecorderPrefs.MAX_GPS_TIMEOUT_SECONDS);
    }

    public static int clampHeartbeat(int minutes) {
        return clamp(minutes, 0, RecorderPrefs.MAX_GPS_HEARTBEAT_MINUTES);
    }

    public static int clampTrackDistance(int meters) {
        return clamp(meters, 0, RecorderPrefs.MAX_GPS_TRACK_DISTANCE_METERS);
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
