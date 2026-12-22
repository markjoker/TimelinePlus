package io.github.markjoker.timelineplus.recorder;

import io.github.markjoker.timelineplus.track.Geo;

/**
 * 累计移动距离，只用于概览页显示。
 *
 * 静止时 GPS 定位也会在几米到几十米内抖动，直接累加会越加越多。
 * 这里只在新点离上一个基准点超过两者精度中的较大值时才计入并移动基准点；
 * 精度太差的点不参与。
 */
final class DistanceMeter {
    static final float MAX_ACCURACY_METERS = 100f;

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
        return Geo.haversine(lat1, lng1, lat2, lng2);
    }
}
