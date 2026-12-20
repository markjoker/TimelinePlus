package io.github.markjoker.timelineplus.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;

import io.github.markjoker.timelineplus.history.HistoryDb;

public class DayDataTest {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);
    private static final long START = DayData.dayStartSeconds(DAY, SHANGHAI);

    @Test
    public void ninetySixBucketsPerDay() {
        DayData d = DayData.build(DAY, SHANGHAI, Collections.emptyList(), START + 3 * 86400, -1, 0, 0);
        assertEquals(96, d.count);
        assertEquals(96, d.futureIndex);
        assertEquals(-1, d.liveIndex);
        assertTrue(d.isEmpty());
        // 2026-12-20 00:00 北京时间 = 12-19 16:00 UTC
        assertEquals(1797696000L, START);
    }

    @Test
    public void placesRowsInTheirBuckets() {
        DayData d = DayData.build(DAY, SHANGHAI, Arrays.asList(
                new HistoryDb.Row(START + 8 * 3600, 200, 30, 3),            // 08:00–08:15
                new HistoryDb.Row(START + 8 * 3600 + 15 * 60, 500, 60, 5),  // 08:15–08:30
                new HistoryDb.Row(START - 900, 999, 99, 1),                 // 前一天，忽略
                new HistoryDb.Row(START + 86400, 999, 99, 1)),              // 后一天，忽略
                START + 2 * 86400, -1, 0, 0);
        assertEquals(200, d.distanceMeters[32]);
        assertEquals(500, d.distanceMeters[33]);
        assertEquals(700, d.totalDistance());
        assertEquals(90, d.totalGpsOnSeconds());
        assertEquals(500, d.maxDistance());
        assertFalse(d.isEmpty());
    }

    @Test
    public void todayHasFutureAndLiveBucket() {
        long now = START + 9 * 3600 + 7 * 60;  // 09:07
        long liveStart = START + 9 * 3600;      // 09:00 这一格
        DayData d = DayData.build(DAY, SHANGHAI,
                Collections.singletonList(new HistoryDb.Row(liveStart, 100, 10, 1)),
                now, liveStart, 50.4, 20_000);
        assertEquals(36, d.liveIndex);
        assertEquals(37, d.futureIndex);
        // 数据库里已有的部分加上正在累加的部分
        assertEquals(150, d.distanceMeters[36]);
        assertEquals(30, d.gpsOnSeconds[36]);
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
    public void dstDayHasDifferentBucketCount() {
        ZoneId ny = ZoneId.of("America/New_York");
        LocalDate springForward = LocalDate.of(2026, 3, 8);
        DayData d = DayData.build(springForward, ny, Collections.emptyList(),
                DayData.dayStartSeconds(springForward, ny) + 3 * 86400, -1, 0, 0);
        assertEquals(92, d.count);
    }
}
