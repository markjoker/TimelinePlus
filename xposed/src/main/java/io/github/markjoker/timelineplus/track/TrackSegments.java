package io.github.markjoker.timelineplus.track;

/**
 * 轨迹分段和距离规则，地图、每日移动图和 GPX 导出共用。纯 Java，可单元测试。
 *
 * 两点间隔太久（GPS 暂停、没信号、坐地铁）就算断开：显示和导出时另起一段，
 * 计算距离时这两点之间的直线不计入，避免画出或算出一条穿过城市的假路线。
 */
public final class TrackSegments {
    /** 断开的最短间隔：6 分钟（和 OsmAnd 的默认值相同）。 */
    public static final long MIN_GAP_MILLIS = 6 * 60_000L;

    private TrackSegments() {
    }

    /**
     * 按定位间隔算断开阈值：至少 6 分钟，间隔设得很长时取间隔的 2.5 倍，
     * 让正常的相邻两轮不会被拆开。
     */
    public static long gapMillis(int intervalSeconds) {
        return Math.max(MIN_GAP_MILLIS, intervalSeconds * 2500L);
    }

    /** b 紧接在 a 后面时，它们是否在同一段里。 */
    public static boolean sameSegment(TrackPoint a, TrackPoint b, long gapMillis) {
        long dt = b.timeMillis - a.timeMillis;
        return dt >= 0 && dt <= gapMillis;
    }

    /**
     * 相邻两点之间计入的距离（米）。不在同一段里时为 0；距离不超过两点精度的较大值时
     * 也为 0，那是静止时的漂移（停留时每 10 分钟记一个点，这些点之间不该有距离）。
     */
    public static double stepMeters(TrackPoint a, TrackPoint b, long gapMillis) {
        if (!sameSegment(a, b, gapMillis)) return 0;
        double d = Geo.haversine(a.lat, a.lng, b.lat, b.lng);
        float noise = Math.max(a.hasAccuracy() ? a.accuracy : 0, b.hasAccuracy() ? b.accuracy : 0);
        return d > noise ? d : 0;
    }
}
