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

    // ---- 活动识别 ----

    /** 从 fromMin 到 toMin 分钟，每 30 秒一次同一种结果。 */
    private static List<ActivitySample> acts(int fromMin, int toMin, ActivitySample.Type type, int confidence) {
        List<ActivitySample> out = new ArrayList<>();
        for (long t = T0 + fromMin * 60_000L; t <= T0 + toMin * 60_000L; t += 30_000L) {
            out.add(new ActivitySample(t, type, confidence));
        }
        return out;
    }

    private static List<Kind> kinds(List<TrackPoint> p, List<ActivitySample> a) {
        return kinds(DayTimeline.build(p, a, GAP));
    }

    @Test
    public void activityTellsSlowTrafficFromCycling() {
        // 14 km/h：只看速度是骑行，识别结果是在车里
        List<TrackPoint> p = new Track().at(0, 0).move(4, 20 * 60, 15).points;
        assertEquals(List.of(Kind.CYCLE), kinds(p, Collections.emptyList()));
        assertEquals(List.of(Kind.VEHICLE), kinds(p, acts(0, 20, ActivitySample.Type.VEHICLE, 80)));
    }

    @Test
    public void activityTellsRunningFromCycling() {
        // 13 km/h 快跑：只看速度是骑行
        List<TrackPoint> p = new Track().at(0, 0).move(3.6, 20 * 60, 15).points;
        assertEquals(List.of(Kind.CYCLE), kinds(p, Collections.emptyList()));
        assertEquals(List.of(Kind.RUN), kinds(p, acts(0, 20, ActivitySample.Type.RUN, 90)));
        // 「用脚移动」没细分时按速度：这个速度算跑
        assertEquals(List.of(Kind.RUN), kinds(p, acts(0, 20, ActivitySample.Type.FOOT, 90)));
        // 7.5 km/h 慢骑：只看速度是步行
        List<TrackPoint> slow = new Track().at(0, 0).move(2.1, 20 * 60, 15).points;
        assertEquals(List.of(Kind.CYCLE), kinds(slow, acts(0, 20, ActivitySample.Type.CYCLE, 75)));
    }

    @Test
    public void lowConfidenceOrPoorCoverageFallsBackToSpeed() {
        List<TrackPoint> p = new Track().at(0, 0).move(4, 20 * 60, 15).points;
        assertEquals(List.of(Kind.CYCLE), kinds(p, acts(0, 20, ActivitySample.Type.VEHICLE, 40)));
        // 只覆盖了前 6 分钟（加上 3 分钟有效期也不到一半）
        assertEquals(List.of(Kind.CYCLE), kinds(p, acts(0, 6, ActivitySample.Type.VEHICLE, 80)));
    }

    @Test
    public void carSpeedWinsOverFootOrBike() {
        // 54 km/h 却识别成走路（手机在口袋里晃）：按车速算乘车
        List<TrackPoint> p = new Track().at(0, 0).move(15, 15 * 60, 10).points;
        assertEquals(List.of(Kind.VEHICLE), kinds(p, acts(0, 15, ActivitySample.Type.WALK, 70)));
    }

    @Test
    public void activitySplitsWalkAndBusAtTheRightPlace() {
        // 走 8 分钟到车站，上车后堵车，车速和骑车差不多
        Track tr = new Track().at(0, 0).move(1.3, 8 * 60, 30).move(4.5, 15 * 60, 15);
        List<ActivitySample> a = new ArrayList<>(acts(0, 8, ActivitySample.Type.WALK, 80));
        a.addAll(acts(9, 23, ActivitySample.Type.VEHICLE, 85));
        assertEquals(List.of(Kind.WALK, Kind.VEHICLE), kinds(tr.points, a));
    }

    @Test
    public void activityAtPicksRecentSample() {
        List<ActivitySample> a = List.of(new ActivitySample(T0, ActivitySample.Type.WALK, 80),
                new ActivitySample(T0 + 10 * 60_000L, ActivitySample.Type.VEHICLE, 80));
        assertEquals(ActivitySample.Type.WALK, DayTimeline.activityAt(a, T0 + 60_000L).type);
        // 超过 3 分钟没新结果
        assertEquals(null, DayTimeline.activityAt(a, T0 + 5 * 60_000L));
        // 之后一分钟内有结果
        assertEquals(ActivitySample.Type.VEHICLE, DayTimeline.activityAt(a, T0 + 9 * 60_000L + 30_000L).type);
        assertEquals(ActivitySample.Type.WALK, DayTimeline.activityAt(a, T0 - 30_000L).type);
        assertEquals(null, DayTimeline.activityAt(Collections.emptyList(), T0));
    }

    @Test
    public void unsureSampleDoesNotHideAConfidentOne() {
        List<ActivitySample> a = List.of(new ActivitySample(T0, ActivitySample.Type.WALK, 96),
                new ActivitySample(T0 + 40_000L, ActivitySample.Type.VEHICLE, 10));
        assertEquals(ActivitySample.Type.WALK, DayTimeline.activityAt(a, T0 + 60_000L).type);
    }

    /** 在家 30 分钟，出门往北走 80 米再走回来（约 4 分钟），再在家待到 2 小时。 */
    private static Track shortOuting() {
        return new Track().at(0, 0).at(30, 0)
                .move(0.7, 120, 15).move(-0.7, 120, 15)
                .at(120, 0);
    }

    @Test
    public void recognizedWalkNearHomeIsCutOutOfTheStay() {
        DayTimeline d = DayTimeline.build(shortOuting().points, acts(30, 34, ActivitySample.Type.WALK, 96), GAP);
        assertEquals(List.of(Kind.STAY, Kind.WALK, Kind.STAY), kinds(d));
        Segment walk = d.segments.get(1);
        assertEquals(T0 + 30 * 60_000L, walk.startMillis);
        assertEquals(T0 + 34 * 60_000L, walk.endMillis);
        assertEquals(168, walk.meters, 5);
    }

    @Test
    public void walkNearHomeStaysInTheStayWithoutRecognition() {
        assertEquals(List.of(Kind.STAY), kinds(shortOuting().points, Collections.emptyList()));
        assertEquals(List.of(Kind.STAY), kinds(shortOuting().points, acts(30, 34, ActivitySample.Type.STILL, 96)));
    }

    @Test
    public void stillGapBeforeALongWalkNearbyIsAStay() {
        // 在家 30 分钟没有点，然后在 100 米内来回走 8 分钟，再在家待着；没有活动识别
        Track tr = new Track().at(0, 0).at(30, 0)
                .move(0.7, 120, 15).move(-0.7, 120, 15).move(0.7, 120, 15).move(-0.7, 120, 15)
                .at(120, 0);
        assertEquals(List.of(Kind.STAY, Kind.WALK, Kind.STAY), kinds(tr.points, Collections.emptyList()));
    }

    @Test
    public void pacingIndoorsIsNotCutOut() {
        // 识别成走路，但没离开停留中心 25 米
        Track tr = new Track().at(0, 0).at(30, 0);
        for (int i = 0; i < 6; i++) tr.move(0.8, 24, 12).move(-0.8, 24, 12);
        tr.still(20 * 60, 60);
        assertEquals(List.of(Kind.STAY), kinds(tr.points, acts(30, 35, ActivitySample.Type.WALK, 96)));
    }

    @Test
    public void recognizedWalkBetweenRunsIsKept() {
        Track tr = new Track().at(0, 0).move(3, 20 * 60, 15).move(1.8, 195, 15).move(3, 5 * 60, 15);
        List<ActivitySample> a = new ArrayList<>(acts(0, 19, ActivitySample.Type.RUN, 98));
        a.addAll(acts(20, 23, ActivitySample.Type.WALK, 96));
        a.add(new ActivitySample(T0 + (20 * 60 + 195) * 1000L, ActivitySample.Type.RUN, 98));
        a.addAll(acts(24, 28, ActivitySample.Type.RUN, 98));
        assertEquals(List.of(Kind.RUN, Kind.WALK, Kind.RUN), kinds(tr.points, a));
    }
}
