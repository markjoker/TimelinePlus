package io.github.markjoker.timelineplus.history;

/**
 * 移动历史：记录服务（{@code recorder.Recorder}）直接写入，设置页直接读取，都在本应用进程里。
 *
 * - points：轨迹点，永久保留。地图、每日移动图和导入导出都用它。
 * - buckets：旧版本按 15 分钟一格存的距离和 GPS 开启时长，没有坐标。不再写入，
 *   只在某一天没有轨迹点时给每日移动图兜底，保留升级前的历史。
 */
public final class HistoryContract {

    /** 每日移动图一格的长度（秒）。 */
    public static final long BUCKET_SECONDS = 15 * 60;

    public static final String TABLE = "buckets";
    /** 这一格的开始时间，UTC 秒，按 {@link #BUCKET_SECONDS} 对齐。 */
    public static final String COL_START = "bucket_start";
    public static final String COL_DISTANCE = "distance_m";
    public static final String COL_GPS_ON = "gps_on_s";
    public static final String COL_FIXES = "fixes";

    public static final String POINTS_TABLE = "points";
    /** UTC 毫秒，主键：同一毫秒只有一个点，重复导入时靠它去重。 */
    public static final String COL_TIME = "time_ms";
    /** WGS-84 坐标。 */
    public static final String COL_LAT = "lat";
    public static final String COL_LNG = "lng";
    /** 以下可选项没有时为 NULL。 */
    public static final String COL_ACCURACY = "accuracy_m";
    public static final String COL_ALTITUDE = "altitude_m";
    public static final String COL_SPEED = "speed_mps";
    public static final String COL_BEARING = "bearing_deg";
    public static final String COL_SATELLITES = "satellites";
    /** 来源，见 {@code TrackPoint.SOURCE_*}。 */
    public static final String COL_SOURCE = "source";

    /** 活动识别结果（Google Play 服务），时间轴分类路程用。只在有 Google Play 服务的手机上有，永久保留。 */
    public static final String ACTIVITIES_TABLE = "activities";
    /** UTC 毫秒，主键。 */
    public static final String COL_ACT_TIME = "time_ms";
    /** 类型，见 {@code ActivitySample.Type#code}。 */
    public static final String COL_ACT_TYPE = "type";
    /** 可能性，0–100。 */
    public static final String COL_ACT_CONFIDENCE = "confidence";

    private HistoryContract() {
    }
}
