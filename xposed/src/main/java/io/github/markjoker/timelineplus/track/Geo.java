package io.github.markjoker.timelineplus.track;

/** 地理计算。纯 Java，可单元测试。 */
public final class Geo {
    private static final double EARTH_RADIUS_METERS = 6371008.8;

    private Geo() {
    }

    /** 两点之间的大圆距离（米）。 */
    public static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = p2 - p1;
        double dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
