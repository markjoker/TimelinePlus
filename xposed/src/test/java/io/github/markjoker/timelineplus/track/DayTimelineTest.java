package io.github.markjoker.timelineplus.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.markjoker.timelineplus.track.DayTimeline.Kind;
import io.github.markjoker.timelineplus.track.DayTimeline.Segment;

public class DayTimelineTest {
    private static final long GAP = TrackSegments.MIN_GAP_MILLIS;
    private static final long T0 = 1_797_724_800_000L;  // 某天 08:00
    private static final double LAT = 31.2;
    private static final double LNG = 121.4;
    /** 纬度 1 米约 1/111195 度。 */
    private static final double M = 1 / 111_195.0;

    /** 按时间往北走的点列：north 是离起点往北的米数。 */
    private static final class Track {
        final List<TrackPoint> points = new ArrayList<>();
        long t = T0;
        double north;

        Track at(long minutesFromT0, double northMeters) {
            t = T0 + minutesFromT0 * 60_000L;
            north = northMeters;
            add();
            return this;
        }

        /** 每 step 秒一个点，以 mps 的速度往北走 seconds 秒。 */
        Track move(double mps, int seconds, int step) {
            for (int s = step; s <= seconds; s += step) {
                t += step * 1000L;
                north += mps * step;
                add();
            }
            return this;
        }

        /** 原地每 step 秒一个点，共 seconds 秒，带几米的抖动。 */
        Track still(int seconds, int step) {
            double base = north;
            int k = 0;
            for (int s = step; s <= seconds; s += step) {
                t += step * 1000L;
                north = base + ((k++ % 2 == 0) ? 3 : -3);
                add();
            }
            north = base;
            return this;
        }

        private void add() {
            points.add(TrackPoint.basic(t, LAT + north * M, LNG, 5));
        }
    }

    private static List<Kind> kinds(DayTimeline d) {
        List<Kind> out = new ArrayList<>();
        for (Segment s : d.segments) out.add(s.kind);
        return out;
    }

    @Test
    public void emptyAndSinglePointHaveNoSegments() {
        assertTrue(DayTimeline.build(Collections.emptyList(), GAP).segments.isEmpty());
        assertTrue(DayTimeline.build(new Track().at(0, 0).points, GAP).segments.isEmpty());
    }

    @Test
    public void typicalDay() {
        Track tr = new Track()
                .at(0, 0).still(10 * 60, 30)          // 08:00–08:10 在家
                .at(4 * 60, 0)                        // GPS 静止暂停，12:00 还在家
                .move(1.4, 12 * 60, 30)               // 步行 12 分钟，约 1 公里
                .still(18 * 60, 60)                   // 店里 18 分钟
                .move(15, 15 * 60, 10);               // 开车 15 分钟，约 13.5 公里
        long subwayStart = tr.t;
        double north = tr.north;
        tr.at((subwayStart - T0) / 60_000 + 20, north + 5000)  // 地铁 20 分钟没有点，出来时在 5 公里外
                .move(1.3, 4 * 60, 30);               // 再走 4 分钟
        DayTimeline d = DayTimeline.build(tr.points, GAP);
        assertEquals(List.of(Kind.STAY, Kind.WALK, Kind.STAY, Kind.VEHICLE, Kind.UNKNOWN, Kind.WALK), kinds(d));

        Segment home = d.segments.get(0);
        assertEquals(T0, home.startMillis);
        assertEquals(T0 + 4 * 3600_000L, home.endMillis);     // 空白也算停留
        assertEquals(LAT, home.lat, 10 * M);

        Segment walk = d.segments.get(1);
        assertEquals(1008, walk.meters, 30);
        assertEquals(12 * 60_000L, walk.durationMillis());

        Segment drive = d.segments.get(3);
        assertEquals(13_500, drive.meters, 100);

        Segment subway = d.segments.get(4);
        assertEquals(20 * 60_000L, subway.durationMillis());
        assertEquals(5000, subway.meters, 10);

        assertEquals(2, d.stayCount());
        // 当天总距离不含未记录的地铁
        assertEquals(1008 + 13_500 + 1.3 * 240, d.movingMeters(), 150);
        assertEquals((12 + 15 + 4) * 60_000L, d.movingMillis());
        // 相邻两项首尾相接
        for (int i = 1; i < d.segments.size(); i++) {
            assertEquals(d.segments.get(i - 1).endMillis, d.segments.get(i).startMillis);
        }
    }

    @Test
    public void shortStopInsideADriveStaysOneVehicleSegment() {
        Track tr = new Track().at(0, 0)
                .move(14, 10 * 60, 10)
                .still(2 * 60, 10)                    // 等红灯 2 分钟：不够停留，也太短，并进开车
                .move(14, 10 * 60, 10);
        DayTimeline d = DayTimeline.build(tr.points, GAP);
        assertEquals(List.of(Kind.VEHICLE), kinds(d));
    }

    @Test
    public void speedsMapToActivities() {
        assertEquals(List.of(Kind.RUN), kinds(DayTimeline.build(new Track().at(0, 0).move(3, 20 * 60, 10).points, GAP)));
        assertEquals(List.of(Kind.CYCLE), kinds(DayTimeline.build(new Track().at(0, 0).move(5, 20 * 60, 10).points, GAP)));
        assertEquals(List.of(Kind.WALK), kinds(DayTimeline.build(new Track().at(0, 0).move(1.2, 20 * 60, 30).points, GAP)));
        assertEquals(Kind.WALK, DayTimeline.kindOf(2.19));
        assertEquals(Kind.RUN, DayTimeline.kindOf(2.2));
        assertEquals(Kind.CYCLE, DayTimeline.kindOf(3.4));
        assertEquals(Kind.VEHICLE, DayTimeline.kindOf(6.9));
    }

    @Test
    public void walkThenBusBecomesTwoSegments() {
        Track tr = new Track().at(0, 0)
                .move(1.3, 8 * 60, 30)
                .move(10, 15 * 60, 15);
        DayTimeline d = DayTimeline.build(tr.points, GAP);
        assertEquals(List.of(Kind.WALK, Kind.VEHICLE), kinds(d));
    }

    @Test
    public void shortExcursionDoesNotSplitAStay() {
        Track tr = new Track().at(0, 0).still(10 * 60, 60)
                .at(11, 101)                          // 走出去 101 米
                .at(12, 30).still(10 * 60, 60);       // 回到 30 米外接着待
        DayTimeline d = DayTimeline.build(tr.points, GAP);
        assertEquals(List.of(Kind.STAY), kinds(d));
        assertEquals(T0, d.segments.get(0).startMillis);
        assertEquals(T0 + 22 * 60_000L, d.segments.get(0).endMillis);
    }

    @Test
    public void briefPauseIsNotAStay() {
        Track tr = new Track().at(0, 0)
                .move(1.4, 10 * 60, 30)
                .still(4 * 60, 30)                    // 停 4 分钟，不到 5 分钟
                .move(1.4, 10 * 60, 30);
        DayTimeline d = DayTimeline.build(tr.points, GAP);
        assertEquals(0, d.stayCount());
    }
}
