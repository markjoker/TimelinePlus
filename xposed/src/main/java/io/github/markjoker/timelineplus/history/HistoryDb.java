package io.github.markjoker.timelineplus.history;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.markjoker.timelineplus.track.ActivitySample;
import io.github.markjoker.timelineplus.track.GpxReader;
import io.github.markjoker.timelineplus.track.TrackPoint;

import static io.github.markjoker.timelineplus.history.HistoryContract.*;

/** 模块 app 里的移动历史数据库（history.db）。所有方法都可能做磁盘读写，不要在主线程调用。 */
public final class HistoryDb extends SQLiteOpenHelper {
    private static final String NAME = "history.db";
    /** 1：只有 buckets；2：加了 points；3：加了 activities。 */
    private static final int VERSION = 3;
    private static final String[] POINT_COLUMNS = {COL_TIME, COL_LAT, COL_LNG, COL_ACCURACY,
            COL_ALTITUDE, COL_SPEED, COL_BEARING, COL_SATELLITES, COL_SOURCE};

    private static HistoryDb instance;

    /** 旧版本的一格数据。 */
    public static final class Row {
        public final long startSeconds;
        public final int distanceMeters;
        public final int gpsOnSeconds;
        public final int fixes;

        public Row(long startSeconds, int distanceMeters, int gpsOnSeconds, int fixes) {
            this.startSeconds = startSeconds;
            this.distanceMeters = distanceMeters;
            this.gpsOnSeconds = gpsOnSeconds;
            this.fixes = fixes;
        }
    }

    private HistoryDb(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
    }

    public static synchronized HistoryDb get(Context context) {
        if (instance == null) instance = new HistoryDb(context);
        return instance;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + COL_START + " INTEGER PRIMARY KEY, "
                + COL_DISTANCE + " INTEGER NOT NULL DEFAULT 0, "
                + COL_GPS_ON + " INTEGER NOT NULL DEFAULT 0, "
                + COL_FIXES + " INTEGER NOT NULL DEFAULT 0)");
        createPoints(db);
        createActivities(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createPoints(db);
        if (oldVersion < 3) createActivities(db);
    }

