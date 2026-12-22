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

import io.github.markjoker.timelineplus.track.GpxReader;
import io.github.markjoker.timelineplus.track.TrackPoint;

import static io.github.markjoker.timelineplus.history.HistoryContract.*;

/** 模块 app 里的移动历史数据库（history.db）。所有方法都可能做磁盘读写，不要在主线程调用。 */
public final class HistoryDb extends SQLiteOpenHelper {
    private static final String NAME = "history.db";
    /** 1：只有 buckets；2：加了 points。 */
    private static final int VERSION = 2;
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
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createPoints(db);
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

    /**
     * 累加写入：同一格已存在时把距离、时长和次数加上去。顺带清理超过保留期的旧数据。
     * 只有升级前、还没重启的 GMS 进程会调用。返回处理的行数。
     * 不用 SQLite 的 UPSERT 语法：Android 11 以前的系统自带的 SQLite 不支持。
     */
    public int addAll(List<ContentValues> rows) {
        SQLiteDatabase db = getWritableDatabase();
        int n = 0;
        db.beginTransaction();
        try (SQLiteStatement add = db.compileStatement("UPDATE " + TABLE + " SET "
                + COL_DISTANCE + " = " + COL_DISTANCE + " + ?, "
                + COL_GPS_ON + " = " + COL_GPS_ON + " + ?, "
                + COL_FIXES + " = " + COL_FIXES + " + ? WHERE " + COL_START + " = ?")) {
            for (ContentValues v : rows) {
                Long start = v.getAsLong(COL_START);
                if (start == null) continue;
                long distance = longOr(v, COL_DISTANCE);
                long gpsOn = longOr(v, COL_GPS_ON);
                long fixes = longOr(v, COL_FIXES);
                add.bindLong(1, distance);
                add.bindLong(2, gpsOn);
                add.bindLong(3, fixes);
                add.bindLong(4, start);
                if (add.executeUpdateDelete() == 0) {
                    ContentValues row = new ContentValues();
                    row.put(COL_START, start);
                    row.put(COL_DISTANCE, distance);
                    row.put(COL_GPS_ON, gpsOn);
                    row.put(COL_FIXES, fixes);
                    db.insert(TABLE, null, row);
                }
                n++;
            }
            long cutoff = System.currentTimeMillis() / 1000 - RETENTION_DAYS * 86400L;
            db.delete(TABLE, COL_START + " < ?", new String[]{String.valueOf(cutoff)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return n;
    }

    private static long longOr(ContentValues v, String key) {
        Long x = v.getAsLong(key);
        return x == null ? 0 : Math.max(0, x);
    }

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

    /** GMS 交来的点（ContentValues 的键就是列名），已存在的时间跳过。返回新增的点数。 */
    public int addPointValues(List<ContentValues> rows) {
        List<TrackPoint> points = new ArrayList<>(rows.size());
        for (ContentValues v : rows) {
            Long t = v.getAsLong(COL_TIME);
            Double lat = v.getAsDouble(COL_LAT);
            Double lng = v.getAsDouble(COL_LNG);
            if (t == null || lat == null || lng == null || !TrackPoint.validCoordinate(lat, lng)) continue;
            Integer sats = v.getAsInteger(COL_SATELLITES);
            points.add(new TrackPoint(t, lat, lng, floatOr(v, COL_ACCURACY), doubleOr(v, COL_ALTITUDE),
                    floatOr(v, COL_SPEED), floatOr(v, COL_BEARING), sats == null ? -1 : sats,
                    TrackPoint.SOURCE_LOCAL));
        }
        return insertPoints(points);
    }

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

    private static float floatOr(ContentValues v, String key) {
        Float x = v.getAsFloat(key);
        return x == null ? Float.NaN : x;
    }

    private static double doubleOr(ContentValues v, String key) {
        Double x = v.getAsDouble(key);
        return x == null ? Double.NaN : x;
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
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
