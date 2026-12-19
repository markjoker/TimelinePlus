package io.github.markjoker.timelineplus.gps;

/**
 * 累计移动距离，只用于概览页显示。
 *
 * 静止时 GPS 定位也会在几米到几十米内抖动，直接累加会越加越多。
 * 这里只在新点离上一个基准点超过两者精度中的较大值时才计入并移动基准点；
 * 精度太差的点不参与。
 */
final class DistanceMeter {
    static final float MAX_ACCURACY_METERS = 100f;
    private static final double EARTH_RADIUS_METERS = 6371008.8;

    private boolean hasAnchor;
    private double anchorLat;
    private double anchorLng;
    private float anchorAccuracy;
    private double totalMeters;

    void reset() {
        hasAnchor = false;
        totalMeters = 0;
    }

    double totalMeters() {
        return totalMeters;
    }

    /** 加入一个定位点，返回累计距离。 */
    double add(double lat, double lng, float accuracy) {
        if (!(accuracy >= 0) || accuracy > MAX_ACCURACY_METERS) return totalMeters;
        if (!hasAnchor) {
            setAnchor(lat, lng, accuracy);
            return totalMeters;
        }
        double d = haversine(anchorLat, anchorLng, lat, lng);
        if (d > Math.max(anchorAccuracy, accuracy)) {
            totalMeters += d;
            setAnchor(lat, lng, accuracy);
        }
        return totalMeters;
    }

    private void setAnchor(double lat, double lng, float accuracy) {
        hasAnchor = true;
        anchorLat = lat;
        anchorLng = lng;
        anchorAccuracy = accuracy;
    }

    static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = p2 - p1;
        double dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
