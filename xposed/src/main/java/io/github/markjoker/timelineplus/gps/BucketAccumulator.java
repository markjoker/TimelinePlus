package io.github.markjoker.timelineplus.gps;

import java.util.ArrayList;
import java.util.List;

import io.github.markjoker.timelineplus.history.HistoryContract;

/**
 * 把移动距离、GPS 开启时长和卫星定位次数按 15 分钟一格累加（每日移动图的数据来源）。
 *
 * 时间用墙上时钟（毫秒），格子按 UTC 对齐到 {@link HistoryContract#BUCKET_SECONDS}，
 * 对整点和半点时区来说也就是按本地时间对齐。纯 Java，可单元测试；不是线程安全的。
 */
final class BucketAccumulator {

    /** 一格的数据。 */
    static final class Bucket {
        final long startSeconds;
        double distanceMeters;
        long gpsOnMillis;
        int fixes;

        Bucket(long startSeconds) {
            this.startSeconds = startSeconds;
        }

        boolean isEmpty() {
            return distanceMeters < 0.5 && gpsOnMillis < 1000 && fixes == 0;
        }
    }

    private static final long BUCKET_MS = HistoryContract.BUCKET_SECONDS * 1000L;

    private Bucket current;
    private final List<Bucket> completed = new ArrayList<>();

    static long bucketStartSeconds(long wallMillis) {
        return Math.floorDiv(wallMillis, BUCKET_MS) * HistoryContract.BUCKET_SECONDS;
    }

    void addDistance(long wallMillis, double meters) {
        if (meters > 0) bucketAt(wallMillis).distanceMeters += meters;
    }

    void addFix(long wallMillis) {
        bucketAt(wallMillis).fixes++;
    }

    /** GPS 从 fromMillis 开到 toMillis：按格子拆开计入。 */
    void addGpsOn(long fromMillis, long toMillis) {
        long t = fromMillis;
        while (t < toMillis) {
            long bucketEnd = (bucketStartSeconds(t) + HistoryContract.BUCKET_SECONDS) * 1000L;
            long end = Math.min(bucketEnd, toMillis);
            bucketAt(t).gpsOnMillis += end - t;
            t = end;
        }
    }

    /**
     * 当前格子已经结束（now 进入了新的格子）时把它移到「已完成」。
     * 返回并清空所有已完成、且有数据的格子，供调用方保存。
     */
    List<Bucket> takeCompleted(long nowMillis) {
        if (current != null && current.startSeconds != bucketStartSeconds(nowMillis)) {
            finish(current);
            current = null;
        }
        List<Bucket> out = new ArrayList<>(completed);
        completed.clear();
        return out;
    }

    /** 会话结束时：当前格子不管有没有结束，都和已完成的一起交出。 */
    List<Bucket> takeAll() {
        if (current != null) {
            finish(current);
            current = null;
        }
        List<Bucket> out = new ArrayList<>(completed);
        completed.clear();
        return out;
    }

    /** 正在累加的格子；没有或已经过期时返回 null。 */
    Bucket current(long nowMillis) {
        return current != null && current.startSeconds == bucketStartSeconds(nowMillis) ? current : null;
    }

    private Bucket bucketAt(long wallMillis) {
        long start = bucketStartSeconds(wallMillis);
        if (current == null) {
            current = new Bucket(start);
        } else if (current.startSeconds != start) {
            if (start < current.startSeconds) {
                // 系统时间往回调了：不回头改已有的格子，计入当前格
                return current;
            }
            finish(current);
            current = new Bucket(start);
        }
        return current;
    }

    private void finish(Bucket b) {
        if (!b.isEmpty()) completed.add(b);
    }
}
