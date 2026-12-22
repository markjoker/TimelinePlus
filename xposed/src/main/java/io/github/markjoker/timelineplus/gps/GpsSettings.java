package io.github.markjoker.timelineplus.gps;

import android.content.SharedPreferences;

import io.github.markjoker.timelineplus.ModuleSettings;

/**
 * GPS 打点设置的一次快照。读取时套上默认值和取值范围，读不到或类型不对也不会抛异常，
 * 设置页和 GMS 进程用同一套规则，结果一致。
 */
public final class GpsSettings {
    public final boolean enabled;
    public final int intervalSeconds;
    public final boolean keepFix;
    public final int accuracyMeters;
    public final int retrySeconds;
    public final int timeoutSeconds;
    public final boolean onlyWhenMoving;
    public final int heartbeatMinutes;
    /** 轨迹点的记录距离（米），见 {@link TrackFilter}。 */
    public final int trackDistanceMeters;

    GpsSettings(boolean enabled, int intervalSeconds, boolean keepFix, int accuracyMeters,
                int retrySeconds, int timeoutSeconds, boolean onlyWhenMoving, int heartbeatMinutes,
                int trackDistanceMeters) {
        this.enabled = enabled;
        this.intervalSeconds = GpsTrackingPolicy.clampInterval(intervalSeconds);
        this.keepFix = keepFix;
        this.accuracyMeters = GpsTrackingPolicy.clampAccuracy(accuracyMeters);
        this.retrySeconds = GpsTrackingPolicy.clampRetry(retrySeconds);
        this.timeoutSeconds = GpsTrackingPolicy.clampTimeout(timeoutSeconds);
        this.onlyWhenMoving = onlyWhenMoving;
        this.heartbeatMinutes = GpsTrackingPolicy.clampHeartbeat(heartbeatMinutes);
        this.trackDistanceMeters = GpsTrackingPolicy.clampTrackDistance(trackDistanceMeters);
    }

    public static GpsSettings defaults() {
        return new GpsSettings(ModuleSettings.DEFAULT_GPS_TRACKING,
                ModuleSettings.DEFAULT_GPS_INTERVAL_SECONDS,
                ModuleSettings.DEFAULT_GPS_KEEP_FIX,
                ModuleSettings.DEFAULT_GPS_ACCURACY_METERS,
                ModuleSettings.DEFAULT_GPS_RETRY_SECONDS,
                ModuleSettings.DEFAULT_GPS_TIMEOUT_SECONDS,
                ModuleSettings.DEFAULT_GPS_ONLY_WHEN_MOVING,
                ModuleSettings.DEFAULT_GPS_HEARTBEAT_MINUTES,
                ModuleSettings.DEFAULT_GPS_TRACK_DISTANCE_METERS);
    }

    /** prefs 为 null（框架不可用）时返回默认值。 */
    public static GpsSettings read(SharedPreferences prefs) {
        GpsSettings d = defaults();
        if (prefs == null) return d;
        return new GpsSettings(
                getBoolean(prefs, ModuleSettings.KEY_GPS_TRACKING, d.enabled),
                getInt(prefs, ModuleSettings.KEY_GPS_INTERVAL_SECONDS, d.intervalSeconds),
                getBoolean(prefs, ModuleSettings.KEY_GPS_KEEP_FIX, d.keepFix),
                getInt(prefs, ModuleSettings.KEY_GPS_ACCURACY_METERS, d.accuracyMeters),
                getInt(prefs, ModuleSettings.KEY_GPS_RETRY_SECONDS, d.retrySeconds),
                getInt(prefs, ModuleSettings.KEY_GPS_TIMEOUT_SECONDS, d.timeoutSeconds),
                getBoolean(prefs, ModuleSettings.KEY_GPS_ONLY_WHEN_MOVING, d.onlyWhenMoving),
                getInt(prefs, ModuleSettings.KEY_GPS_HEARTBEAT_MINUTES, d.heartbeatMinutes),
                getInt(prefs, ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, d.trackDistanceMeters));
    }

    /**
     * 设置的紧凑文本，GMS 进程在状态里回传，设置页拿它和自己读到的比对，
     * 不一致说明设置变化没有推送到 GMS。
     */
    public String signature() {
        return (enabled ? 1 : 0) + "|" + intervalSeconds + "|" + (keepFix ? 1 : 0) + "|"
                + accuracyMeters + "|" + retrySeconds + "|" + timeoutSeconds + "|"
                + (onlyWhenMoving ? 1 : 0) + "|" + heartbeatMinutes + "|" + trackDistanceMeters;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof GpsSettings && signature().equals(((GpsSettings) o).signature());
    }

    @Override
    public int hashCode() {
        return signature().hashCode();
    }

    private static boolean getBoolean(SharedPreferences prefs, String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static int getInt(SharedPreferences prefs, String key, int def) {
        try {
            return prefs.getInt(key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }
}
