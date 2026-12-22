package io.github.markjoker.timelineplus.gps;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;

import java.util.ArrayDeque;

import io.github.markjoker.timelineplus.MainHook;
import io.github.markjoker.timelineplus.history.HistoryContract;
import io.github.markjoker.timelineplus.track.TrackPoint;

/**
 * 在 GMS 进程里把轨迹点交给模块 app 的 HistoryProvider 保存。只在 worker 线程调用。
 *
 * 每交一次都可能要拉起模块 app 的进程，所以攒一批再交：满 {@link #BATCH} 个点，
 * 或离上次交已过 {@link #FLUSH_MILLIS}。设置页打开时（收到状态查询）和打点停止时立即交，
 * 概览和地图能马上看到最新的点。
 * 交不上时（模块 app 被停用、正在升级等）先排队，下次再交，最多积攒 {@link #MAX_PENDING} 个，
 * 超出时丢掉最早的。GMS 进程被杀时，还没交出的点会丢失（最多约 5 分钟）。
 */
final class HistoryUploader {
    static final int BATCH = 50;
    static final long FLUSH_MILLIS = 5 * 60_000L;
    static final int MAX_PENDING = 20_000;
    private static final Uri URI = Uri.parse(HistoryContract.POINTS_URI);

    private final MainHook module;
    private final Context app;
    private final ArrayDeque<TrackPoint> pending = new ArrayDeque<>();
    private long lastFlushAt = SystemClock.elapsedRealtime();
    private boolean failing;

    HistoryUploader(MainHook module, Context app) {
        this.module = module;
        this.app = app;
    }

    void add(TrackPoint p) {
        pending.addLast(p);
        while (pending.size() > MAX_PENDING) pending.removeFirst();
        // 交不上时不再按批次重试，只按时间，免得每个点都去碰一次
        if (!failing && pending.size() >= BATCH) {
            flush();
        } else {
            flushIfDue();
        }
    }

    /** 离上次交已过 {@link #FLUSH_MILLIS} 且有排队的点时交一次。闹钟到期时也调用，静止时攒下的点不会一直留着。 */
    void flushIfDue() {
        if (!pending.isEmpty() && SystemClock.elapsedRealtime() - lastFlushAt >= FLUSH_MILLIS) flush();
    }

    /** 尝试交出所有排队的点。 */
    void flush() {
        lastFlushAt = SystemClock.elapsedRealtime();
        if (pending.isEmpty()) return;
        ContentValues[] values = new ContentValues[pending.size()];
        int i = 0;
        for (TrackPoint p : pending) values[i++] = toValues(p);
        try {
            app.getContentResolver().bulkInsert(URI, values);
            if (failing) module.log("history: upload recovered, %d point(s) saved", values.length);
            failing = false;
            pending.clear();
        } catch (Throwable e) {
            if (!failing) {
                module.log("history: upload failed, %d point(s) pending: %s", values.length, e);
            }
            failing = true;
        }
    }

    int pendingCount() {
        return pending.size();
    }

    private static ContentValues toValues(TrackPoint p) {
        ContentValues v = new ContentValues();
        v.put(HistoryContract.COL_TIME, p.timeMillis);
        v.put(HistoryContract.COL_LAT, p.lat);
        v.put(HistoryContract.COL_LNG, p.lng);
        if (p.hasAccuracy()) v.put(HistoryContract.COL_ACCURACY, p.accuracy);
        if (!Double.isNaN(p.altitude)) v.put(HistoryContract.COL_ALTITUDE, p.altitude);
        if (!Float.isNaN(p.speed)) v.put(HistoryContract.COL_SPEED, p.speed);
        if (!Float.isNaN(p.bearing)) v.put(HistoryContract.COL_BEARING, p.bearing);
        if (p.satellites >= 0) v.put(HistoryContract.COL_SATELLITES, p.satellites);
        return v;
    }
}
