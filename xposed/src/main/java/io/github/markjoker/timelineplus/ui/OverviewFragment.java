package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import io.github.libxposed.service.XposedService;
import io.github.markjoker.timelineplus.R;

/**
 * 状态：模块是否生效，以及参考 GPSLogger 主页面的 GPS 打点运行状态、最近一次定位、本次运行统计和运行环境。
 * 只显示，开关都在「设置」。GPS 数据来自 GMS 进程（见 {@link GpsStatusClient}），页面可见时每 2 秒刷新。
 */
public class OverviewFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";

    private MaterialCardView stateCard;
    private TextView stateTitle;
    private TextView stateSummary;
    private LinearProgressIndicator progress;

    private TextView lat, lng, accuracy, altitude, speed, bearing, sats, fixTime, fixSource;
    private TextView sessionDuration, cycles, results, distance, gpsOn, ttff, next, lastResult;
    private TextView motion, motionLast, alarm, provider, settingsSync;

    // 模块状态
    private MaterialCardView statusCard;
    private ImageView statusIcon;
    private TextView statusTitle;
    private TextView statusSummary;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_overview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        statusCard = view.findViewById(R.id.status_card);
        statusIcon = view.findViewById(R.id.status_icon);
        statusTitle = view.findViewById(R.id.status_title);
        statusSummary = view.findViewById(R.id.status_summary);
        stateCard = view.findViewById(R.id.ov_state_card);
        stateTitle = view.findViewById(R.id.ov_state_title);
        stateSummary = view.findViewById(R.id.ov_state_summary);
        progress = view.findViewById(R.id.ov_progress);

        GridLayout fix = view.findViewById(R.id.ov_grid_fix);
        lat = tile(fix, R.string.ov_lat);
        lng = tile(fix, R.string.ov_lng);
        accuracy = tile(fix, R.string.ov_accuracy);
        altitude = tile(fix, R.string.ov_altitude);
        speed = tile(fix, R.string.ov_speed);
        bearing = tile(fix, R.string.ov_bearing);
        sats = tile(fix, R.string.ov_sats);
        fixTime = tile(fix, R.string.ov_fix_time);
        fixSource = tile(fix, R.string.ov_fix_source);

        GridLayout session = view.findViewById(R.id.ov_grid_session);
        sessionDuration = tile(session, R.string.ov_session_duration);
        cycles = tile(session, R.string.ov_cycles);
        results = tile(session, R.string.ov_results);
        lastResult = tile(session, R.string.ov_last_result);
        distance = tile(session, R.string.ov_distance);
        gpsOn = tile(session, R.string.ov_gps_on);
        ttff = tile(session, R.string.ov_ttff);
        next = tile(session, R.string.ov_next);

        GridLayout env = view.findViewById(R.id.ov_grid_env);
        provider = tile(env, R.string.ov_provider);
        alarm = tile(env, R.string.ov_alarm);
        motion = tile(env, R.string.ov_motion);
        motionLast = tile(env, R.string.ov_motion_last);
        settingsSync = tile(env, R.string.ov_settings_sync);

        super.onViewCreated(view, savedInstanceState);
    }

    /** 两列等宽的一格，返回数值 TextView。 */
    private TextView tile(GridLayout grid, int labelRes) {
        View v = LayoutInflater.from(grid.getContext()).inflate(R.layout.item_overview_tile, grid, false);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        grid.addView(v, lp);
        ((TextView) v.findViewById(R.id.tile_label)).setText(labelRes);
        return v.findViewById(R.id.tile_value);
    }

    @Override
    void onModuleChanged() {
        showModuleStatus(host().service(), host().prefs() != null);
        onGpsStatus();
    }

    /** 模块状态卡片：已生效用成功色容器，未生效用 errorContainer。 */
    private void showModuleStatus(XposedService service, boolean active) {
        int container;
        int onContainer;
        if (active) {
            container = requireContext().getColor(R.color.status_success_container);
            onContainer = requireContext().getColor(R.color.status_on_success_container);
            statusIcon.setImageResource(R.drawable.ic_status_active);
            statusTitle.setText(R.string.settings_status_active_title);
            statusSummary.setText(describeFramework(service));
        } else {
            container = MaterialColors.getColor(statusCard, com.google.android.material.R.attr.colorErrorContainer);
            onContainer = MaterialColors.getColor(statusCard, com.google.android.material.R.attr.colorOnErrorContainer);
            statusIcon.setImageResource(R.drawable.ic_status_failed);
            statusTitle.setText(R.string.settings_status_inactive_title);
            statusSummary.setText(R.string.settings_module_inactive);
        }
        statusCard.setCardBackgroundColor(container);
        statusIcon.setImageTintList(ColorStateList.valueOf(onContainer));
        statusTitle.setTextColor(onContainer);
        statusSummary.setTextColor(onContainer);
    }

    private String describeFramework(XposedService service) {
        if (service == null) return "";
        try {
            return getString(R.string.settings_status_active_summary,
                    service.getFrameworkName(), service.getFrameworkVersion(), service.getApiVersion());
        } catch (RuntimeException e) {
            Log.w(TAG, "query framework info failed", e);
            return "";
        }
    }

    @Override
    void onGpsStatus() {
        Context c = requireContext();
        GpsStatusText t = GpsStatusText.describe(c, host());
        stateTitle.setText(t.title);
        stateSummary.setText(t.line);
        applyTone(t.tone);

        GpsStatus s = host().gpsStatus();
        progress.setVisibility(s != null && s.gpsOn() ? View.VISIBLE : View.GONE);
        String none = c.getString(R.string.value_none);
        if (s == null) {
            for (TextView v : new TextView[]{lat, lng, accuracy, altitude, speed, bearing, sats, fixTime,
                    fixSource, sessionDuration, cycles, results, distance, gpsOn, ttff, next, lastResult,
                    motion, motionLast, alarm, provider, settingsSync}) {
                v.setText(none);
            }
            return;
        }

        if (s.hasFix) {
            lat.setText(Formats.coordinate(c, s.lat));
            lng.setText(Formats.coordinate(c, s.lng));
            accuracy.setText(Formats.accuracy(c, s.accuracy));
            altitude.setText(Formats.altitude(c, s.altitude));
            speed.setText(Formats.speed(c, s.speed));
            bearing.setText(Formats.bearing(c, s.bearing));
            fixTime.setText(Formats.ago(c, s.sinceNow(s.fixAgeMs)));
            fixSource.setText(s.fixFromSatellites ? R.string.value_source_satellites
                    : R.string.value_source_assisted);
        } else {
            for (TextView v : new TextView[]{lat, lng, accuracy, altitude, speed, bearing, fixTime, fixSource}) {
                v.setText(none);
            }
        }
        // 小米等系统不报告哪些卫星参与了定位（usedInFix 总是 0），这时只显示可见数
        if (s.satsView < 0) {
            sats.setText(none);
        } else if (s.satsUsed > 0) {
            sats.setText(c.getString(R.string.fmt_sats, s.satsUsed, s.satsView));
        } else {
            sats.setText(c.getString(R.string.fmt_sats_visible, s.satsView));
        }

        long sessionMs = s.sinceNow(s.sessionMs);
        sessionDuration.setText(Formats.duration(c, sessionMs));
        cycles.setText(String.valueOf(s.cycles));
        results.setText(c.getString(R.string.fmt_results, s.accepted, s.assisted, s.inaccurate, s.timeouts));
        lastResult.setText(GpsStatusText.resultText(s.lastResult));
        distance.setText(Formats.distance(c, s.distanceM));
        // GPS 开着时，开启时长也随时间增长
        long gpsOnMs = s.gpsOn() ? s.sinceNow(s.gpsOnMs) : s.gpsOnMs;
        int percent = sessionMs > 0 ? (int) Math.min(100, Math.round(gpsOnMs * 100.0 / sessionMs)) : 0;
        gpsOn.setText(sessionMs > 0
                ? c.getString(R.string.fmt_gps_on, Formats.duration(c, gpsOnMs), percent) : none);
        ttff.setText(Formats.duration(c, s.ttffMs));
        next.setText(s.nextMs >= 0 ? Formats.duration(c, s.untilNow(s.nextMs)) : none);

        provider.setText(s.providerEnabled ? R.string.value_on : R.string.value_off);
        alarm.setText(s.exactAlarm ? R.string.value_exact : R.string.value_inexact);
        motion.setText(s.motionSensor ? R.string.value_available : R.string.value_unavailable);
        motionLast.setText(Formats.ago(c, s.sinceNow(s.motionAgeMs)));
        settingsSync.setText(s.liveSettings ? R.string.value_live : R.string.value_restart_needed);
    }

    /** 状态卡片的容器色：运行中 primaryContainer，正常 secondaryContainer，警告/错误 errorContainer。 */
    private void applyTone(GpsStatusText.Tone tone) {
        int containerAttr;
        int onAttr;
        switch (tone) {
            case ACTIVE:
            case OK:
                containerAttr = com.google.android.material.R.attr.colorPrimaryContainer;
                onAttr = com.google.android.material.R.attr.colorOnPrimaryContainer;
                break;
            case WARN:
            case ERROR:
                containerAttr = com.google.android.material.R.attr.colorErrorContainer;
                onAttr = com.google.android.material.R.attr.colorOnErrorContainer;
                break;
            default:
                containerAttr = com.google.android.material.R.attr.colorSecondaryContainer;
                onAttr = com.google.android.material.R.attr.colorOnSecondaryContainer;
                break;
        }
        int on = MaterialColors.getColor(stateCard, onAttr);
        stateCard.setCardBackgroundColor(MaterialColors.getColor(stateCard, containerAttr));
        stateTitle.setTextColor(on);
        stateSummary.setTextColor(on);
    }
}
