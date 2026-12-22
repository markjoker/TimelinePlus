package io.github.markjoker.timelineplus.track;

/**
 * 一个轨迹点。坐标是 WGS-84（GPS 原始坐标，GPX 也规定用它），只在高德等国内地图上显示时才转换。
 * 可选项没有时：浮点为 NaN，卫星数为 -1。纯 Java，GMS 进程和模块 app 共用。
 */
public final class TrackPoint {
    /** 本机 GPS 打点记录的。 */
    public static final int SOURCE_LOCAL = 0;
    /** 从 GPX 文件导入的。 */
    public static final int SOURCE_GPX = 1;

    /** UTC 毫秒，也是数据库主键：同一毫秒只保留一个点。 */
    public final long timeMillis;
    public final double lat;
    public final double lng;
    /** 水平精度（米）。 */
    public final float accuracy;
    /** 海拔（米），优先平均海平面高度。 */
    public final double altitude;
    /** 速度（米/秒）。 */
    public final float speed;
    /** 方向（度，0–360，正北为 0）。 */
    public final float bearing;
    /** 参与定位的卫星数。 */
    public final int satellites;
    public final int source;

    public TrackPoint(long timeMillis, double lat, double lng, float accuracy, double altitude,
                      float speed, float bearing, int satellites, int source) {
        this.timeMillis = timeMillis;
        this.lat = lat;
        this.lng = lng;
        this.accuracy = accuracy;
        this.altitude = altitude;
        this.speed = speed;
        this.bearing = bearing;
        this.satellites = satellites;
        this.source = source;
    }

    /** 只有时间和坐标的点，测试和导入时用。 */
    public static TrackPoint basic(long timeMillis, double lat, double lng, float accuracy) {
        return new TrackPoint(timeMillis, lat, lng, accuracy, Double.NaN, Float.NaN, Float.NaN, -1, SOURCE_LOCAL);
    }

    public boolean hasAccuracy() {
        return accuracy >= 0;
    }

    /** 坐标在合法范围内（导入的文件可能有坏数据）。 */
    public static boolean validCoordinate(double lat, double lng) {
        return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 && !(lat == 0 && lng == 0);
    }
}
