package io.github.markjoker.timelineplus.coord;

/**
 * 记住最近一次转换：地图读同一个 Location 时会连续调用 getLatitude 和 getLongitude，
 * 这两次（以及之后的重复读取）只需要算一次。每个线程一份，不需要同步。
 */
final class ShiftMemo {
    private Object source;
    private long latBits;
    private long lngBits;
    private final double[] result = new double[2];

    /**
     * 返回 source 这组坐标转换后的 {纬度, 经度}。返回的数组会被下一次调用覆盖，只能马上读取。
     * source 只做引用比较，坐标按位比较（同一个 Location 改了坐标会重新计算）。
     */
    double[] shifted(Object source, double lat, double lng) {
        long lb = Double.doubleToRawLongBits(lat);
        long gb = Double.doubleToRawLongBits(lng);
        if (source != this.source || lb != latBits || gb != lngBits) {
            Gcj02.fromWgs84(lat, lng, result);
            this.source = source;
            latBits = lb;
            lngBits = gb;
        }
        return result;
    }
}
