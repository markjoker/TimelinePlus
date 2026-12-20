package io.github.markjoker.timelineplus.gps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class BucketAccumulatorTest {
    private static final long Q = 15 * 60 * 1000L;          // 一格
    private static final long T0 = 1797696000_000L;          // 按 15 分钟对齐的时刻

    @Test
    public void alignsToFifteenMinutes() {
        assertEquals(T0 / 1000, BucketAccumulator.bucketStartSeconds(T0));
        assertEquals(T0 / 1000, BucketAccumulator.bucketStartSeconds(T0 + Q - 1));
        assertEquals((T0 + Q) / 1000, BucketAccumulator.bucketStartSeconds(T0 + Q));
    }

    @Test
    public void accumulatesWithinBucket() {
        BucketAccumulator a = new BucketAccumulator();
        a.addDistance(T0 + 1000, 120);
        a.addDistance(T0 + 60_000, 80);
        a.addFix(T0 + 60_000);
        BucketAccumulator.Bucket cur = a.current(T0 + 120_000);
        assertEquals(200, cur.distanceMeters, 1e-9);
        assertEquals(1, cur.fixes);
        // 还没过这一格，没有完成的
        assertTrue(a.takeCompleted(T0 + 120_000).isEmpty());
    }

    @Test
    public void completesBucketWhenTimeMovesOn() {
        BucketAccumulator a = new BucketAccumulator();
        a.addDistance(T0 + 1000, 300);
        a.addDistance(T0 + Q + 1000, 50);   // 进入下一格
        List<BucketAccumulator.Bucket> done = a.takeCompleted(T0 + Q + 2000);
        assertEquals(1, done.size());
        assertEquals(T0 / 1000, done.get(0).startSeconds);
        assertEquals(300, done.get(0).distanceMeters, 1e-9);
        // 时间继续往后、没有新数据时，上一格也会被交出
        done = a.takeCompleted(T0 + 3 * Q);
        assertEquals(1, done.size());
        assertEquals(50, done.get(0).distanceMeters, 1e-9);
        assertNull(a.current(T0 + 3 * Q));
    }

    @Test
    public void emptyBucketsAreNotReported() {
        BucketAccumulator a = new BucketAccumulator();
        a.addDistance(T0 + 1000, 0);
        assertTrue(a.takeCompleted(T0 + 2 * Q).isEmpty());
    }

    @Test
    public void gpsOnTimeIsSplitAcrossBuckets() {
        BucketAccumulator a = new BucketAccumulator();
        // 从这一格结束前 10 秒开到下一格开始后 20 秒
        a.addGpsOn(T0 + Q - 10_000, T0 + Q + 20_000);
        List<BucketAccumulator.Bucket> done = a.takeCompleted(T0 + Q + 30_000);
        assertEquals(1, done.size());
        assertEquals(10_000, done.get(0).gpsOnMillis);
        assertEquals(20_000, a.current(T0 + Q + 30_000).gpsOnMillis);
    }

    @Test
    public void takeAllIncludesUnfinishedBucket() {
        BucketAccumulator a = new BucketAccumulator();
        a.addDistance(T0 + 1000, 42);
        List<BucketAccumulator.Bucket> all = a.takeAll();
        assertEquals(1, all.size());
        assertEquals(42, all.get(0).distanceMeters, 1e-9);
        assertNull(a.current(T0 + 2000));
    }

    @Test
    public void clockGoingBackwardsStaysInCurrentBucket() {
        BucketAccumulator a = new BucketAccumulator();
        a.addDistance(T0 + Q + 1000, 10);
        a.addDistance(T0 + 1000, 5);  // 系统时间往回调了
        assertEquals(15, a.current(T0 + Q + 2000).distanceMeters, 1e-9);
    }
}
