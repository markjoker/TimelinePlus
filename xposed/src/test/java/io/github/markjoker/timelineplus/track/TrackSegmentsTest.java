package io.github.markjoker.timelineplus.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackSegmentsTest {
    private static final long T0 = 1_800_000_000_000L;

    @Test
    public void gapIsAtLeastSixMinutes() {
        assertEquals(6 * 60_000L, TrackSegments.gapMillis(15));
        assertEquals(6 * 60_000L, TrackSegments.gapMillis(30));
        assertEquals(6 * 60_000L, TrackSegments.gapMillis(120));
        // 间隔 5 分钟：12.5 分钟
        assertEquals(750_000L, TrackSegments.gapMillis(300));
        assertEquals(9_000_000L, TrackSegments.gapMillis(3600));
    }

    @Test
    public void sameSegmentWithinGap() {
        TrackPoint a = TrackPoint.basic(T0, 31.2, 121.4, 5);
        assertTrue(TrackSegments.sameSegment(a, TrackPoint.basic(T0 + 360_000, 31.2, 121.4, 5), 360_000));
        assertFalse(TrackSegments.sameSegment(a, TrackPoint.basic(T0 + 360_001, 31.2, 121.4, 5), 360_000));
        // 时间倒退也算断开
        assertFalse(TrackSegments.sameSegment(a, TrackPoint.basic(T0 - 1, 31.2, 121.4, 5), 360_000));
    }

    @Test
    public void stepIgnoresDriftAndPointsWithoutAccuracyUseDistanceOnly() {
        TrackPoint a = TrackPoint.basic(T0, 31.2, 121.4, 15);
        TrackPoint near = TrackPoint.basic(T0 + 30_000, 31.2001, 121.4, 5);   // 约 11 米 < 15 米
        assertEquals(0, TrackSegments.stepMeters(a, near, 360_000), 0);
        // 导入的点可能没有精度：只要有距离就算
        TrackPoint p = TrackPoint.basic(T0, 31.2, 121.4, Float.NaN);
        TrackPoint q = TrackPoint.basic(T0 + 30_000, 31.2001, 121.4, Float.NaN);
        assertEquals(11.1, TrackSegments.stepMeters(p, q, 360_000), 0.1);
    }

    @Test
    public void haversineMatchesKnownDistance() {
        // 纬度相差 1 度约 111.2 公里
        assertEquals(111_195, Geo.haversine(30, 120, 31, 120), 10);
    }
}
