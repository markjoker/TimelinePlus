package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.net.Uri;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.GpxReader;
import io.github.markjoker.timelineplus.track.TrackFiles;
import io.github.markjoker.timelineplus.track.TrackPoint;

/**
 * 轨迹导出和导入：文件由用户在系统文件选择器（SAF）里选，模块 app 不需要存储权限。
 * 都是阻塞的磁盘读写，在后台线程调用。
 */
final class TrackTransfer {
    /** 导入时每攒这么多个点写一次数据库（一个事务）。 */
    private static final int IMPORT_BATCH = 1000;

    /** 一次导入的结果。 */
    static final class ImportResult {
        /** 新写入的点。 */
        int added;
        /** 时间已存在、跳过的点。 */
        int duplicates;
        /** 没有时间或坐标不合法的点。 */
        int invalid;
    }

    private TrackTransfer() {
    }

    /** 把 [fromMillis, toMillis) 的点导出到 uri。返回点数。 */
    static int export(Context context, Uri uri, boolean zip, String entryName, long fromMillis, long toMillis,
                      long gapMillis) throws IOException {
        HistoryDb db = HistoryDb.get(context);
        try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new FileNotFoundException(uri.toString());
            return TrackFiles.export(out, zip, entryName, ZoneId.systemDefault(), gapMillis,
                    System.currentTimeMillis(), sink -> db.forEachPoint(fromMillis, toMillis, sink));
        }
    }

    /** 从 uri 导入 GPX 或装着 GPX 的 zip。 */
    static ImportResult importFrom(Context context, Uri uri) throws IOException {
        HistoryDb db = HistoryDb.get(context);
        ImportResult result = new ImportResult();
        List<TrackPoint> batch = new ArrayList<>(IMPORT_BATCH);
        GpxReader.Result read;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new FileNotFoundException(uri.toString());
            read = TrackFiles.importAny(in, p -> {
                batch.add(p);
                if (batch.size() >= IMPORT_BATCH) {
                    result.added += db.insertPoints(batch);
                    batch.clear();
                }
            });
        }
        result.added += db.insertPoints(batch);
        result.duplicates = read.points - result.added;
        result.invalid = read.skipped;
        return result;
    }
}
