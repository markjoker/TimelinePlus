package io.github.markjoker.timelineplus.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.github.markjoker.timelineplus.track.DayTimeline.Kind;
import io.github.markjoker.timelineplus.track.DayTimeline.Segment;

/** 用真实记录检查停留和路程的划分（数据见 resources/tracks）。 */
public class DayTimelineRealTest {
    private static final long GAP = TrackSegments.MIN_GAP_MILLIS;
    private static final long T0 = 1_767_571_200_000L;  // 2026-01-05 08:00 北京时间

    static List<TrackPoint> load(String name) throws IOException {
        List<TrackPoint> out = new ArrayList<>();
        try (InputStream in = DayTimelineRealTest.class.getResourceAsStream("/tracks/" + name);
             BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] f = line.split(",", -1);
                float acc = f[3].isEmpty() ? Float.NaN : Float.parseFloat(f[3]);
                float spd = f[4].isEmpty() ? Float.NaN : Float.parseFloat(f[4]);
                out.add(new TrackPoint(T0 + Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                        acc, Double.NaN, spd, Float.NaN, -1, TrackPoint.SOURCE_LOCAL));
            }
        }
        return out;
    }

    static String describe(DayTimeline d) {
        StringBuilder sb = new StringBuilder();
        for (Segment s : d.segments) {
            sb.append(s.kind).append(' ').append((s.startMillis - T0) / 1000).append("s-")
                    .append((s.endMillis - T0) / 1000).append("s ").append(Math.round(s.meters)).append("m pts ")
                    .append(s.first).append('-').append(s.last).append('\n');
        }
        return sb.toString();
    }

    @Test
    public void walkAroundAPondIsATripNotAStay() throws IOException {
        List<TrackPoint> p = load("pond_loop.csv");
        DayTimeline d = DayTimeline.build(p, GAP);
        // 18:09–18:27 一直在走（约 15 秒一个点、速度 1 米/秒左右），中间不能有停留
        long walkStart = p.get(4).timeMillis;   // 18:09:19
        long walkEnd = p.get(53).timeMillis;    // 18:27:15
        for (Segment s : d.segments) {
            if (s.kind != Kind.STAY) continue;
            boolean overlaps = s.startMillis < walkEnd - 60_000 && s.endMillis > walkStart + 60_000;
            assertTrue("stay inside the walk:\n" + describe(d), !overlaps);
        }
        // 开头在家 3 个多小时（GPS 静止暂停，只有两头的点）：是停留，不是未记录的路程
        assertEquals(describe(d), Kind.STAY, d.segments.get(0).kind);
        assertTrue(describe(d), d.movingMeters() > 800);
    }
}
