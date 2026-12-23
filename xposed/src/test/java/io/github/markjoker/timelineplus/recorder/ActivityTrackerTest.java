package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ActivityTrackerTest {
    private static final long STALE = ActivityTracker.STALE_MS;

    @Test
    public void resubscribesOnlyAfterALongSilence() {
        long now = 100 * STALE;
        assertTrue(ActivityTracker.isStale(now, now - STALE, now - 5 * STALE));
        assertFalse(ActivityTracker.isStale(now, now - STALE + 1, now - 5 * STALE));
        // 刚重新订阅过：再等一个周期
        assertFalse(ActivityTracker.isStale(now, now - 5 * STALE, now - 1000));
    }
}
