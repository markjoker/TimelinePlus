package io.github.markjoker.timelineplus.coord;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class Gcj02Test {
    /** 1e-6 度约 0.1 米。 */
    private static final double EPS = 1e-6;

    @Test
    public void shiftsMainlandCoordinates() {
        // 北京天安门附近：期望值与常用 GCJ-02 实现一致（偏移约 +0.0014° 纬度、+0.0062° 经度）
        double[] p = Gcj02.fromWgs84(39.9087, 116.3975);
        assertEquals(39.9101035, p[0], EPS);
        assertEquals(116.4037436, p[1], EPS);
        // 重庆：项目测试设备所在地
        double[] q = Gcj02.fromWgs84(29.573919, 106.400231);
        assertTrue(q[0] < 29.573919);
        assertTrue(q[1] > 106.400231);
    }

    @Test
    public void offsetIsHundredsOfMeters() {
        double[] p = Gcj02.fromWgs84(31.2304, 121.4737);  // 上海
        double north = (p[0] - 31.2304) * 111_000;
        double east = (p[1] - 121.4737) * 111_000 * Math.cos(Math.toRadians(31.2304));
        double meters = Math.hypot(north, east);
        assertTrue("offset " + meters, meters > 300 && meters < 700);
    }

    /**
     * 外框之外不偏移。注意外框是粗略的矩形，还覆盖了朝鲜半岛、东南亚等地，
     * 那些地方会按大陆规则偏移（与常见实现一致，这里不测）。
     */
    @Test
    public void outsideChinaIsUnchanged() {
        double[][] places = {
                {35.6812, 139.7671},   // 东京
                {51.5074, -0.1278},    // 伦敦
                {40.7128, -74.0060},   // 纽约
                {-33.8688, 151.2093},  // 悉尼
        };
        for (double[] c : places) {
            assertFalse(Gcj02.applies(c[0], c[1]));
            assertArrayEquals(c, Gcj02.fromWgs84(c[0], c[1]), 0.0);
        }
    }

    @Test
    public void hongKongMacaoTaiwanAreUnchanged() {
        double[][] places = {
                {22.2783, 114.1747},   // 香港 湾仔
                {22.1987, 113.5439},   // 澳门 半岛
                {25.0330, 121.5654},   // 台北
                {22.6273, 120.3014},   // 高雄
        };
        for (double[] c : places) {
            assertFalse("should be excluded: " + c[0] + "," + c[1], Gcj02.applies(c[0], c[1]));
            assertArrayEquals(c, Gcj02.fromWgs84(c[0], c[1]), 0.0);
        }
    }

    @Test
    public void citiesNextToExcludedRegionsAreShifted() {
        assertTrue(Gcj02.applies(22.5431, 114.0579));  // 深圳 福田
        assertTrue(Gcj02.applies(22.2710, 113.5767));  // 珠海 香洲
        assertTrue(Gcj02.applies(24.4798, 118.0894));  // 厦门
    }

    @Test
    public void invalidInputIsUnchanged() {
        assertFalse(Gcj02.applies(Double.NaN, 116.0));
        assertFalse(Gcj02.applies(39.0, Double.POSITIVE_INFINITY));
        double[] out = new double[2];
        Gcj02.fromWgs84(Double.NaN, 116.0, out);
        assertTrue(Double.isNaN(out[0]));
        assertEquals(116.0, out[1], 0.0);
    }
}