    private static void createActivities(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + ACTIVITIES_TABLE + " ("
                + COL_ACT_TIME + " INTEGER PRIMARY KEY, "
                + COL_ACT_TYPE + " INTEGER NOT NULL, "
                + COL_ACT_CONFIDENCE + " INTEGER NOT NULL)");
    }

    // ---- 活动识别 ----

    /** 写入一次结果；同一毫秒已有的覆盖。 */
    public void insertActivity(ActivitySample a) {
        ContentValues v = new ContentValues();
        v.put(COL_ACT_TIME, a.timeMillis);
        v.put(COL_ACT_TYPE, a.type.code);
        v.put(COL_ACT_CONFIDENCE, a.confidence);
        getWritableDatabase().insertWithOnConflict(ACTIVITIES_TABLE, null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** [fromMillis, toMillis) 之间的结果，按时间排序；不认识的类型跳过。 */
    public List<ActivitySample> activities(long fromMillis, long toMillis) {
        List<ActivitySample> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(ACTIVITIES_TABLE,
                new String[]{COL_ACT_TIME, COL_ACT_TYPE, COL_ACT_CONFIDENCE},
                COL_ACT_TIME + " >= ? AND " + COL_ACT_TIME + " < ?",
                new String[]{String.valueOf(fromMillis), String.valueOf(toMillis)},
                null, null, COL_ACT_TIME)) {
            while (c.moveToNext()) {
                ActivitySample.Type t = ActivitySample.Type.of(c.getInt(1));
                if (t != null) out.add(new ActivitySample(c.getLong(0), t, c.getInt(2)));
            }
        }
        return out;
    }

    private static void createPoints(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + POINTS_TABLE + " ("
                + COL_TIME + " INTEGER PRIMARY KEY, "
                + COL_LAT + " REAL NOT NULL, "
                + COL_LNG + " REAL NOT NULL, "
                + COL_ACCURACY + " REAL, "
                + COL_ALTITUDE + " REAL, "
                + COL_SPEED + " REAL, "
                + COL_BEARING + " REAL, "
                + COL_SATELLITES + " INTEGER, "
                + COL_SOURCE + " INTEGER NOT NULL DEFAULT 0)");
    }

    // ---- 旧格子 ----

    /** [fromSeconds, toSeconds) 之间的旧格子，按时间排序。 */
    public List<Row> range(long fromSeconds, long toSeconds) {
        List<Row> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE,
                new String[]{COL_START, COL_DISTANCE, COL_GPS_ON, COL_FIXES},
                COL_START + " >= ? AND " + COL_START + " < ?",
                new String[]{String.valueOf(fromSeconds), String.valueOf(toSeconds)},
                null, null, COL_START)) {
            while (c.moveToNext()) {
                out.add(new Row(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3)));
            }
        }
        return out;
    }

    /** 最早的记录（轨迹点或旧格子）的时间，UTC 秒；没有数据时返回 -1。 */
    public long earliestSeconds() {
        SQLiteDatabase db = getReadableDatabase();
        long bucket = minOf(db, "SELECT MIN(" + COL_START + ") FROM " + TABLE);
        long point = minOf(db, "SELECT MIN(" + COL_TIME + ") FROM " + POINTS_TABLE);
        if (point >= 0) point /= 1000;
        if (bucket < 0) return point;
        if (point < 0) return bucket;
        return Math.min(bucket, point);
    }

    private static long minOf(SQLiteDatabase db, String sql) {
        try (Cursor c = db.rawQuery(sql, null)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getLong(0) : -1;
        }
    }

    // ---- 轨迹点 ----

    /** 批量写入，已存在的时间跳过（INSERT OR IGNORE）。返回新增的点数。 */
    public int insertPoints(List<TrackPoint> points) {
        if (points.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        int added = 0;
        db.beginTransaction();
        try (SQLiteStatement st = db.compileStatement("INSERT OR IGNORE INTO " + POINTS_TABLE
                + " (" + String.join(", ", POINT_COLUMNS) + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (TrackPoint p : points) {
                st.clearBindings();
                st.bindLong(1, p.timeMillis);
                st.bindDouble(2, p.lat);
                st.bindDouble(3, p.lng);
                bindOptional(st, 4, p.accuracy);
                bindOptional(st, 5, p.altitude);
                bindOptional(st, 6, p.speed);
                bindOptional(st, 7, p.bearing);
                if (p.satellites >= 0) st.bindLong(8, p.satellites);
                st.bindLong(9, p.source);
                if (st.executeInsert() != -1) added++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    private static void bindOptional(SQLiteStatement st, int index, double v) {
        if (!Double.isNaN(v)) st.bindDouble(index, v);
    }

    /** [fromMillis, toMillis) 之间的点，按时间排序。一天最多几千个点，直接放进列表。 */
    public List<TrackPoint> points(long fromMillis, long toMillis) {
        List<TrackPoint> out = new ArrayList<>();
        try {
            forEachPoint(fromMillis, toMillis, out::add);
        } catch (IOException e) {
            throw new IllegalStateException(e);  // 加进列表不会抛
        }
        return out;
    }

    /** 按时间顺序逐个读出 [fromMillis, toMillis) 之间的点，导出时用，不占多少内存。 */
    public void forEachPoint(long fromMillis, long toMillis, GpxReader.Sink sink) throws IOException {
        try (Cursor c = getReadableDatabase().query(POINTS_TABLE, POINT_COLUMNS,
                COL_TIME + " >= ? AND " + COL_TIME + " < ?",
                new String[]{String.valueOf(fromMillis), String.valueOf(toMillis)},
                null, null, COL_TIME)) {
            while (c.moveToNext()) sink.point(read(c));
        }
    }

    private static TrackPoint read(Cursor c) {
        return new TrackPoint(c.getLong(0), c.getDouble(1), c.getDouble(2),
                c.isNull(3) ? Float.NaN : c.getFloat(3),
                c.isNull(4) ? Double.NaN : c.getDouble(4),
                c.isNull(5) ? Float.NaN : c.getFloat(5),
                c.isNull(6) ? Float.NaN : c.getFloat(6),
                c.isNull(7) ? -1 : c.getInt(7),
                c.getInt(8));
    }

    /** [fromMillis, toMillis) 之间的点数。 */
    public long pointCount(long fromMillis, long toMillis) {
        return DatabaseUtils.queryNumEntries(getReadableDatabase(), POINTS_TABLE,
                COL_TIME + " >= ? AND " + COL_TIME + " < ?",
                new String[]{String.valueOf(fromMillis), String.valueOf(toMillis)});
    }

    public long pointCount() {
        return DatabaseUtils.queryNumEntries(getReadableDatabase(), POINTS_TABLE);
    }

    /** 删除全部轨迹点和旧格子。 */
    public void clear() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE, null, null);
            db.delete(POINTS_TABLE, null, null);
            db.delete(ACTIVITIES_TABLE, null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
