package io.github.markjoker.timelineplus.coord;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class ShiftMemoTest {
    @Test
    public void matchesDirectConversion() {
        ShiftMemo memo = new ShiftMemo();
        Object loc = new Object();
        double[] expected = Gcj02.fromWgs84(30.5728, 104.0668);
        assertArrayEquals(expected, memo.shifted(loc, 30.5728, 104.0668).clone(), 0.0);
    }

    @Test
    public void reusesResultForSameSourceAndCoordinates() {
        ShiftMemo memo = new ShiftMemo();
        Object loc = new Object();
        double[] first = memo.shifted(loc, 30.5728, 104.0668);
        double lat = first[0];
        double[] second = memo.shifted(loc, 30.5728, 104.0668);
        assertSame(first, second);
        assertEquals(lat, second[0], 0.0);
    }

    @Test
    public void recomputesWhenSourceOrCoordinatesChange() {
        ShiftMemo memo = new ShiftMemo();
        Object a = new Object();
        Object b = new Object();
        double latA = memo.shifted(a, 30.5728, 104.0668)[0];
        double latMoved = memo.shifted(a, 31.2304, 121.4737)[0];
        assertNotEquals(latA, latMoved, 1e-6);
        assertEquals(Gcj02.fromWgs84(31.2304, 121.4737)[0], latMoved, 0.0);
        // 另一个对象、相同坐标：结果相同，但按新对象重新记住
        assertEquals(latMoved, memo.shifted(b, 31.2304, 121.4737)[0], 0.0);
    }

    @Test
    public void passesThroughOutsideChina() {
        ShiftMemo memo = new ShiftMemo();
        assertArrayEquals(new double[]{35.6812, 139.7671},
                memo.shifted(new Object(), 35.6812, 139.7671).clone(), 0.0);
    }
}
