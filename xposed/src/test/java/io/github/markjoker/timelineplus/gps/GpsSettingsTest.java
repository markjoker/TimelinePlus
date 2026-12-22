package io.github.markjoker.timelineplus.gps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import io.github.markjoker.timelineplus.ModuleSettings;

public class GpsSettingsTest {
    @Test
    public void nullPrefsGivesDefaults() {
        GpsSettings s = GpsSettings.read(null);
        assertFalse(s.enabled);
        assertEquals(ModuleSettings.DEFAULT_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertEquals(ModuleSettings.DEFAULT_GPS_ACCURACY_METERS, s.accuracyMeters);
        assertEquals(ModuleSettings.DEFAULT_GPS_TIMEOUT_SECONDS, s.timeoutSeconds);
        assertEquals(GpsSettings.defaults(), s);
    }

    @Test
    public void readsStoredValuesAndClamps() {
        FakePrefs p = new FakePrefs();
        p.values.put(ModuleSettings.KEY_GPS_TRACKING, true);
        p.values.put(ModuleSettings.KEY_GPS_INTERVAL_SECONDS, 5);       // 低于下限
        p.values.put(ModuleSettings.KEY_GPS_KEEP_FIX, true);
        p.values.put(ModuleSettings.KEY_GPS_ACCURACY_METERS, 25);
        p.values.put(ModuleSettings.KEY_GPS_TIMEOUT_SECONDS, 100_000);  // 高于上限
        p.values.put(ModuleSettings.KEY_GPS_ONLY_WHEN_MOVING, true);
        p.values.put(ModuleSettings.KEY_GPS_HEARTBEAT_MINUTES, 30);
        GpsSettings s = GpsSettings.read(p);
        assertTrue(s.enabled);
        assertEquals(ModuleSettings.MIN_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertTrue(s.keepFix);
        assertEquals(25, s.accuracyMeters);
        assertEquals(ModuleSettings.MAX_GPS_TIMEOUT_SECONDS, s.timeoutSeconds);
        assertEquals(ModuleSettings.DEFAULT_GPS_RETRY_SECONDS, s.retrySeconds);
        assertTrue(s.onlyWhenMoving);
        assertEquals(30, s.heartbeatMinutes);
    }

    @Test
    public void wrongTypeFallsBackToDefault() {
        FakePrefs p = new FakePrefs();
        p.values.put(ModuleSettings.KEY_GPS_INTERVAL_SECONDS, "60");
        p.values.put(ModuleSettings.KEY_GPS_TRACKING, "yes");
        GpsSettings s = GpsSettings.read(p);
        assertEquals(ModuleSettings.DEFAULT_GPS_INTERVAL_SECONDS, s.intervalSeconds);
        assertEquals(ModuleSettings.DEFAULT_GPS_TRACKING, s.enabled);
    }

    @Test
    public void signatureDiffersWhenAnyValueDiffers() {
        FakePrefs p = new FakePrefs();
        String base = GpsSettings.read(p).signature();
        p.values.put(ModuleSettings.KEY_GPS_RETRY_SECONDS, 10);
        assertNotEquals(base, GpsSettings.read(p).signature());
        p.values.remove(ModuleSettings.KEY_GPS_RETRY_SECONDS);
        assertEquals(base, GpsSettings.read(p).signature());
        p.values.put(ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, 25);
        assertNotEquals(base, GpsSettings.read(p).signature());
    }

    @Test
    public void trackDistanceDefaultsToTenMetersAndIsClamped() {
        FakePrefs p = new FakePrefs();
        assertEquals(10, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, 0);
        assertEquals(0, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, -5);
        assertEquals(0, GpsSettings.read(p).trackDistanceMeters);
        p.values.put(ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, 99_999);
        assertEquals(ModuleSettings.MAX_GPS_TRACK_DISTANCE_METERS, GpsSettings.read(p).trackDistanceMeters);
    }

    /** 只实现读取的 SharedPreferences；类型不符时和系统实现一样抛 ClassCastException。 */
    private static final class FakePrefs implements SharedPreferences {
        final Map<String, Object> values = new HashMap<>();

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object v = values.get(key);
            return v == null ? defValue : (Boolean) v;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object v = values.get(key);
            return v == null ? defValue : (Integer) v;
        }

        @Override
        public Map<String, ?> getAll() {
            return values;
        }

        @Override
        public String getString(String key, String defValue) {
            Object v = values.get(key);
            return v == null ? defValue : (String) v;
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            return defValues;
        }

        @Override
        public long getLong(String key, long defValue) {
            return defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            return defValue;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public Editor edit() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
        }
    }
}
