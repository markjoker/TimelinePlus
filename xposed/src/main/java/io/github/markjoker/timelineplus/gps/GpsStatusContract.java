package io.github.markjoker.timelineplus.gps;

/**
 * 设置页（模块 app 进程）和 GMS 进程之间的状态广播协议。
 *
 * 设置页发 {@link #ACTION_QUERY}（限定 GMS 包名），GMS 进程回 {@link #ACTION_STATUS}
 * （限定模块包名），状态放在 extras 里。只在页面打开时轮询，模块 app 不需要定位权限，
 * 坐标也只发给模块自己。
 */
public final class GpsStatusContract {
    public static final String MODULE_PACKAGE = "io.github.markjoker.timelineplus";
    public static final String GMS_PACKAGE = "com.google.android.gms";

    public static final String ACTION_QUERY = "io.github.markjoker.timelineplus.action.GPS_STATUS_QUERY";
    public static final String ACTION_STATUS = "io.github.markjoker.timelineplus.action.GPS_STATUS";
    /** GMS 进程内部的分轮闹钟，不导出。 */
    static final String ACTION_ALARM = "io.github.markjoker.timelineplus.action.GPS_ALARM";

    /** 协议版本，字段有不兼容变化时加一。 */
    public static final int VERSION = 1;

    public static final String STATE_OFF = "off";
    public static final String STATE_WAITING = "waiting";
    public static final String STATE_SEARCHING = "searching";
    public static final String STATE_IMPROVING = "improving";
    public static final String STATE_STILL = "still";
    public static final String STATE_CONTINUOUS = "continuous";

    public static final String RESULT_NONE = "none";
    public static final String RESULT_ACCEPTED = "accepted";
    /** 重试时间内没等到卫星定位，本轮只有系统辅助位置。 */
    public static final String RESULT_ASSISTED = "assisted";
    public static final String RESULT_INACCURATE = "inaccurate";
    public static final String RESULT_TIMEOUT = "timeout";
    public static final String RESULT_ERROR = "error";

    // 时长都是"距回复时刻"的毫秒数，避免两个进程的时钟换算。-1 表示没有。
    public static final String EXTRA_VERSION = "version";
    public static final String EXTRA_SETTINGS = "settings";
    public static final String EXTRA_LIVE_SETTINGS = "live_settings";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_STATE_AGE_MS = "state_age_ms";
    public static final String EXTRA_HEARTBEAT = "heartbeat";
    /** GPS 开着时，本轮（或常开这一段）已经开了多久。 */
    public static final String EXTRA_CYCLE_AGE_MS = "cycle_age_ms";
    public static final String EXTRA_LAST_RESULT = "last_result";
    public static final String EXTRA_SESSION_MS = "session_ms";
    public static final String EXTRA_CYCLES = "cycles";
    public static final String EXTRA_FIXES = "fixes";
    public static final String EXTRA_ACCEPTED = "accepted";
    public static final String EXTRA_ASSISTED = "assisted";
    public static final String EXTRA_INACCURATE = "inaccurate";
    public static final String EXTRA_TIMEOUTS = "timeouts";
    public static final String EXTRA_GPS_ON_MS = "gps_on_ms";
    public static final String EXTRA_DISTANCE_M = "distance_m";
    public static final String EXTRA_TTFF_MS = "ttff_ms";
    public static final String EXTRA_NEXT_MS = "next_ms";
    public static final String EXTRA_HAS_FIX = "has_fix";
    /** 最近一次定位是卫星定位（false 表示系统先送出的辅助位置）。 */
    public static final String EXTRA_FIX_SATELLITES = "fix_satellites";
    public static final String EXTRA_FIX_AGE_MS = "fix_age_ms";
    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LNG = "lng";
    /** 以下浮点值为 NaN 表示该定位没有这一项。 */
    public static final String EXTRA_ACCURACY = "accuracy";
    /** 海拔：只有卫星定位才有；优先平均海平面高度，否则 WGS-84 椭球高度。 */
    public static final String EXTRA_ALTITUDE = "altitude";
    public static final String EXTRA_SPEED = "speed";
    public static final String EXTRA_BEARING = "bearing";
    /** 最近一轮（或当前这一轮）里的最大可见卫星数和最大参与定位卫星数。 */
    public static final String EXTRA_SATS_VIEW = "sats_view";
    public static final String EXTRA_SATS_USED = "sats_used";
    public static final String EXTRA_MOTION_SENSOR = "motion_sensor";
    public static final String EXTRA_MOTION_AGE_MS = "motion_age_ms";
    public static final String EXTRA_EXACT_ALARM = "exact_alarm";
    public static final String EXTRA_PROVIDER_ENABLED = "provider_enabled";
    /** 正在累加的 15 分钟格子：开始时间（UTC 秒）、距离、GPS 开启时长（含正在开着的部分）。 */
    public static final String EXTRA_BUCKET_START = "bucket_start";
    public static final String EXTRA_BUCKET_DISTANCE_M = "bucket_distance_m";
    public static final String EXTRA_BUCKET_GPS_ON_MS = "bucket_gps_on_ms";
    /** 还没交给模块 app 保存的格子数。 */
    public static final String EXTRA_HISTORY_PENDING = "history_pending";

    private GpsStatusContract() {
    }
}
