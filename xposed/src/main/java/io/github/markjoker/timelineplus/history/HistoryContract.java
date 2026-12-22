package io.github.markjoker.timelineplus.history;

/**
 * 移动历史：GMS 进程（GPS 打点引擎）通过 {@link HistoryProvider} 写入，模块 app 自己读取。
 *
 * - points：轨迹点，永久保留。地图、每日移动图和导入导出都用它。
 * - buckets：旧版本按 15 分钟一格存的距离和 GPS 开启时长，没有坐标。新版本不再写入，
 *   只在某一天没有轨迹点时给每日移动图兜底，保留升级前的历史。
 */
public final class HistoryContract {
    public static final String AUTHORITY = "io.github.markjoker.timelineplus.history";
    public static final String BUCKETS_PATH = "buckets";
    public static final String POINTS_PATH = "points";
    public static final String BUCKETS_URI = "content://" + AUTHORITY + "/" + BUCKETS_PATH;
    public static final String POINTS_URI = "content://" + AUTHORITY + "/" + POINTS_PATH;

    /** 每日移动图一格的长度（秒）。 */
    public static final long BUCKET_SECONDS = 15 * 60;
    /** 旧格子的保留天数：升级前的 GMS 进程还没重启时仍会交来格子，写入时照旧清理。 */
    public static final int RETENTION_DAYS = 365;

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

    private HistoryContract() {
    }
}
