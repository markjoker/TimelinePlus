package io.github.markjoker.timelineplus.recorder;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 轨迹记录的设置：键名、默认值和取值范围。存在应用自己的 SharedPreferences 里，
 * 不依赖 Xposed 框架，模块没启用时也能记录。
 *
 * 键名沿用以前存在 Remote Preferences 时的名字，升级时由 {@link #migrateFrom} 原样搬过来。
 */
public final class RecorderPrefs {
    public static final String PREFS_NAME = "recorder";
    /** 已经从旧的 Remote Preferences 搬过设置。 */
    static final String KEY_MIGRATED = "migrated_from_remote";


    /** 总开关：记录服务在应用自己的前台服务里分轮请求 GPS，默认关闭。 */
    public static final String KEY_GPS_TRACKING = "gps_tracking";
    public static final boolean DEFAULT_GPS_TRACKING = false;

    /**
     * 每轮定位结束后等多久开始下一轮（秒）。
     * Google 时间轴的定位请求最小间隔是 15 秒，更短的定位它也不会多收，所以下限取 15。
     */
    public static final String KEY_GPS_INTERVAL_SECONDS = "gps_interval_seconds";
    public static final int DEFAULT_GPS_INTERVAL_SECONDS = 30;
    public static final int MIN_GPS_INTERVAL_SECONDS = 15;
    public static final int MAX_GPS_INTERVAL_SECONDS = 3600;
    /** 设置页的快捷选项。 */
    public static final int[] GPS_INTERVAL_PRESETS = {15, 30, 60, 120, 300};

    /** 两次定位之间保持 GPS 开启（不分轮，持续请求），默认关闭。 */
    public static final String KEY_GPS_KEEP_FIX = "gps_keep_fix";
    public static final boolean DEFAULT_GPS_KEEP_FIX = false;

    /** 精度要求（米）：拿到不差于这个精度的卫星定位就结束本轮。0 表示不要求，第一个卫星定位即结束。 */
    public static final String KEY_GPS_ACCURACY_METERS = "gps_accuracy_meters";
    public static final int DEFAULT_GPS_ACCURACY_METERS = 40;
    public static final int MAX_GPS_ACCURACY_METERS = 500;

    /**
     * 精度重试时间（秒）：拿到第一个定位（含小米先送出的辅助位置）后，最多再等多久等达标的卫星定位。
     * 实测户外首次卫星定位中位数 3 秒、90% 在 9 秒内，默认 15 秒；0 表示辅助位置一到就结束本轮。
     */
    public static final String KEY_GPS_RETRY_SECONDS = "gps_retry_seconds";
    public static final int DEFAULT_GPS_RETRY_SECONDS = 15;
    public static final int MAX_GPS_RETRY_SECONDS = 300;

    /** 单轮超时（秒）：从开 GPS 算起，超过就放弃本轮。0 表示不限。 */
    public static final String KEY_GPS_TIMEOUT_SECONDS = "gps_timeout_seconds";
    public static final int DEFAULT_GPS_TIMEOUT_SECONDS = 60;
    public static final int MAX_GPS_TIMEOUT_SECONDS = 600;

    /**
     * 只在检测到显著移动时定位（系统的 significant motion 传感器），默认开启：
     * 静止时时间轴不加路线点，开着 GPS 只会耗电。设备没有这个传感器时自动失效，照常定位。
     */
    public static final String KEY_GPS_ONLY_WHEN_MOVING = "gps_only_when_moving";
    public static final boolean DEFAULT_GPS_ONLY_WHEN_MOVING = true;

    /** 静止时的心跳间隔（分钟）：静止期间每隔这么久仍定位一次。0 表示关闭。 */
    public static final String KEY_GPS_HEARTBEAT_MINUTES = "gps_heartbeat_minutes";
    public static final int DEFAULT_GPS_HEARTBEAT_MINUTES = 0;
    public static final int MAX_GPS_HEARTBEAT_MINUTES = 1440;

    /**
     * 轨迹点的记录距离（米）：离上一个记录点不到这么远就不记新点。
     * 实际阈值不小于本点的精度，避免静止时的漂移被记成移动。0 表示只按精度过滤。
     */
    public static final String KEY_GPS_TRACK_DISTANCE_METERS = "gps_track_distance_meters";
    public static final int DEFAULT_GPS_TRACK_DISTANCE_METERS = 10;
    public static final int MAX_GPS_TRACK_DISTANCE_METERS = 1000;

    /**
     * 活动识别（Google Play 服务）：默认开，只在有 Google Play 服务、给了「身体活动」权限时真正生效，
     * 见 {@link ActivityTracker}。不在 GPS_KEYS 里：恢复默认设置不动它。
     */
    public static final String KEY_ACTIVITY_RECOGNITION = "activity_recognition";
    public static final boolean DEFAULT_ACTIVITY_RECOGNITION = true;

    /** GPS 打点的全部键，恢复默认设置时逐个删除。 */
    public static final String[] GPS_KEYS = {
            KEY_GPS_INTERVAL_SECONDS, KEY_GPS_KEEP_FIX, KEY_GPS_ACCURACY_METERS,
            KEY_GPS_RETRY_SECONDS, KEY_GPS_TIMEOUT_SECONDS, KEY_GPS_ONLY_WHEN_MOVING,
            KEY_GPS_HEARTBEAT_MINUTES, KEY_GPS_TRACK_DISTANCE_METERS,
    };

    private RecorderPrefs() {
    }

    public static SharedPreferences get(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * 以前的版本把这些设置存在框架的 Remote Preferences 里（GMS 进程读取）。
     * 第一次拿到旧设置时原样搬过来，只搬一次；搬过之后以本地为准。
     * 返回是否搬了。
     */
    public static boolean migrateFrom(SharedPreferences old, SharedPreferences local) {
        if (old == null || local.getBoolean(KEY_MIGRATED, false)) return false;
        SharedPreferences.Editor e = local.edit();
        copy(old, e, KEY_GPS_TRACKING);
        for (String key : GPS_KEYS) copy(old, e, key);
        e.putBoolean(KEY_MIGRATED, true).apply();
        return true;
    }

    private static void copy(SharedPreferences from, SharedPreferences.Editor to, String key) {
        Object v;
        try {
            v = from.getAll().get(key);
        } catch (RuntimeException ex) {
            return;
        }
        if (v instanceof Boolean) to.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) to.putInt(key, (Integer) v);
    }
}
