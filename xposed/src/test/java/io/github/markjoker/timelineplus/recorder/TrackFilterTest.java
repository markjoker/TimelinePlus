package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackFilterTest {
    private static final double LAT = 31.2;
    private static final double LNG = 121.4;
    /** 纬度 0.0001 度约 11.1 米。 */
    private static final double M11 = 0.0001;
    private static final long T0 = 1_800_000_000_000L;

    @Test
    public void firstPointIsAlwaysRecorded() {
        assertTrue(new TrackFilter().accept(T0, LAT, LNG, 5, 10));
    }

    @Test
    public void rejectsMissingOrPoorAccuracy() {
        TrackFilter f = new TrackFilter();
        assertFalse(f.accept(T0, LAT, LNG, Float.NaN, 10));
        assertFalse(f.accept(T0, LAT, LNG, 101, 10));
        assertTrue(f.accept(T0, LAT, LNG, 100, 10));
    }

    @Test
    public void recordsAfterMovingTheDistance() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 4, 10));
        // 30 秒后约 5.5 米：不够 10 米
        assertFalse(f.accept(T0 + 30_000, LAT + M11 / 2, LNG, 4, 10));
        // 再 30 秒，离上一个记录点约 11 米：记
        assertTrue(f.accept(T0 + 60_000, LAT + M11, LNG, 4, 10));
    }

    @Test
    public void accuracyRaisesTheThreshold() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 30, 10));
        // 约 22 米，超过设置的 10 米，但精度只有 30 米：当作漂移
        assertFalse(f.accept(T0 + 30_000, LAT + 2 * M11, LNG, 30, 10));
        // 约 33 米，超过精度：记
        assertTrue(f.accept(T0 + 60_000, LAT + 3 * M11, LNG, 30, 10));
    }

    @Test
    public void zeroDistanceStillFiltersByAccuracy() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 5, 0));
        assertFalse(f.accept(T0 + 30_000, LAT + M11 / 4, LNG, 5, 0));   // 约 2.8 米 < 5 米
        assertTrue(f.accept(T0 + 60_000, LAT + M11, LNG, 5, 0));        // 约 11 米
    }

    @Test
    public void atLeastFiveSecondsApart() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 4, 10));
        // 开车 1 秒走 30 米：太密，不记
        assertFalse(f.accept(T0 + 1_000, LAT + 3 * M11, LNG, 4, 10));
        assertFalse(f.accept(T0 + 4_999, LAT + 12 * M11, LNG, 4, 10));
        assertTrue(f.accept(T0 + 5_000, LAT + 15 * M11, LNG, 4, 10));
    }

    @Test
    public void staysAreMarkedEveryTenMinutes() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 4, 10));
        assertFalse(f.accept(T0 + 9 * 60_000, LAT, LNG, 4, 10));
        assertTrue(f.accept(T0 + 10 * 60_000, LAT, LNG, 4, 10));
        // 从新的记录点重新计时
        assertFalse(f.accept(T0 + 15 * 60_000, LAT, LNG, 4, 10));
        assertTrue(f.accept(T0 + 20 * 60_000, LAT, LNG, 4, 10));
    }

    @Test
    public void clockGoingBackStartsOver() {
        TrackFilter f = new TrackFilter();
        assertTrue(f.accept(T0, LAT, LNG, 4, 10));
        assertTrue(f.accept(T0 - 3600_000, LAT, LNG, 4, 10));
        // 之后按新的时间继续判断
        assertFalse(f.accept(T0 - 3600_000 + 30_000, LAT, LNG, 4, 10));
    }
}
