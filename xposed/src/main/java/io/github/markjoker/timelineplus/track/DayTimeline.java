package io.github.markjoker.timelineplus.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 把一天的轨迹点分成「停留」和「路程」，像 Google 时间轴那样按时间排列。纯 Java，可单元测试。
 *
 * 停留：从某个点开始，之后的点都在 {@link #STAY_RADIUS_METERS} 以内，且持续不少于
 * {@link #STAY_MILLIS}（参考 Li 等人的停留点检测）。静止时 GPS 会暂停，中间没有点，
 * 这段空白前后两点离得近，同样算停留。两次停留之间只移动了不到 {@link #MERGE_STAY_METERS}，合成一次。
 *
 * 路程：停留之间的点。两点间隔超过断开阈值的地方（地铁、隧道）是一段「未记录」，只连一条虚线，
 * 不计距离。有点的部分按速度分出步行、跑步、骑行、乘车：先逐段判断，再把不到
 * {@link #MIN_PIECE_MILLIS} 的小段并进相邻的长段（等红灯、堵车时速度会掉下来），最后合并同类。
 * 只看速度分不清快跑和慢骑、堵车和骑行，这是没有活动识别时的近似。
 */
public final class DayTimeline {
    public static final double STAY_RADIUS_METERS = 100;
    public static final long STAY_MILLIS = 5 * 60_000L;
    public static final double MERGE_STAY_METERS = 200;
    /** 停留两端离中心超过这么远（且超过该点精度）的点算路程，见 {@link #findStays}。 */
    static final double STAY_TRIM_METERS = 25;
    public static final long MIN_PIECE_MILLIS = 3 * 60_000L;

    /** 速度分界（米/秒）：步行 &lt; 2.2（约 8 km/h）≤ 跑步 &lt; 3.4（约 12 km/h）≤ 骑行 &lt; 6.9（约 25 km/h）≤ 乘车。 */
    static final double RUN_MPS = 2.2;
    static final double CYCLE_MPS = 3.4;
    static final double VEHICLE_MPS = 6.9;
    /** 一段里较快的 15% 超过这个速度（约 32 km/h），人力不太可能，算乘车。 */
    static final double VEHICLE_BURST_MPS = 9;

    public enum Kind { STAY, WALK, RUN, CYCLE, VEHICLE, UNKNOWN }

    /** 时间轴上的一项。first..last 是它用到的点（含两端），地图按它画线和定位。 */
    public static final class Segment {
        public final Kind kind;
        public final long startMillis;
        public final long endMillis;
        public final int first;
        public final int last;
        /** 路程的距离（米）；停留为 0；未记录的路程是两端的直线距离，不计入当天总距离。 */
        public final double meters;
        /** 停留的中心（各点的平均位置）；路程为 NaN。 */
        public final double lat;
        public final double lng;

        Segment(Kind kind, long startMillis, long endMillis, int first, int last, double meters,
                double lat, double lng) {
            this.kind = kind;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
            this.first = first;
            this.last = last;
            this.meters = meters;
            this.lat = lat;
            this.lng = lng;
        }

        public long durationMillis() {
            return endMillis - startMillis;
        }

        public boolean isMove() {
            return kind != Kind.STAY;
        }
    }

    public final List<TrackPoint> points;
    public final List<Segment> segments;

    private DayTimeline(List<TrackPoint> points, List<Segment> segments) {
        this.points = points;
        this.segments = segments;
    }

    /** 各种路程（不含未记录的）的总距离，和每日移动图的当天总距离一致。 */
    public double movingMeters() {
        double m = 0;
        for (Segment s : segments) if (s.isMove() && s.kind != Kind.UNKNOWN) m += s.meters;
        return m;
    }

    /** 各种路程（不含未记录的）的总时长。 */
    public long movingMillis() {
        long t = 0;
        for (Segment s : segments) if (s.isMove() && s.kind != Kind.UNKNOWN) t += s.durationMillis();
        return t;
    }

    public int stayCount() {
        int n = 0;
        for (Segment s : segments) if (s.kind == Kind.STAY) n++;
        return n;
    }

    /** @param points 按时间排序的一天的点 */
    public static DayTimeline build(List<TrackPoint> points, long gapMillis) {
        List<TrackPoint> p = Collections.unmodifiableList(new ArrayList<>(points));
        List<int[]> stays = mergeStays(p, findStays(p), gapMillis);
        List<Segment> out = new ArrayList<>();
        int prevEnd = 0;
        for (int[] s : stays) {
            addMoves(p, prevEnd, s[0], gapMillis, out);
            out.add(stay(p, s[0], s[1]));
            prevEnd = s[1];
        }
        addMoves(p, prevEnd, p.size() - 1, gapMillis, out);
        return new DayTimeline(p, Collections.unmodifiableList(out));
    }

    // ---- 停留 ----

    /**
     * 以某个点为锚，后面连续落在半径内的点算一组。锚点在半径边上时，刚到达前和刚离开后的几个路程点
     * 也会落在半径内：两端离这组中心超过 {@link #STAY_TRIM_METERS}（或该点精度）的点去掉，
     * 去掉后不够 {@link #STAY_MILLIS} 的不算停留（停一下就走）。
     */
    static List<int[]> findStays(List<TrackPoint> p) {
        List<int[]> out = new ArrayList<>();
        int n = p.size();
        int i = 0;
        while (i < n) {
            int j = i + 1;
            while (j < n && distance(p.get(i), p.get(j)) <= STAY_RADIUS_METERS) j++;
            if (p.get(j - 1).timeMillis - p.get(i).timeMillis >= STAY_MILLIS) {
                int a = i;
                int b = j - 1;
                double[] c = center(p, a, b);
                while (a < b && awayFrom(p.get(a), c)) a++;
                while (b > a && awayFrom(p.get(b), c)) b--;
                if (p.get(b).timeMillis - p.get(a).timeMillis >= STAY_MILLIS) {
                    out.add(new int[]{a, b});
                    i = j;
                    continue;
                }
            }
            i++;
        }
        return out;
    }

    private static boolean awayFrom(TrackPoint q, double[] center) {
        double limit = Math.max(STAY_TRIM_METERS, q.hasAccuracy() ? q.accuracy : 0);
        return Geo.haversine(q.lat, q.lng, center[0], center[1]) > limit;
    }

    /** 两次停留之间只走了一小段（去楼下取个快递），合成一次停留。 */
    private static List<int[]> mergeStays(List<TrackPoint> p, List<int[]> stays, long gapMillis) {
        List<int[]> out = new ArrayList<>();
        for (int[] s : stays) {
            if (!out.isEmpty()) {
                int[] prev = out.get(out.size() - 1);
                double[] a = center(p, prev[0], prev[1]);
                double[] b = center(p, s[0], s[1]);
                if (Geo.haversine(a[0], a[1], b[0], b[1]) <= STAY_RADIUS_METERS
                        && pathMeters(p, prev[1], s[0], gapMillis) < MERGE_STAY_METERS) {
                    prev[1] = s[1];
                    continue;
                }
            }
            out.add(new int[]{s[0], s[1]});
        }
        return out;
    }

    private static Segment stay(List<TrackPoint> p, int first, int last) {
        double[] c = center(p, first, last);
        return new Segment(Kind.STAY, p.get(first).timeMillis, p.get(last).timeMillis, first, last, 0, c[0], c[1]);
    }

    private static double[] center(List<TrackPoint> p, int first, int last) {
        double lat = 0;
        double lng = 0;
        for (int k = first; k <= last; k++) {
            lat += p.get(k).lat;
            lng += p.get(k).lng;
        }
        int n = last - first + 1;
        return new double[]{lat / n, lng / n};
    }

    // ---- 路程 ----

    /** a..b（含两端）之间的路程：a 是上一个停留的最后一点（或第一个点），b 是下一个停留的第一点（或最后一点）。 */
    private static void addMoves(List<TrackPoint> p, int a, int b, long gapMillis, List<Segment> out) {
        if (b <= a) return;
        int chunkStart = a;
        for (int k = a; k < b; k++) {
            TrackPoint x = p.get(k);
            TrackPoint y = p.get(k + 1);
            if (TrackSegments.sameSegment(x, y, gapMillis)) continue;
            classify(p, chunkStart, k, gapMillis, out);
            out.add(new Segment(Kind.UNKNOWN, x.timeMillis, y.timeMillis, k, k + 1, distance(x, y),
                    Double.NaN, Double.NaN));
            chunkStart = k + 1;
        }
        classify(p, chunkStart, b, gapMillis, out);
    }

    /** 一段连续的点（first..last）按速度分成若干路程。 */
    private static void classify(List<TrackPoint> p, int first, int last, long gapMillis, List<Segment> out) {
        if (last <= first) return;
        // 1. 每一步按速度归类，相同的连成一片
        List<int[]> pieces = new ArrayList<>();  // {first, last, kind}
        for (int k = first; k < last; k++) {
            Kind kind = kindOf(speed(p.get(k), p.get(k + 1), gapMillis));
            int[] cur = pieces.isEmpty() ? null : pieces.get(pieces.size() - 1);
            if (cur != null && cur[2] == kind.ordinal()) {
                cur[1] = k + 1;
            } else {
                pieces.add(new int[]{k, k + 1, kind.ordinal()});
            }
        }
        // 2. 太短的一片并进相邻较长的一片，直到都够长或只剩一片
        while (pieces.size() > 1) {
            int shortest = -1;
            long shortestMs = Long.MAX_VALUE;
            for (int i = 0; i < pieces.size(); i++) {
                long ms = millis(p, pieces.get(i));
                if (ms < shortestMs) {
                    shortestMs = ms;
                    shortest = i;
                }
            }
            if (shortestMs >= MIN_PIECE_MILLIS) break;
            int left = shortest - 1;
            int right = shortest + 1;
            int into;
            if (left < 0) {
                into = right;
            } else if (right >= pieces.size()) {
                into = left;
            } else {
                into = millis(p, pieces.get(left)) >= millis(p, pieces.get(right)) ? left : right;
            }
            int[] s = pieces.get(shortest);
            int[] t = pieces.get(into);
            t[0] = Math.min(t[0], s[0]);
            t[1] = Math.max(t[1], s[1]);
            pieces.remove(shortest);
        }
        // 3. 每片按整体速度重新定类，再合并相邻同类
        List<Segment> local = new ArrayList<>();
        for (int[] piece : pieces) {
            Kind kind = pieceKind(p, piece[0], piece[1], gapMillis);
            Segment prev = local.isEmpty() ? null : local.get(local.size() - 1);
            if (prev != null && prev.kind == kind) {
                local.set(local.size() - 1, move(p, kind, prev.first, piece[1], gapMillis));
            } else {
                local.add(move(p, kind, piece[0], piece[1], gapMillis));
            }
        }
        out.addAll(local);
    }

    private static Kind pieceKind(List<TrackPoint> p, int first, int last, long gapMillis) {
        long ms = p.get(last).timeMillis - p.get(first).timeMillis;
        double meters = pathMeters(p, first, last, gapMillis);
        double avg = ms > 0 ? meters / (ms / 1000.0) : 0;
        double[] speeds = new double[last - first];
        for (int k = first; k < last; k++) speeds[k - first] = speed(p.get(k), p.get(k + 1), gapMillis);
        Arrays.sort(speeds);
        double p85 = speeds[(int) Math.floor(0.85 * (speeds.length - 1))];
        if (p85 >= VEHICLE_BURST_MPS) return Kind.VEHICLE;
        return kindOf(avg);
    }

    static Kind kindOf(double mps) {
        if (mps >= VEHICLE_MPS) return Kind.VEHICLE;
        if (mps >= CYCLE_MPS) return Kind.CYCLE;
        if (mps >= RUN_MPS) return Kind.RUN;
        return Kind.WALK;
    }

    private static Segment move(List<TrackPoint> p, Kind kind, int first, int last, long gapMillis) {
        return new Segment(kind, p.get(first).timeMillis, p.get(last).timeMillis, first, last,
                pathMeters(p, first, last, gapMillis), Double.NaN, Double.NaN);
    }

    private static long millis(List<TrackPoint> p, int[] piece) {
        return p.get(piece[1]).timeMillis - p.get(piece[0]).timeMillis;
    }

    private static double speed(TrackPoint a, TrackPoint b, long gapMillis) {
        long ms = b.timeMillis - a.timeMillis;
        return ms > 0 ? TrackSegments.stepMeters(a, b, gapMillis) / (ms / 1000.0) : 0;
    }

    private static double pathMeters(List<TrackPoint> p, int first, int last, long gapMillis) {
        double m = 0;
        for (int k = first; k < last; k++) m += TrackSegments.stepMeters(p.get(k), p.get(k + 1), gapMillis);
        return m;
    }

    private static double distance(TrackPoint a, TrackPoint b) {
        return Geo.haversine(a.lat, a.lng, b.lat, b.lng);
    }
}
