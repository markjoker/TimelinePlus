package io.github.markjoker.timelineplus.gps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.markjoker.timelineplus.ModuleSettings;

public class GpsTrackingPolicyTest {
    @Test
    public void runsOnlyInPrimaryUserGmsMainProcess() {
        assertTrue(GpsTrackingPolicy.shouldRunIn("com.google.android.gms", 10114));
        // 小米双开空间 user 999
        assertFalse(GpsTrackingPolicy.shouldRunIn("com.google.android.gms", 99910114));
        assertFalse(GpsTrackingPolicy.shouldRunIn("com.google.android.gms.persistent", 10114));
        assertFalse(GpsTrackingPolicy.shouldRunIn("com.google.android.gms.unstable", 10114));
        assertFalse(GpsTrackingPolicy.shouldRunIn("com.google.android.apps.maps", 10366));
        assertFalse(GpsTrackingPolicy.shouldRunIn(null, 10114));
    }

    @Test
    public void intervalIsClampedToRange() {
        assertEquals(ModuleSettings.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(0));
        assertEquals(ModuleSettings.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(-30));
        assertEquals(ModuleSettings.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(1));
        assertEquals(45, GpsTrackingPolicy.clampInterval(45));
        assertEquals(ModuleSettings.MAX_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(999_999));
        for (int preset : ModuleSettings.GPS_INTERVAL_PRESETS) {
            assertEquals(preset, GpsTrackingPolicy.clampInterval(preset));
        }
    }

    @Test
    public void otherValuesAllowZeroAndClampToMax() {
        assertEquals(0, GpsTrackingPolicy.clampAccuracy(0));
        assertEquals(0, GpsTrackingPolicy.clampAccuracy(-5));
        assertEquals(ModuleSettings.MAX_GPS_ACCURACY_METERS, GpsTrackingPolicy.clampAccuracy(10_000));
        assertEquals(0, GpsTrackingPolicy.clampRetry(-1));
        assertEquals(ModuleSettings.MAX_GPS_RETRY_SECONDS, GpsTrackingPolicy.clampRetry(10_000));
        assertEquals(0, GpsTrackingPolicy.clampTimeout(0));
        assertEquals(ModuleSettings.MAX_GPS_TIMEOUT_SECONDS, GpsTrackingPolicy.clampTimeout(10_000));
        assertEquals(0, GpsTrackingPolicy.clampHeartbeat(0));
        assertEquals(ModuleSettings.MAX_GPS_HEARTBEAT_MINUTES, GpsTrackingPolicy.clampHeartbeat(10_000));
    }
}
