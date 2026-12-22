package io.github.markjoker.timelineplus.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 把一天的轨迹点分成「停留」和「路程」，像 Google 时间轴那样按时间排列。纯 Java，可单元测试。
 *
 * 停留：从某个点开始，之后的点都在 {@link #STAY_RADIUS_METERS} 以内，且持续不少于
 * {@link #STAY_MILLIS}（参考 Li 等人的停留点检测）；但这段时间里一直在走的（绕池塘一圈）不算。静止时 GPS 会暂停，中间没有点，
 * 这段空白前后两点离得近，同样算停留。两次停留之间只移动了不到 {@link #MERGE_STAY_METERS}，合成一次。
 *
 * 路程：停留之间的点。两点间隔超过断开阈值的地方（地铁、隧道）是一段「未记录」，只连一条虚线，
 * 不计距离。有点的部分分出步行、跑步、骑行、乘车：先逐段判断，再把不到
 * {@link #MIN_PIECE_MILLIS} 的小段并进相邻的长段（等红灯、堵车时速度会掉下来），最后合并同类。
 *
 * 有 Google Play 服务的活动识别结果（{@link ActivitySample}）时优先用它：一段里有结果覆盖的时间过半，
 * 就按结果里占时间最多的那种；「用脚移动」再按速度分走和跑。识别成步行、跑步或骑行，但 GPS 速度明显是车速的，
 * 仍算乘车。没有结果（手机没有 Google Play 服务、没给权限、旧数据）时只按速度判断，
 * 这时分不清快跑和慢骑、堵车和骑行。
 */
public final class DayTimeline {
    public static final double STAY_RADIUS_METERS = 100;
    public static final long STAY_MILLIS = 5 * 60_000L;
    public static final double MERGE_STAY_METERS = 200;
    /** 停留两端离中心超过这么远（且超过该点精度）的点算路程，见 {@link #findStays}。 */
    static final double STAY_TRIM_METERS = 25;
    /** 一步的速度不低于这个（约 1.8 km/h，慢走也够）算在走，见 {@link #keepsMoving}。 */
    static final double MOVING_MPS = 0.5;
    public static final long MIN_PIECE_MILLIS = 3 * 60_000L;

    /** 速度分界（米/秒）：步行 &lt; 2.2（约 8 km/h）≤ 跑步 &lt; 3.4（约 12 km/h）≤ 骑行 &lt; 6.9（约 25 km/h）≤ 乘车。 */
    static final double RUN_MPS = 2.2;
    static final double CYCLE_MPS = 3.4;
    static final double VEHICLE_MPS = 6.9;
    /** 一段里较快的 15% 超过这个速度（约 32 km/h），人力不太可能，算乘车。 */
    static final double VEHICLE_BURST_MPS = 9;
    /** 活动识别结果往后管多久：手机移动时 Google Play 服务大约每半分钟给一次。 */
    static final long ACTIVITY_MAX_AGE_MILLIS = 3 * 60_000L;
    /** 可能性低于这个的结果不用。 */
    static final int ACTIVITY_MIN_CONFIDENCE = 50;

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
        return build(points, Collections.emptyList(), gapMillis);
    }

    /**
     * @param points     按时间排序的一天的点
     * @param activities 按时间排序的活动识别结果（可以为空），时间范围要比点稍宽，开头的路程才有结果可用
     */
    public static DayTimeline build(List<TrackPoint> points, List<ActivitySample> activities, long gapMillis) {
        List<TrackPoint> p = Collections.unmodifiableList(new ArrayList<>(points));
        List<ActivitySample> acts = activities;
        List<int[]> stays = mergeStays(p, findStays(p, gapMillis), gapMillis);
        List<Segment> out = new ArrayList<>();
        int prevEnd = 0;
        for (int[] s : stays) {
            addMoves(p, acts, prevEnd, s[0], gapMillis, out);
            out.add(stay(p, s[0], s[1]));
            prevEnd = s[1];
        }
        addMoves(p, acts, prevEnd, p.size() - 1, gapMillis, out);
        return new DayTimeline(p, Collections.unmodifiableList(out));
    }

    // ---- 停留 ----

    /**
     * 以某个点为锚，后面连续落在半径内的点算一组。锚点在半径边上时，刚到达前和刚离开后的几个路程点
     * 也会落在半径内：两端离这组中心超过 {@link #STAY_TRIM_METERS}（或该点精度）的点去掉，
     * 去掉后不够 {@link #STAY_MILLIS} 的不算停留（停一下就走）。
     */
    static List<int[]> findStays(List<TrackPoint> p, long gapMillis) {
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
                // 只去掉紧挨着的路程点；和里面的点隔了很久的（GPS 静止暂停前后）是在这里待着
                while (a < b && awayFrom(p.get(a), c) && p.get(a + 1).timeMillis - p.get(a).timeMillis < STAY_MILLIS) a++;
                while (b > a && awayFrom(p.get(b), c) && p.get(b).timeMillis - p.get(b - 1).timeMillis < STAY_MILLIS) b--;
                if (p.get(b).timeMillis - p.get(a).timeMillis >= STAY_MILLIS && !keepsMoving(p, a, b, gapMillis)) {
                    out.add(new int[]{a, b});
                    i = j;
                    continue;
                }
            }
            i++;
        }
        return out;
    }

    /**
     * first..last 这段里是不是一直在走：绕池塘、在操场上转圈时，所有点都在 100 米内，但人没停下。
     * 每一步按速度算，至少 {@link #MOVING_MPS} 的算在走；在走的时间够 {@link #MIN_PIECE_MILLIS}，
     * 并且占了有点的时间（不含 GPS 暂停的空白）的一半以上，就不是停留。
     * 在商店里逛几分钟、待了半小时的，走的时间占不到一半，仍算停留。
     */
    private static boolean keepsMoving(List<TrackPoint> p, int first, int last, long gapMillis) {
        long moving = 0;
        long tracked = 0;
        for (int k = first; k < last; k++) {
            TrackPoint x = p.get(k);
            TrackPoint y = p.get(k + 1);
            if (!TrackSegments.sameSegment(x, y, gapMillis)) continue;
            long dt = y.timeMillis - x.timeMillis;
            tracked += dt;
            if (speed(x, y, gapMillis) >= MOVING_MPS) moving += dt;
        }
        return moving >= MIN_PIECE_MILLIS && moving * 2 >= tracked;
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

    /** 停留的中心：各点经纬度分别取中位数。比平均值稳：刚到和要走时的几个路程点拉不偏它。 */
    private static double[] center(List<TrackPoint> p, int first, int last) {
        int n = last - first + 1;
        double[] lat = new double[n];
        double[] lng = new double[n];
        for (int k = first; k <= last; k++) {
            lat[k - first] = p.get(k).lat;
            lng[k - first] = p.get(k).lng;
        }
        return new double[]{median(lat), median(lng)};
    }

    private static double median(double[] v) {
        Arrays.sort(v);
        int n = v.length;
        return n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2;
    }

    // ---- 路程 ----

    /** a..b（含两端）之间的路程：a 是上一个停留的最后一点（或第一个点），b 是下一个停留的第一点（或最后一点）。 */
    private static void addMoves(List<TrackPoint> p, List<ActivitySample> acts, int a, int b, long gapMillis,
                                 List<Segment> out) {
        if (b <= a) return;
        int chunkStart = a;
        for (int k = a; k < b; k++) {
            TrackPoint x = p.get(k);
            TrackPoint y = p.get(k + 1);
            if (TrackSegments.sameSegment(x, y, gapMillis)) continue;
            classify(p, acts, chunkStart, k, gapMillis, out);
            out.add(new Segment(Kind.UNKNOWN, x.timeMillis, y.timeMillis, k, k + 1, distance(x, y),
                    Double.NaN, Double.NaN));
            chunkStart = k + 1;
        }
        classify(p, acts, chunkStart, b, gapMillis, out);
    }

    /** 一段连续的点（first..last）分成若干路程。 */
    private static void classify(List<TrackPoint> p, List<ActivitySample> acts, int first, int last,
                                 long gapMillis, List<Segment> out) {
        if (last <= first) return;
        // 1. 每一步归类，相同的连成一片。整段有活动识别结果覆盖的时间过半才用结果，
        //    否则整段按速度：只有零星几次结果时，不该把一段匀速的路程切成两种
        boolean useActivity = coverage(p, acts, first, last) * 2 >= p.get(last).timeMillis - p.get(first).timeMillis;
        List<int[]> pieces = new ArrayList<>();  // {first, last, kind}
        for (int k = first; k < last; k++) {
            double v = speed(p.get(k), p.get(k + 1), gapMillis);
            Kind byActivity = useActivity ? kindOf(activityAt(acts, midTime(p, k)), v) : null;
            Kind kind = byActivity != null ? byActivity : kindOf(v);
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
            Kind kind = pieceKind(p, acts, piece[0], piece[1], gapMillis);
            Segment prev = local.isEmpty() ? null : local.get(local.size() - 1);
            if (prev != null && prev.kind == kind) {
                local.set(local.size() - 1, move(p, kind, prev.first, piece[1], gapMillis));
            } else {
                local.add(move(p, kind, piece[0], piece[1], gapMillis));
            }
        }
        out.addAll(local);
    }

    private static Kind pieceKind(List<TrackPoint> p, List<ActivitySample> acts, int first, int last,
                                  long gapMillis) {
        long ms = p.get(last).timeMillis - p.get(first).timeMillis;
        double meters = pathMeters(p, first, last, gapMillis);
        double avg = ms > 0 ? meters / (ms / 1000.0) : 0;
        double[] speeds = new double[last - first];
        for (int k = first; k < last; k++) speeds[k - first] = speed(p.get(k), p.get(k + 1), gapMillis);
        Arrays.sort(speeds);
        double p85 = speeds[(int) Math.floor(0.85 * (speeds.length - 1))];
        boolean carSpeed = p85 >= VEHICLE_BURST_MPS;
        // 活动识别：按每一步的时长投票，有结果覆盖的时间过半才用
        long[] votes = new long[ActivitySample.Type.values().length];
        long covered = 0;
        for (int k = first; k < last; k++) {
            ActivitySample a = activityAt(acts, midTime(p, k));
            if (a == null || a.type == ActivitySample.Type.STILL) continue;
            long dt = p.get(k + 1).timeMillis - p.get(k).timeMillis;
            votes[a.type.ordinal()] += dt;
            covered += dt;
        }
        if (covered > 0 && covered * 2 >= ms) {
            int best = 0;
            for (int i = 1; i < votes.length; i++) if (votes[i] > votes[best]) best = i;
            Kind kind = kindOf(new ActivitySample(0, ActivitySample.Type.values()[best], 100), avg);
            // 手机在口袋里晃，坐车时也可能被认成走路或骑车；GPS 速度是车速的，以速度为准
            if (kind != Kind.VEHICLE && carSpeed) return Kind.VEHICLE;
            return kind;
        }
        if (carSpeed) return Kind.VEHICLE;
        return kindOf(avg);
    }

    /** 活动识别结果对应的路程类型：「用脚移动」按速度分走和跑；静止或没有结果返回 null。 */
    private static Kind kindOf(ActivitySample a, double mps) {
        if (a == null) return null;
        switch (a.type) {
            case WALK: return Kind.WALK;
            case RUN: return Kind.RUN;
            case FOOT: return mps >= RUN_MPS ? Kind.RUN : Kind.WALK;
            case CYCLE: return Kind.CYCLE;
            case VEHICLE: return Kind.VEHICLE;
            default: return null;
        }
    }

    /**
     * t 时刻的活动识别结果：取 t 之前最近、不超过 {@link #ACTIVITY_MAX_AGE_MILLIS} 的一次；
     * 没有时取 t 之后一分钟内的一次（刚开始移动时，第一次结果可能晚一点到）。可能性太低的不用。
     */
    static ActivitySample activityAt(List<ActivitySample> acts, long t) {
        if (acts == null || acts.isEmpty()) return null;
        int lo = 0;
        int hi = acts.size() - 1;
        int before = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (acts.get(mid).timeMillis <= t) {
                before = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        ActivitySample a = before >= 0 ? acts.get(before) : null;
        if (a == null || t - a.timeMillis > ACTIVITY_MAX_AGE_MILLIS) {
            int after = before + 1;
            a = after < acts.size() && acts.get(after).timeMillis - t <= 60_000L ? acts.get(after) : null;
        }
        return a != null && a.confidence >= ACTIVITY_MIN_CONFIDENCE ? a : null;
    }

    /** first..last 里有活动识别结果（不算静止）覆盖的时长。 */
    private static long coverage(List<TrackPoint> p, List<ActivitySample> acts, int first, int last) {
        if (acts == null || acts.isEmpty()) return 0;
        long covered = 0;
        for (int k = first; k < last; k++) {
            ActivitySample a = activityAt(acts, midTime(p, k));
            if (a != null && a.type != ActivitySample.Type.STILL) {
                covered += p.get(k + 1).timeMillis - p.get(k).timeMillis;
            }
        }
        return covered;
    }

    private static long midTime(List<TrackPoint> p, int k) {
        return (p.get(k).timeMillis + p.get(k + 1).timeMillis) / 2;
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
