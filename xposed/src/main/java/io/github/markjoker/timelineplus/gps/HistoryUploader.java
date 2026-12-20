package io.github.markjoker.timelineplus.gps;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;

import java.util.ArrayDeque;
import java.util.List;

import io.github.markjoker.timelineplus.MainHook;
import io.github.markjoker.timelineplus.history.HistoryContract;

/**
 * 在 GMS 进程里把结束的格子交给模块 app 的 HistoryProvider 保存。
 * 交不上时（模块 app 被停用、正在升级等）先排队，下次再交，最多积攒 7 天。只在 worker 线程调用。
 */
final class HistoryUploader {
    private static final int MAX_PENDING = (int) (7 * 86400 / HistoryContract.BUCKET_SECONDS);
    private static final Uri URI = Uri.parse(HistoryContract.BUCKETS_URI);

    private final MainHook module;
    private final Context app;
    private final ArrayDeque<BucketAccumulator.Bucket> pending = new ArrayDeque<>();
    private boolean failing;

    HistoryUploader(MainHook module, Context app) {
        this.module = module;
        this.app = app;
    }

    void submit(List<BucketAccumulator.Bucket> buckets) {
        pending.addAll(buckets);
        while (pending.size() > MAX_PENDING) pending.removeFirst();
        flush();
    }

    /** 尝试交出所有排队的格子。 */
    void flush() {
        if (pending.isEmpty()) return;
        ContentValues[] values = new ContentValues[pending.size()];
        int i = 0;
        for (BucketAccumulator.Bucket b : pending) {
            ContentValues v = new ContentValues();
            v.put(HistoryContract.COL_START, b.startSeconds);
            v.put(HistoryContract.COL_DISTANCE, Math.round(b.distanceMeters));
            v.put(HistoryContract.COL_GPS_ON, Math.round(b.gpsOnMillis / 1000.0));
            v.put(HistoryContract.COL_FIXES, b.fixes);
            values[i++] = v;
        }
        try {
            app.getContentResolver().bulkInsert(URI, values);
            if (failing) module.log("history: upload recovered, %d bucket(s) saved", values.length);
            failing = false;
            pending.clear();
        } catch (Throwable e) {
            if (!failing) {
                module.log("history: upload failed, %d bucket(s) pending: %s", values.length, e);
            }
            failing = true;
        }
    }

    int pendingCount() {
        return pending.size();
    }
}
