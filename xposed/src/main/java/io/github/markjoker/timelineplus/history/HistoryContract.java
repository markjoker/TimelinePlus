package io.github.markjoker.timelineplus.history;

/**
 * 每日移动历史：GMS 进程（GPS 打点引擎）通过 {@link HistoryProvider} 写入，模块 app 自己读取。
 * 每行是一个 15 分钟的格子，只有距离、GPS 开启时长和定位次数，没有坐标。
 */
public final class HistoryContract {
    public static final String AUTHORITY = "io.github.markjoker.timelineplus.history";
    public static final String BUCKETS_URI = "content://" + AUTHORITY + "/buckets";

    /** 一格的长度（秒）。 */
    public static final long BUCKET_SECONDS = 15 * 60;
    /** 保留多少天，更早的格子在写入时清理。 */
    public static final int RETENTION_DAYS = 365;

    public static final String TABLE = "buckets";
    /** 这一格的开始时间，UTC 秒，按 {@link #BUCKET_SECONDS} 对齐。 */
    public static final String COL_START = "bucket_start";
    public static final String COL_DISTANCE = "distance_m";
    public static final String COL_GPS_ON = "gps_on_s";
    public static final String COL_FIXES = "fixes";

    private HistoryContract() {
    }
}
