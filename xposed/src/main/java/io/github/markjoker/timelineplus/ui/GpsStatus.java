package io.github.markjoker.timelineplus.ui;

import android.content.Intent;
import android.os.SystemClock;

import static io.github.markjoker.timelineplus.gps.GpsStatusContract.*;

/** GMS 进程回传的一次 GPS 打点状态（见 {@code GpsStatusContract}）。时长都换算到收到时刻。 */
final class GpsStatus {
    /** 收到时的单调时钟，用来把"距回复时刻"的时长折算到现在。 */
    final long receivedAt;
    final int version;
    final String settings;
    final boolean liveSettings;
    final String state;
    final long stateAgeMs;
    final boolean heartbeat;
    final long cycleAgeMs;
    final String lastResult;
    final long sessionMs;
    final int cycles;
    final int fixes;
    final int accepted;
    final int assisted;
    final int inaccurate;
    final int timeouts;
    final long gpsOnMs;
    final double distanceM;
    final long ttffMs;
    final long nextMs;
    final boolean hasFix;
    final boolean fixFromSatellites;
    final long fixAgeMs;
    final double lat;
    final double lng;
    final float accuracy;
    final double altitude;
    final float speed;
    final float bearing;
    final int satsView;
    final int satsUsed;
    final boolean motionSensor;
    final long motionAgeMs;
    final boolean exactAlarm;
    final boolean providerEnabled;
    final long bucketStart;
    final double bucketDistanceM;
    final long bucketGpsOnMs;
    final int historyPending;

    private GpsStatus(Intent i) {
        receivedAt = SystemClock.elapsedRealtime();
        version = i.getIntExtra(EXTRA_VERSION, 0);
        settings = i.getStringExtra(EXTRA_SETTINGS);
        liveSettings = i.getBooleanExtra(EXTRA_LIVE_SETTINGS, false);
        state = valueOr(i.getStringExtra(EXTRA_STATE), STATE_OFF);
        stateAgeMs = i.getLongExtra(EXTRA_STATE_AGE_MS, -1);
        heartbeat = i.getBooleanExtra(EXTRA_HEARTBEAT, false);
        cycleAgeMs = i.getLongExtra(EXTRA_CYCLE_AGE_MS, -1);
        lastResult = valueOr(i.getStringExtra(EXTRA_LAST_RESULT), RESULT_NONE);
        sessionMs = i.getLongExtra(EXTRA_SESSION_MS, -1);
        cycles = i.getIntExtra(EXTRA_CYCLES, 0);
        fixes = i.getIntExtra(EXTRA_FIXES, 0);
        accepted = i.getIntExtra(EXTRA_ACCEPTED, 0);
        assisted = i.getIntExtra(EXTRA_ASSISTED, 0);
        inaccurate = i.getIntExtra(EXTRA_INACCURATE, 0);
        timeouts = i.getIntExtra(EXTRA_TIMEOUTS, 0);
        gpsOnMs = i.getLongExtra(EXTRA_GPS_ON_MS, 0);
        distanceM = i.getDoubleExtra(EXTRA_DISTANCE_M, 0);
        ttffMs = i.getLongExtra(EXTRA_TTFF_MS, -1);
        nextMs = i.getLongExtra(EXTRA_NEXT_MS, -1);
        hasFix = i.getBooleanExtra(EXTRA_HAS_FIX, false);
        fixFromSatellites = i.getBooleanExtra(EXTRA_FIX_SATELLITES, false);
        fixAgeMs = i.getLongExtra(EXTRA_FIX_AGE_MS, -1);
        lat = i.getDoubleExtra(EXTRA_LAT, Double.NaN);
        lng = i.getDoubleExtra(EXTRA_LNG, Double.NaN);
        accuracy = i.getFloatExtra(EXTRA_ACCURACY, Float.NaN);
        altitude = i.getDoubleExtra(EXTRA_ALTITUDE, Double.NaN);
        speed = i.getFloatExtra(EXTRA_SPEED, Float.NaN);
        bearing = i.getFloatExtra(EXTRA_BEARING, Float.NaN);
        satsView = i.getIntExtra(EXTRA_SATS_VIEW, -1);
        satsUsed = i.getIntExtra(EXTRA_SATS_USED, -1);
        motionSensor = i.getBooleanExtra(EXTRA_MOTION_SENSOR, false);
        motionAgeMs = i.getLongExtra(EXTRA_MOTION_AGE_MS, -1);
        exactAlarm = i.getBooleanExtra(EXTRA_EXACT_ALARM, false);
        providerEnabled = i.getBooleanExtra(EXTRA_PROVIDER_ENABLED, true);
        bucketStart = i.getLongExtra(EXTRA_BUCKET_START, -1);
        bucketDistanceM = i.getDoubleExtra(EXTRA_BUCKET_DISTANCE_M, 0);
        bucketGpsOnMs = i.getLongExtra(EXTRA_BUCKET_GPS_ON_MS, 0);
        historyPending = i.getIntExtra(EXTRA_HISTORY_PENDING, 0);
    }

    static GpsStatus from(Intent intent) {
        return new GpsStatus(intent);
    }

    /** 把"距回复时刻"的时长折算到现在；-1 保持 -1。 */
    long sinceNow(long ageAtReply) {
        return ageAtReply < 0 ? -1 : ageAtReply + (SystemClock.elapsedRealtime() - receivedAt);
    }

    /** 倒计时类的时长折算到现在，不小于 0；-1 保持 -1。 */
    long untilNow(long remainingAtReply) {
        if (remainingAtReply < 0) return -1;
        return Math.max(0, remainingAtReply - (SystemClock.elapsedRealtime() - receivedAt));
    }

    boolean gpsOn() {
        return STATE_SEARCHING.equals(state) || STATE_IMPROVING.equals(state)
                || STATE_CONTINUOUS.equals(state);
    }

    private static String valueOr(String v, String def) {
        return v == null ? def : v;
    }
}
