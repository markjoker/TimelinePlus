package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RecorderPrefsTest {
    @Test
    public void migratesGpsKeysOnce() {
        FakePrefs old = new FakePrefs();
        old.values.put(RecorderPrefs.KEY_GPS_TRACKING, true);
        old.values.put(RecorderPrefs.KEY_GPS_INTERVAL_SECONDS, 15);
        old.values.put(RecorderPrefs.KEY_GPS_KEEP_FIX, true);
        old.values.put(RecorderPrefs.KEY_GPS_HEARTBEAT_MINUTES, 30);
        old.values.put("force_timeline_entry", true);   // 不是轨迹记录的设置，不搬
        FakePrefs local = new FakePrefs();

        assertTrue(RecorderPrefs.migrateFrom(old, local));
        GpsSettings s = GpsSettings.read(local);
        assertTrue(s.enabled);
        assertEquals(15, s.intervalSeconds);
        assertTrue(s.keepFix);
        assertEquals(30, s.heartbeatMinutes);
        assertFalse(local.values.containsKey("force_timeline_entry"));

        // 搬过之后以本地为准：旧设置再变也不覆盖
        local.values.put(RecorderPrefs.KEY_GPS_INTERVAL_SECONDS, 60);
        old.values.put(RecorderPrefs.KEY_GPS_INTERVAL_SECONDS, 120);
        assertFalse(RecorderPrefs.migrateFrom(old, local));
        assertEquals(60, GpsSettings.read(local).intervalSeconds);
    }

    @Test
    public void noOldPrefsMeansNothingToMigrate() {
        FakePrefs local = new FakePrefs();
        assertFalse(RecorderPrefs.migrateFrom(null, local));
        assertFalse(local.values.containsKey(RecorderPrefs.KEY_MIGRATED));
    }
}
