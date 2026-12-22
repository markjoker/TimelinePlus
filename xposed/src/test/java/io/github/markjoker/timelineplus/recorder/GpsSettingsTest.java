package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;



public class GpsSettingsTest {
    @Test
    public void nullPrefsGivesDefaults() {
        GpsSettings s = GpsSettings.read(null);
        assertFalse(s.enabled);
        assertEquals(RecorderPrefs.DEFAULT_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertEquals(RecorderPrefs.DEFAULT_GPS_ACCURACY_METERS, s.accuracyMeters);
        assertEquals(RecorderPrefs.DEFAULT_GPS_TIMEOUT_SECONDS, s.timeoutSeconds);
        assertEquals(GpsSettings.defaults(), s);
    }

    @Test
    public void readsStoredValuesAndClamps() {
        FakePrefs p = new FakePrefs();
        p.values.put(RecorderPrefs.KEY_GPS_TRACKING, true);
        p.values.put(RecorderPrefs.KEY_GPS_INTERVAL_SECONDS, 5);       // 低于下限
        p.values.put(RecorderPrefs.KEY_GPS_KEEP_FIX, true);
        p.values.put(RecorderPrefs.KEY_GPS_ACCURACY_METERS, 25);
        p.values.put(RecorderPrefs.KEY_GPS_TIMEOUT_SECONDS, 100_000);  // 高于上限
        p.values.put(RecorderPrefs.KEY_GPS_ONLY_WHEN_MOVING, true);
        p.values.put(RecorderPrefs.KEY_GPS_HEARTBEAT_MINUTES, 30);
        GpsSettings s = GpsSettings.read(p);
        assertTrue(s.enabled);
        assertEquals(RecorderPrefs.MIN_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertTrue(s.keepFix);
        assertEquals(25, s.accuracyMeters);
        assertEquals(RecorderPrefs.MAX_GPS_TIMEOUT_SECONDS, s.timeoutSeconds);
        assertEquals(RecorderPrefs.DEFAULT_GPS_RETRY_SECONDS, s.retrySeconds);
        assertTrue(s.onlyWhenMoving);
        assertEquals(30, s.heartbeatMinutes);
    }

    @Test
    public void wrongTypeFallsBackToDefault() {
        FakePrefs p = new FakePrefs();
        p.values.put(RecorderPrefs.KEY_GPS_INTERVAL_SECONDS, "60");
        p.values.put(RecorderPrefs.KEY_GPS_TRACKING, "yes");
        GpsSettings s = GpsSettings.read(p);
        assertEquals(RecorderPrefs.DEFAULT_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertEquals(RecorderPrefs.DEFAULT_GPS_TRACKING, s.enabled);
    }

    @Test
    public void signatureDiffersWhenAnyValueDiffers() {
        FakePrefs p = new FakePrefs();
        String base = GpsSettings.read(p).signature();
        p.values.put(RecorderPrefs.KEY_GPS_RETRY_SECONDS, 10);
        assertNotEquals(base, GpsSettings.read(p).signature());
        p.values.remove(RecorderPrefs.KEY_GPS_RETRY_SECONDS);
        assertEquals(base, GpsSettings.read(p).signature());
        p.values.put(RecorderPrefs.KEY_GPS_TRACK_DISTANCE_METERS, 25);
        assertNotEquals(base, GpsSettings.read(p).signature());
    }

    @Test
    public void trackDistanceDefaultsToTenMetersAndIsClamped() {
        FakePrefs p = new FakePrefs();
        assertEquals(10, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(RecorderPrefs.KEY_GPS_TRACK_DISTANCE_METERS, 0);
        assertEquals(0, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(RecorderPrefs.KEY_GPS_TRACK_DISTANCE_METERS, -5);
        assertEquals(0, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(RecorderPrefs.KEY_GPS_TRACK_DISTANCE_METERS, 99_999);
        assertEquals(RecorderPrefs.MAX_GPS_TRACK_DISTANCE_METERS, GpsSettings.read(p).trackDistanceMeters);
    }
}
