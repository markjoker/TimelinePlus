package io.github.markjoker.timelineplus.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.TrackPoint;
import io.github.markjoker.timelineplus.track.TrackSegments;

public class DayDataTest {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);
    private static final long START = DayData.dayStartSeconds(DAY, SHANGHAI);
    private static final long GAP = TrackSegments.MIN_GAP_MILLIS;
    private static final List<TrackPoint> NO_POINTS = Collections.emptyList();
    private static final List<HistoryDb.Row> NO_ROWS = Collections.emptyList();
    /** 纬度 1 度约 111 公里，0.001 度约 111 米。 */
    private static final double LAT = 31.2;
    private static final double LNG = 121.4;

    private static TrackPoint at(long secondsFromStart, double latOffset, float accuracy) {
        return TrackPoint.basic((START + secondsFromStart) * 1000, LAT + latOffset, LNG, accuracy);
    }

    @Test
    public void ninetySixBucketsPerDay() {
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS, NO_ROWS, START + 3 * 86400, GAP);
        assertEquals(96, d.count);
        assertEquals(96, d.futureIndex);
        assertEquals(-1, d.liveIndex);
        assertTrue(d.isEmpty());
        // 2026-12-20 00:00 北京时间 = 12-19 16:00 UTC
        assertEquals(1797696000L, START);
    }

    @Test
    public void distanceComesFromConsecutivePoints() {
        // 08:00 起点，08:01 往北约 111 米，08:16 再往北约 111 米（下一格）
        DayData d = DayData.build(DAY, SHANGHAI, Arrays.asList(
                at(8 * 3600, 0, 5),
                at(8 * 3600 + 60, 0.001, 5),
                at(8 * 3600 + 16 * 60, 0.002, 5)),
                NO_ROWS, START + 2 * 86400, 30 * 60_000L);
        assertEquals(3, d.pointCount);
        assertEquals(2, d.points[32]);
        assertEquals(1, d.points[33]);
        assertEquals(111, d.distanceMeters[32], 1);
        assertEquals(111, d.distanceMeters[33], 1);
        assertEquals(222, d.totalDistance(), 2);
        assertFalse(d.isEmpty());
    }

    @Test
    public void gapAndDriftAreNotCounted() {
        DayData d = DayData.build(DAY, SHANGHAI, Arrays.asList(
                at(8 * 3600, 0, 5),
                // 断开 10 分钟后出现在 1.1 公里外（地铁）：不计
                at(8 * 3600 + 10 * 60, 0.01, 5),
                // 30 秒后移动约 11 米，但精度 20 米：算漂移，不计
                at(8 * 3600 + 10 * 60 + 30, 0.0101, 20)),
                NO_ROWS, START + 2 * 86400, GAP);
        assertEquals(3, d.pointCount);
        assertEquals(0, d.totalDistance());
        // 有点没距离：不算空，横轴照样显示这段时间
        assertFalse(d.isEmpty());
        assertEquals(8 * 4, d.viewStart);
    }

    @Test
    public void pointBeforeMidnightCountsTowardFirstBucket() {
        DayData d = DayData.build(DAY, SHANGHAI, Arrays.asList(
                at(-60, 0, 5),            // 前一天 23:59
                at(60, 0.001, 5)),        // 当天 00:01
                NO_ROWS, START + 2 * 86400, GAP);
        assertEquals(1, d.pointCount);
        assertEquals(111, d.distanceMeters[0], 1);
    }

    @Test
    public void legacyRowsOnlyWhenTheDayHasNoPoints() {
        List<HistoryDb.Row> rows = Arrays.asList(
                new HistoryDb.Row(START + 8 * 3600, 200, 30, 3),            // 08:00–08:15
                new HistoryDb.Row(START + 8 * 3600 + 15 * 60, 500, 60, 5),  // 08:15–08:30
                new HistoryDb.Row(START - 900, 999, 99, 1),                 // 前一天，忽略
                new HistoryDb.Row(START + 86400, 999, 99, 1));              // 后一天，忽略
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS, rows, START + 2 * 86400, GAP);
        assertEquals(200, d.distanceMeters[32]);
        assertEquals(500, d.distanceMeters[33]);
        assertEquals(700, d.totalDistance());
        assertEquals(500, d.maxDistance());
        assertEquals(0, d.pointCount);
        // 有轨迹点时不再看旧格子
        d = DayData.build(DAY, SHANGHAI, Collections.singletonList(at(9 * 3600, 0, 5)), rows,
                START + 2 * 86400, GAP);
        assertEquals(0, d.totalDistance());
        assertEquals(1, d.pointCount);
    }

    @Test
    public void todayHasFutureAndLiveBucket() {
        long now = START + 9 * 3600 + 7 * 60;  // 09:07
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS, NO_ROWS, now, GAP);
        assertEquals(36, d.liveIndex);
        assertEquals(37, d.futureIndex);
    }

    @Test
    public void niceCeilingRoundsUp() {
        assertEquals(100, DayData.niceCeiling(0));
        assertEquals(100, DayData.niceCeiling(80));
        assertEquals(200, DayData.niceCeiling(130));
        assertEquals(250, DayData.niceCeiling(240));
        assertEquals(500, DayData.niceCeiling(420));
        assertEquals(1000, DayData.niceCeiling(999));
        assertEquals(2000, DayData.niceCeiling(1300));
    }

    @Test
    public void emptyDayShowsWholeDay() {
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS, NO_ROWS, START + 3 * 86400, GAP);
        assertEquals(0, d.viewStart);
        assertEquals(96, d.viewEnd);
    }

    @Test
    public void pastDayViewSpansFirstToLastDataRoundedToHours() {
        // 07:30 第一个点，21:15 最后一个点
        DayData d = DayData.build(DAY, SHANGHAI, Arrays.asList(
                at(7 * 3600 + 30 * 60, 0, 5),
                at(21 * 3600 + 15 * 60, 0, 5)),
                NO_ROWS, START + 2 * 86400, GAP);
        assertEquals(7 * 4, d.viewStart);    // 07:00
        assertEquals(22 * 4, d.viewEnd);     // 22:00
        assertTrue(d.isHourStart(d.viewStart));
        assertEquals(7, d.localTime(d.viewStart).getHour());
    }

    @Test
    public void todayViewEndsAtCurrentHour() {
        long now = START + 9 * 3600 + 7 * 60;  // 09:07
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS,
                Collections.singletonList(new HistoryDb.Row(START + 2 * 3600 + 45 * 60, 100, 10, 1)),
                now, GAP);
        assertEquals(2 * 4, d.viewStart);    // 02:00
        assertEquals(10 * 4, d.viewEnd);     // 到 10:00，包含现在这一格
    }

    @Test
    public void shortViewIsWidenedToSixHours() {
        // 只有 23:30 一格：往后到 24:00 不够 6 小时，往前补到 18:00
        DayData d = DayData.build(DAY, SHANGHAI, NO_POINTS,
                Collections.singletonList(new HistoryDb.Row(START + 23 * 3600 + 30 * 60, 50, 0, 1)),
                START + 2 * 86400, GAP);
        assertEquals(96, d.viewEnd);
        assertEquals(96 - DayData.MIN_VIEW_BUCKETS, d.viewStart);
        // 只有 10:15 一格：从 10:00 往后 6 小时
        d = DayData.build(DAY, SHANGHAI, NO_POINTS,
                Collections.singletonList(new HistoryDb.Row(START + 10 * 3600 + 15 * 60, 50, 0, 1)),
                START + 2 * 86400, GAP);
        assertEquals(40, d.viewStart);
        assertEquals(40 + DayData.MIN_VIEW_BUCKETS, d.viewEnd);
    }

    @Test
    public void hourStepKeepsAtMostSevenLabels() {
        assertEquals(1, DayData.hourStep(6));
        assertEquals(2, DayData.hourStep(8));
        assertEquals(2, DayData.hourStep(12));
        assertEquals(3, DayData.hourStep(15));
        assertEquals(4, DayData.hourStep(24));
    }

    @Test
    public void dstDayHasDifferentBucketCount() {
        ZoneId ny = ZoneId.of("America/New_York");
        LocalDate springForward = LocalDate.of(2026, 3, 8);
        DayData d = DayData.build(springForward, ny, NO_POINTS, NO_ROWS,
                DayData.dayStartSeconds(springForward, ny) + 3 * 86400, GAP);
        assertEquals(92, d.count);
    }
}
