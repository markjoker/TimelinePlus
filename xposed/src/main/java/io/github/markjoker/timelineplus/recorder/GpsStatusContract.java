package io.github.markjoker.timelineplus.recorder;

/**
 * 记录服务的状态：{@link Recorder#queryStatus} 把状态放进一个 Intent 的 extras 交给设置页。
 * 只在进程内传递，不发广播。
 */
public final class GpsStatusContract {

    public static final String ACTION_STATUS = "io.github.markjoker.timelineplus.action.GPS_STATUS";
    /** 记录服务内部的分轮闹钟，不导出。 */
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

    // 时长都是"距生成时刻"的毫秒数，设置页按收到的时刻折算。-1 表示没有。
    public static final String EXTRA_VERSION = "version";
    public static final String EXTRA_SETTINGS = "settings";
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
    /** 本次运行存下的轨迹点数。 */
    public static final String EXTRA_POINTS_RECORDED = "points_recorded";

    private GpsStatusContract() {
    }
}
