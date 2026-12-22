package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DistanceMeterTest {
    @Test
    public void haversineMatchesKnownDistance() {
        // 纬度相差 0.01 度约 1112 米
        assertEquals(1111.95, DistanceMeter.haversine(29.0, 106.0, 29.01, 106.0), 0.5);
        assertEquals(0, DistanceMeter.haversine(29.5, 106.4, 29.5, 106.4), 1e-9);
    }

    @Test
    public void jitterWithinAccuracyIsIgnored() {
        DistanceMeter m = new DistanceMeter();
        m.add(29.573919, 106.400231, 20f);
        // 约 11 米的抖动，小于 20 米精度
        m.add(29.574019, 106.400231, 20f);
        m.add(29.573919, 106.400231, 15f);
        assertEquals(0, m.totalMeters(), 1e-9);
    }

    @Test
    public void realMovementAccumulates() {
        DistanceMeter m = new DistanceMeter();
        m.add(29.0, 106.0, 10f);
        m.add(29.001, 106.0, 10f);   // 约 111 米
        m.add(29.002, 106.0, 10f);   // 再约 111 米
        assertEquals(222.4, m.totalMeters(), 1.0);
    }

    @Test
    public void slowMovementAccumulatesOnceBeyondAccuracy() {
        DistanceMeter m = new DistanceMeter();
        m.add(29.0, 106.0, 30f);
        m.add(29.0001, 106.0, 30f);  // 约 11 米，不计
        m.add(29.0002, 106.0, 30f);  // 离基准约 22 米，不计
        m.add(29.0003, 106.0, 30f);  // 离基准约 33 米，计入
        assertEquals(33.4, m.totalMeters(), 1.0);
    }

    @Test
    public void inaccurateOrMissingAccuracyIsSkipped() {
        DistanceMeter m = new DistanceMeter();
        m.add(29.0, 106.0, 10f);
        m.add(29.01, 106.0, 500f);
        m.add(29.01, 106.0, Float.NaN);
        assertEquals(0, m.totalMeters(), 1e-9);
        m.reset();
        assertEquals(0, m.totalMeters(), 1e-9);
    }
}
