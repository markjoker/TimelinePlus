package io.github.markjoker.timelineplus.recorder;

import io.github.markjoker.timelineplus.track.Geo;

/**
 * 决定一个卫星定位要不要存成轨迹点（参考 GPSLogger 的距离过滤和 OsmAnd 的最小位移）。
 * 调用方只交来已经通过本轮精度判断的卫星定位。纯 Java，可单元测试；不是线程安全的。
 *
 * 规则，按顺序：
 * 1. 没有精度或精度差于 100 米的不记（和概览页的距离统计一致）。
 * 2. 第一个点总是记。
 * 3. 离上一个记录点不到 5 秒的不记。「保持 GPS 开启」时每秒一个定位，开车时每秒约走 30 米，
 *    只按距离过滤几乎每个都会记下来。
 * 4. 离上一个记录点的距离不小于「记录距离」和本点精度中的较大值时记。
 *    户外精度 3–5 米时按设置值生效；室内精度 30 米时要走出 30 米才算移动，静止时的漂移不会记成路线。
 * 5. 没移动，但离上一个记录点已超过 10 分钟时也记一个，用来标出停留了多久。
 *
 * 系统时间往回调过（新点比上一个点早）时，从新点重新开始。
 */
final class TrackFilter {
    static final float MAX_ACCURACY_METERS = DistanceMeter.MAX_ACCURACY_METERS;
    static final long MIN_INTERVAL_MILLIS = 5_000L;
    static final long STAY_MILLIS = 10 * 60_000L;

    private boolean hasLast;
    private long lastTime;
    private double lastLat;
    private double lastLng;

    /** 判断并在要记录时更新"上一个记录点"。 */
    boolean accept(long timeMillis, double lat, double lng, float accuracy, int distanceMeters) {
        if (!(accuracy >= 0) || accuracy > MAX_ACCURACY_METERS) return false;
        if (hasLast && timeMillis >= lastTime) {
            long dt = timeMillis - lastTime;
            if (dt < MIN_INTERVAL_MILLIS) return false;
            double d = Geo.haversine(lastLat, lastLng, lat, lng);
            boolean moved = d >= Math.max(distanceMeters, accuracy);
            if (!moved && dt < STAY_MILLIS) return false;
        }
        hasLast = true;
        lastTime = timeMillis;
        lastLat = lat;
        lastLng = lng;
        return true;
    }
}
