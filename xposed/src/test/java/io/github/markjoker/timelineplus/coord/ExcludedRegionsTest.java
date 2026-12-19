package io.github.markjoker.timelineplus.coord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ExcludedRegionsTest {
    @Test
    public void bundledResourceHasAllThreeRegions() {
        List<ExcludedRegions.Polygon> polygons = ExcludedRegions.polygons();
        Set<String> regions = new HashSet<>();
        for (ExcludedRegions.Polygon p : polygons) regions.add(p.region);
        assertEquals(Set.of("HK", "MO", "TW"), regions);
    }

    @Test
    public void containsKnownPlaces() {
        assertTrue(ExcludedRegions.contains(22.3193, 114.1694));  // 香港 旺角
        assertTrue(ExcludedRegions.contains(22.2867, 113.9434));  // 香港 大屿山
        assertTrue(ExcludedRegions.contains(22.1569, 113.5590));  // 澳门 氹仔
        assertTrue(ExcludedRegions.contains(24.1477, 120.6736));  // 台中
        assertTrue(ExcludedRegions.contains(24.4329, 118.3167));  // 金门
        assertFalse(ExcludedRegions.contains(22.5431, 114.0579)); // 深圳
        assertFalse(ExcludedRegions.contains(22.2710, 113.5767)); // 珠海
        assertFalse(ExcludedRegions.contains(39.9087, 116.3975)); // 北京
    }

    @Test
    public void parsesHolesAndBounds() throws IOException {
        // 10×10 的方块，中间挖掉 4×4
        List<ExcludedRegions.Polygon> ps = parse(
                "# comment\n"
                        + "region T 1\n"
                        + "polygon\n"
                        + "ring 0,0 0,10 10,10 10,0 0,0\n"
                        + "ring 3,3 3,7 7,7 7,3\n");
        assertEquals(1, ps.size());
        ExcludedRegions.Polygon p = ps.get(0);
        assertEquals(2, p.rings.size());
        assertEquals(0, p.minLat, 0);
        assertEquals(10, p.maxLng, 0);
        assertTrue(p.contains(1, 1));
        assertTrue(p.contains(9, 5));
        assertFalse(p.contains(5, 5));   // 在空洞里
        assertFalse(p.contains(11, 5));  // 在外面
    }

    @Test
    public void windingNumberWorksForBothOrientations() {
        double[] ccw = {0, 0, 0, 10, 10, 10, 10, 0};
        double[] cw = {0, 0, 10, 0, 10, 10, 0, 10};
        assertNotEquals(0, ExcludedRegions.winding(ccw, 5, 5));
        assertNotEquals(0, ExcludedRegions.winding(cw, 5, 5));
        assertEquals(0, ExcludedRegions.winding(ccw, 15, 5));
        assertEquals(0, ExcludedRegions.winding(cw, 5, -1));
        // 凹多边形（U 形）：凹口处在外面
        double[] u = {0, 0, 10, 0, 10, 3, 3, 3, 3, 7, 10, 7, 10, 10, 0, 10};
        assertNotEquals(0, ExcludedRegions.winding(u, 1, 5));
        assertEquals(0, ExcludedRegions.winding(u, 6, 5));
    }

    @Test
    public void rejectsMalformedInput() {
        String[] bad = {
                "polygon\nring 0,0 0,1 1,1\n",            // 没有 region
                "region T 1\nring 0,0 0,1 1,1\n",         // 没有 polygon
                "region T 1\npolygon\nring 0,0 0,1\n",    // 点太少
                "region T 1\npolygon\nring 0,0 0;1 1,1\n",// 点格式错
                "region T 1\npolygon\n",                  // 多边形没有 ring
                "region T 1\nsomething\n",                // 未知行
        };
        for (String text : bad) {
            try {
                parse(text);
                fail("should reject: " + text);
            } catch (IllegalArgumentException | IOException expected) {
                // ok
            }
        }
    }

    private static List<ExcludedRegions.Polygon> parse(String text) throws IOException {
        return ExcludedRegions.parse(new BufferedReader(new StringReader(text)));
    }
}
