package io.github.markjoker.timelineplus.recorder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;


public class GpsTrackingPolicyTest {
    @Test
    public void intervalIsClampedToRange() {
        assertEquals(RecorderPrefs.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(0));
        assertEquals(RecorderPrefs.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(-30));
        assertEquals(RecorderPrefs.MIN_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(1));
        assertEquals(45, GpsTrackingPolicy.clampInterval(45));
        assertEquals(RecorderPrefs.MAX_GPS_INTERVAL_SECONDS, GpsTrackingPolicy.clampInterval(999_999));
        for (int preset : RecorderPrefs.GPS_INTERVAL_PRESETS) {
            assertEquals(preset, GpsTrackingPolicy.clampInterval(preset));
        }
    }

    @Test
    public void otherValuesAllowZeroAndClampToMax() {
        assertEquals(0, GpsTrackingPolicy.clampAccuracy(0));
        assertEquals(0, GpsTrackingPolicy.clampAccuracy(-5));
        assertEquals(RecorderPrefs.MAX_GPS_ACCURACY_METERS, GpsTrackingPolicy.clampAccuracy(10_000));
        assertEquals(0, GpsTrackingPolicy.clampRetry(-1));
        assertEquals(RecorderPrefs.MAX_GPS_RETRY_SECONDS, GpsTrackingPolicy.clampRetry(10_000));
        assertEquals(0, GpsTrackingPolicy.clampTimeout(0));
        assertEquals(RecorderPrefs.MAX_GPS_TIMEOUT_SECONDS, GpsTrackingPolicy.clampTimeout(10_000));
        assertEquals(0, GpsTrackingPolicy.clampHeartbeat(0));
        assertEquals(RecorderPrefs.MAX_GPS_HEARTBEAT_MINUTES, GpsTrackingPolicy.clampHeartbeat(10_000));
    }
}
