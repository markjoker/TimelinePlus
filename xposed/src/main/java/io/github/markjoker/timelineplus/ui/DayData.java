package io.github.markjoker.timelineplus.ui;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import io.github.markjoker.timelineplus.history.HistoryContract;
import io.github.markjoker.timelineplus.history.HistoryDb;

/**
 * 每日移动图一天的数据：本地时间 0 点到次日 0 点，每 15 分钟一格。
 * 一般是 96 格，夏令时切换的那天会多或少几格。纯 Java，可单元测试。
 */
final class DayData {
    final LocalDate date;
    final long startSeconds;
    final int count;
    final int[] distanceMeters;
    final int[] gpsOnSeconds;
    /** 今天正在累加、还没保存的那一格；不是今天时为 -1。 */
    final int liveIndex;
    /** 从这一格开始是未来（只有今天有）；过去的日子等于 count。 */
    final int futureIndex;

    private DayData(LocalDate date, long startSeconds, int count, int liveIndex, int futureIndex) {
        this.date = date;
        this.startSeconds = startSeconds;
        this.count = count;
        this.distanceMeters = new int[count];
        this.gpsOnSeconds = new int[count];
        this.liveIndex = liveIndex;
        this.futureIndex = futureIndex;
    }

    static long dayStartSeconds(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toEpochSecond();
    }

    /**
     * @param rows        数据库里这一天的格子
     * @param nowSeconds  当前时间
     * @param liveStart   正在累加的格子的开始时间（UTC 秒），没有时传 -1
     */
    static DayData build(LocalDate date, ZoneId zone, List<HistoryDb.Row> rows, long nowSeconds,
                         long liveStart, double liveDistance, long liveGpsOnMillis) {
        long start = dayStartSeconds(date, zone);
        long end = dayStartSeconds(date.plusDays(1), zone);
        int count = (int) ((end - start) / HistoryContract.BUCKET_SECONDS);
        int future = nowSeconds >= end ? count
                : (int) Math.max(0, (nowSeconds - start) / HistoryContract.BUCKET_SECONDS + 1);
        int live = liveStart >= start && liveStart < end
                ? (int) ((liveStart - start) / HistoryContract.BUCKET_SECONDS) : -1;
        DayData d = new DayData(date, start, count, live, Math.min(future, count));
        for (HistoryDb.Row r : rows) {
            int i = d.indexOf(r.startSeconds);
            if (i < 0) continue;
            d.distanceMeters[i] += r.distanceMeters;
            d.gpsOnSeconds[i] += r.gpsOnSeconds;
        }
        if (live >= 0) {
            d.distanceMeters[live] += (int) Math.round(liveDistance);
            d.gpsOnSeconds[live] += (int) Math.round(liveGpsOnMillis / 1000.0);
        }
        return d;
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

    int totalGpsOnSeconds() {
        int sum = 0;
        for (int s : gpsOnSeconds) sum += s;
        return sum;
    }

    int maxDistance() {
        int max = 0;
        for (int m : distanceMeters) max = Math.max(max, m);
        return max;
    }

    boolean isEmpty() {
        return totalDistance() == 0 && totalGpsOnSeconds() == 0;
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
