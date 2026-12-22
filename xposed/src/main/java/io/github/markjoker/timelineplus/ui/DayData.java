package io.github.markjoker.timelineplus.ui;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import io.github.markjoker.timelineplus.history.HistoryContract;
import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.TrackPoint;
import io.github.markjoker.timelineplus.track.TrackSegments;

/**
 * 每日移动图一天的数据：本地时间 0 点到次日 0 点，每 15 分钟一格。
 * 一般是 96 格，夏令时切换的那天会多或少几格。纯 Java，可单元测试。
 *
 * 距离由轨迹点算出：相邻两点的距离（规则见 {@link TrackSegments#stepMeters}）计入后一个点所在的格子。
 * 这一天一个轨迹点都没有时，改用旧版本存的 15 分钟格子，升级前的历史照样能看。
 *
 * 图上只画 [{@link #viewStart}, {@link #viewEnd}) 这一段：睡觉时大多没有数据，
 * 所以从当天第一格有数据的整点开始，到最后一格有数据（今天是到现在）的下一个整点为止。
 */
final class DayData {
    final LocalDate date;
    final long startSeconds;
    final int count;
    final int[] distanceMeters;
    /** 每格的轨迹点数。 */
    final int[] points;
    /** 当天的轨迹点总数；为 0 时距离来自旧格子。 */
    int pointCount;
    /** 今天现在所在的那一格，还在累加；不是今天时为 -1。 */
    final int liveIndex;
    /** 从这一格开始是未来（只有今天有）；过去的日子等于 count。 */
    final int futureIndex;
    /** 图上显示的第一格（含）和最后一格（不含），由 {@link #build} 算出；没有数据时是整天。 */
    int viewStart;
    int viewEnd;
    private final ZoneId zone;

    /** 显示范围至少 6 小时，数据很少时柱子不会太宽。 */
    static final int MIN_VIEW_BUCKETS = 6 * 4;

    private DayData(LocalDate date, ZoneId zone, long startSeconds, int count, int liveIndex, int futureIndex) {
        this.date = date;
        this.zone = zone;
        this.startSeconds = startSeconds;
        this.count = count;
        this.distanceMeters = new int[count];
        this.points = new int[count];
        this.liveIndex = liveIndex;
        this.futureIndex = futureIndex;
        this.viewStart = 0;
        this.viewEnd = count;
    }

    static long dayStartSeconds(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toEpochSecond();
    }

    /**
     * @param points     按时间排序的轨迹点：这一天的，加上开始前一个断开阈值内的（算第一段距离用）
     * @param legacyRows 旧格子，这一天没有轨迹点时才用
     * @param nowSeconds 当前时间
     * @param gapMillis  断开阈值，见 {@link TrackSegments#gapMillis}
     */
    static DayData build(LocalDate date, ZoneId zone, List<TrackPoint> points, List<HistoryDb.Row> legacyRows,
                         long nowSeconds, long gapMillis) {
        long start = dayStartSeconds(date, zone);
        long end = dayStartSeconds(date.plusDays(1), zone);
        int count = (int) ((end - start) / HistoryContract.BUCKET_SECONDS);
        int future = nowSeconds >= end ? count
                : (int) Math.max(0, (nowSeconds - start) / HistoryContract.BUCKET_SECONDS + 1);
        int live = nowSeconds >= start && nowSeconds < end
                ? (int) ((nowSeconds - start) / HistoryContract.BUCKET_SECONDS) : -1;
        DayData d = new DayData(date, zone, start, count, live, Math.min(future, count));
        double[] meters = new double[count];
        TrackPoint prev = null;
        for (TrackPoint p : points) {
            int i = d.indexOf(Math.floorDiv(p.timeMillis, 1000L));
            if (i >= 0) {
                d.points[i]++;
                d.pointCount++;
                if (prev != null) meters[i] += TrackSegments.stepMeters(prev, p, gapMillis);
            }
            prev = p;
        }
        if (d.pointCount > 0) {
            for (int i = 0; i < count; i++) d.distanceMeters[i] = (int) Math.round(meters[i]);
        } else {
            for (HistoryDb.Row r : legacyRows) {
                int i = d.indexOf(r.startSeconds);
                if (i >= 0) d.distanceMeters[i] += r.distanceMeters;
            }
        }
        d.computeView();
        return d;
    }

    private boolean hasData(int i) {
        return distanceMeters[i] > 0 || points[i] > 0;
    }

    private void computeView() {
        int first = -1;
        int last = -1;
        for (int i = 0; i < Math.min(count, futureIndex); i++) {
            if (!hasData(i)) continue;
            if (first < 0) first = i;
            last = i;
        }
        if (first < 0) return;  // 没有数据：显示整天
        // 今天画到现在这一格，过去的日子画到最后一格有数据的地方
        int end = futureIndex < count ? futureIndex : last + 1;
        int start = first;
        while (start > 0 && !isHourStart(start)) start--;
        while (end < count && !isHourStart(end)) end++;
        if (end - start < MIN_VIEW_BUCKETS) {
            end = Math.min(count, start + MIN_VIEW_BUCKETS);
            start = Math.max(0, end - MIN_VIEW_BUCKETS);
        }
        viewStart = start;
        viewEnd = end;
    }

    /** 第 index 格开始的本地时间。index 可以等于 count（次日 0 点）。 */
    ZonedDateTime localTime(int index) {
        return Instant.ofEpochSecond(bucketStart(index)).atZone(zone);
    }

    /** 第 index 格是否从整点开始。 */
    boolean isHourStart(int index) {
        return localTime(index).getMinute() == 0;
    }

    int viewCount() {
        return viewEnd - viewStart;
    }

    /** 横轴整点刻度的间隔（小时）：显示 hours 小时时，刻度最多 7 个（含两端）。 */
    static int hourStep(int hours) {
        for (int step : new int[]{1, 2, 3, 4, 6}) {
            if (hours / step <= 6) return step;
        }
        return 6;
    }

    int indexOf(long bucketStartSeconds) {
        long i = (bucketStartSeconds - startSeconds) / HistoryContract.BUCKET_SECONDS;
        return bucketStartSeconds < startSeconds || i >= count ? -1 : (int) i;
    }

    long bucketStart(int index) {
        return startSeconds + index * HistoryContract.BUCKET_SECONDS;
    }

    int totalDistance() {
        int sum = 0;
        for (int m : distanceMeters) sum += m;
        return sum;
    }

    int maxDistance() {
        int max = 0;
        for (int m : distanceMeters) max = Math.max(max, m);
        return max;
    }

    boolean isEmpty() {
        return totalDistance() == 0 && pointCount == 0;
    }

    /**
     * 纵轴刻度：不小于 max 的「好看」整数（1、2、2.5、5 乘以 10 的幂），至少 100 米。
     */
    static int niceCeiling(int max) {
        if (max <= 100) return 100;
        double pow = Math.pow(10, Math.floor(Math.log10(max)));
        for (double step : new double[]{1, 2, 2.5, 5, 10}) {
            if (step * pow >= max) return (int) Math.round(step * pow);
        }
        return (int) Math.round(10 * pow);
    }
}
