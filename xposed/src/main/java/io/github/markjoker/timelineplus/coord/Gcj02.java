package io.github.markjoker.timelineplus.coord;

/**
 * WGS-84 → GCJ-02（国内地图使用的加偏坐标）。
 *
 * 偏移公式是国内地图应用普遍使用的公开近似算法（基于克拉索夫斯基椭球），
 * 误差在几米以内。只在中国大陆范围内偏移，港澳台由 {@link ExcludedRegions} 排除。
 * 纯 Java，可单元测试。
 */
public final class Gcj02 {
    /** 克拉索夫斯基椭球长半轴（米）和第一偏心率的平方。 */
    private static final double SEMI_MAJOR_AXIS = 6378245.0;
    private static final double ECCENTRICITY_SQ = 0.00669342162296594323;

    /** 需要偏移的粗略外框（含港澳台，再由排除区域精确剔除）。 */
    private static final double MIN_LAT = 0.8293;
    private static final double MAX_LAT = 55.8271;
    private static final double MIN_LNG = 72.004;
    private static final double MAX_LNG = 137.8347;

    private Gcj02() {
    }

    /** 这个 WGS-84 坐标在谷歌地图上是否需要偏移。NaN、无穷大和外框外都不需要。 */
    public static boolean applies(double lat, double lng) {
        boolean inBox = lat >= MIN_LAT && lat <= MAX_LAT && lng >= MIN_LNG && lng <= MAX_LNG;
        return inBox && !ExcludedRegions.contains(lat, lng);
    }

    /** 转换结果写进 out[0]（纬度）、out[1]（经度）；不需要偏移时原样写回。不分配内存，适合热路径。 */
    public static void fromWgs84(double lat, double lng, double[] out) {
        if (!applies(lat, lng)) {
            out[0] = lat;
            out[1] = lng;
            return;
        }
        // 以 (105°E, 35°N) 为原点的经纬度差，公式里 x 是经度、y 是纬度
        double x = lng - 105.0;
        double y = lat - 35.0;
        double northMeters = northOffset(x, y);
        double eastMeters = eastOffset(x, y);

        double phi = Math.toRadians(lat);
        double w = 1.0 - ECCENTRICITY_SQ * Math.sin(phi) * Math.sin(phi);
        double sqrtW = Math.sqrt(w);
        // 子午圈曲率半径 M 和卯酉圈曲率半径 N，把米换算成度
        double meridianRadius = SEMI_MAJOR_AXIS * (1.0 - ECCENTRICITY_SQ) / (w * sqrtW);
        double primeVerticalRadius = SEMI_MAJOR_AXIS / sqrtW;
        out[0] = lat + Math.toDegrees(northMeters / meridianRadius);
        out[1] = lng + Math.toDegrees(eastMeters / (primeVerticalRadius * Math.cos(phi)));
    }

    /** 便捷版本，返回 {纬度, 经度}。 */
    public static double[] fromWgs84(double lat, double lng) {
        double[] out = new double[2];
        fromWgs84(lat, lng, out);
        return out;
    }

    private static double northOffset(double x, double y) {
        return -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
                + waves(x, 20.0, 6.0, 20.0, 2.0)
                + waves(y, 20.0, 1.0, 40.0, 1.0 / 3.0)
                + waves(y, 160.0, 1.0 / 12.0, 320.0, 1.0 / 30.0);
    }

    private static double eastOffset(double x, double y) {
        return 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
                + waves(x, 20.0, 6.0, 20.0, 2.0)
                + waves(x, 20.0, 1.0, 40.0, 1.0 / 3.0)
                + waves(x, 150.0, 1.0 / 12.0, 300.0, 1.0 / 30.0);
    }

    /** 两个正弦项之和再乘 2/3：a1·sin(k1·t·π) + a2·sin(k2·t·π)。 */
    private static double waves(double t, double a1, double k1, double a2, double k2) {
        return (a1 * Math.sin(k1 * t * Math.PI) + a2 * Math.sin(k2 * t * Math.PI)) * 2.0 / 3.0;
    }
}
