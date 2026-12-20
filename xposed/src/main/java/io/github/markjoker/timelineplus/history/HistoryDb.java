package io.github.markjoker.timelineplus.history;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.util.ArrayList;
import java.util.List;

import static io.github.markjoker.timelineplus.history.HistoryContract.*;

/** 模块 app 里的移动历史数据库（history.db）。所有方法都可能做磁盘读写，不要在主线程调用。 */
public final class HistoryDb extends SQLiteOpenHelper {
    private static final String NAME = "history.db";
    private static final int VERSION = 1;

    private static HistoryDb instance;

    /** 一行数据。 */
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
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 只有第 1 版
    }

    /**
     * 累加写入：同一格已存在时把距离、时长和次数加上去（GMS 停止、重启或改设置时，
     * 同一格可能分几次交来）。顺带清理超过保留期的旧数据。返回处理的行数。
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

    /** [fromSeconds, toSeconds) 之间的格子，按时间排序。 */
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

    /** 最早一格的开始时间；没有数据时返回 -1。 */
    public long earliestStart() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT MIN(" + COL_START + ") FROM " + TABLE, null)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getLong(0) : -1;
        }
    }

    public void clear() {
        getWritableDatabase().delete(TABLE, null, null);
    }
}
