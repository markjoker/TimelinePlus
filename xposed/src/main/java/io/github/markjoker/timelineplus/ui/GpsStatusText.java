package io.github.markjoker.timelineplus.ui;

import android.content.Context;

import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.recorder.GpsSettings;
import io.github.markjoker.timelineplus.recorder.RecorderControl;

import static io.github.markjoker.timelineplus.recorder.GpsStatusContract.*;

/** 首页状态行和概览状态卡片共用的状态描述。 */
final class GpsStatusText {
    enum Tone { NORMAL, ACTIVE, OK, WARN, ERROR }

    final String title;
    final String line;
    final Tone tone;

    private GpsStatusText(String title, String line, Tone tone) {
        this.title = title;
        this.line = line;
        this.tone = tone;
    }

    static GpsStatusText describe(Context c, TabFragment.Host host) {
        GpsSettings local = GpsSettings.read(host.recorderPrefs());
        if (!local.enabled) {
            return of(c, R.string.state_off, c.getString(R.string.gps_status_disabled), Tone.NORMAL);
        }
        if (!RecorderControl.hasLocationPermission(c)) {
            return of(c, R.string.state_unavailable, c.getString(R.string.gps_status_no_permission), Tone.ERROR);
        }
        GpsStatus s = host.gpsStatus();
        if (s == null) {
            return host.recorderNotRunning()
                    ? of(c, R.string.state_unavailable, c.getString(R.string.gps_status_not_running), Tone.WARN)
                    : of(c, R.string.state_unavailable, c.getString(R.string.gps_status_connecting), Tone.NORMAL);
        }
        if (s.settings != null && !s.settings.equals(local.signature())) {
            // 刚改过设置，记录服务马上会按新设置调度
            return of(c, stateTitle(s.state), c.getString(R.string.gps_status_applying), Tone.NORMAL);
        }
        if (!s.providerEnabled) {
            return of(c, stateTitle(s.state), c.getString(R.string.gps_status_provider_off), Tone.ERROR);
        }
        long cycleAge = s.sinceNow(s.cycleAgeMs);
        switch (s.state) {
            case STATE_SEARCHING:
                return of(c, R.string.state_searching, s.heartbeat
                        ? c.getString(R.string.gps_status_heartbeat)
                        : c.getString(R.string.gps_status_searching, Formats.duration(c, cycleAge)), Tone.ACTIVE);
            case STATE_IMPROVING:
                return of(c, R.string.state_improving, c.getString(R.string.gps_status_improving,
                        Formats.accuracy(c, s.accuracy), Formats.duration(c, cycleAge)), Tone.ACTIVE);
            case STATE_WAITING: {
                String next = Formats.duration(c, s.untilNow(s.nextMs));
                if ((RESULT_ACCEPTED.equals(s.lastResult) || RESULT_ASSISTED.equals(s.lastResult)) && s.hasFix) {
                    return of(c, R.string.state_waiting, c.getString(R.string.gps_status_waiting_fix,
                            Formats.duration(c, s.sinceNow(s.fixAgeMs)), Formats.accuracy(c, s.accuracy),
                            next), Tone.OK);
                }
                return of(c, R.string.state_waiting, c.getString(R.string.gps_status_waiting, next), Tone.WARN);
            }
            case STATE_STILL:
                return of(c, R.string.state_still, c.getString(R.string.gps_status_still), Tone.NORMAL);
            case STATE_CONTINUOUS: {
                long fixAge = s.sinceNow(s.fixAgeMs);
                boolean recent = s.hasFix && fixAge >= 0 && fixAge < 3L * local.intervalSeconds * 1000;
                return of(c, R.string.state_continuous, recent
                        ? c.getString(R.string.gps_status_continuous, Formats.duration(c, fixAge))
                        : c.getString(R.string.gps_status_continuous_searching), Tone.ACTIVE);
            }
            default:
                // 设置一致且已开启，但服务还没开始（刚启动）
                return of(c, R.string.state_off, c.getString(R.string.gps_status_connecting), Tone.NORMAL);
        }
    }

    static int stateTitle(String state) {
        switch (state) {
            case STATE_WAITING: return R.string.state_waiting;
            case STATE_SEARCHING: return R.string.state_searching;
            case STATE_IMPROVING: return R.string.state_improving;
            case STATE_STILL: return R.string.state_still;
            case STATE_CONTINUOUS: return R.string.state_continuous;
            default: return R.string.state_off;
        }
    }

    static int resultText(String result) {
        switch (result) {
            case RESULT_ACCEPTED: return R.string.result_accepted;
            case RESULT_ASSISTED: return R.string.result_assisted;
            case RESULT_INACCURATE: return R.string.result_inaccurate;
            case RESULT_TIMEOUT: return R.string.result_timeout;
            case RESULT_ERROR: return R.string.result_error;
            default: return R.string.result_none;
        }
    }

    private static GpsStatusText of(Context c, int titleRes, String line, Tone tone) {
        return new GpsStatusText(c.getString(titleRes), line, tone);
    }
}
