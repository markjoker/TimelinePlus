package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.history.HistoryDb;

/**
 * 概览：参考 GPSLogger 主页面，显示 GPS 打点的运行状态、最近一次定位、本次运行统计和运行环境。
 * 数据来自 GMS 进程（见 {@link GpsStatusClient}），页面可见时每 2 秒刷新。
 */
public class OverviewFragment extends TabFragment {
    private MaterialCardView stateCard;
    private TextView stateTitle;
    private TextView stateSummary;
    private LinearProgressIndicator progress;

    private TextView lat, lng, accuracy, altitude, speed, bearing, sats, fixTime, fixSource;
    private TextView sessionDuration, cycles, results, distance, gpsOn, ttff, next, lastResult;
    private TextView motion, motionLast, alarm, provider, settingsSync;

    // 每日移动
    private View dailyPrev;
    private View dailyNext;
    private TextView dailyDate;
    private TextView dailyTotal;
    private TextView dailyGps;
    private TextView dailyEmpty;
    private DailyMovementChart dailyChart;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ZoneId zone = ZoneId.systemDefault();
    private LocalDate shownDay = LocalDate.now(zone);
    /** 显示的是今天时，跨过午夜自动跟到新的一天。 */
    private boolean followToday = true;
    private List<HistoryDb.Row> rows = Collections.emptyList();
    private LocalDate rowsDay;
    private long earliestStart = -1;
    private long lastLiveStart = -1;
    private long lastLoadAt;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_overview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        dailyPrev = view.findViewById(R.id.daily_prev);
        dailyNext = view.findViewById(R.id.daily_next);
        dailyDate = view.findViewById(R.id.daily_date);
        dailyTotal = view.findViewById(R.id.daily_total);
        dailyGps = view.findViewById(R.id.daily_gps);
        dailyEmpty = view.findViewById(R.id.daily_empty);
        dailyChart = view.findViewById(R.id.daily_chart);
        dailyPrev.setOnClickListener(v -> changeDay(-1));
        dailyNext.setOnClickListener(v -> changeDay(1));
        dailyChart.setOnSwipeListener(this::changeDay);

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
        onGpsStatus();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadDay();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && hasView()) loadDay();
    }

    @Override
    public void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    // ---- 每日移动 ----

    private void changeDay(int delta) {
        LocalDate today = LocalDate.now(zone);
        LocalDate target = shownDay.plusDays(delta);
        if (target.isAfter(today)) return;
        if (delta < 0 && (earliestStart < 0 || earliestStart >= DayData.dayStartSeconds(shownDay, zone))) return;
        shownDay = target;
        followToday = target.equals(today);
        renderDaily();
        loadDay();
    }

    /** 在后台读这一天的数据和最早记录的时间，读完再画。 */
    private void loadDay() {
        if (io.isShutdown() || getContext() == null) return;
        final LocalDate day = shownDay;
        final Context app = requireContext().getApplicationContext();
        lastLoadAt = System.currentTimeMillis();
        io.execute(() -> {
            List<HistoryDb.Row> r;
            long earliest;
            try {
                HistoryDb db = HistoryDb.get(app);
                r = db.range(DayData.dayStartSeconds(day, zone), DayData.dayStartSeconds(day.plusDays(1), zone));
                earliest = db.earliestStart();
            } catch (RuntimeException e) {
                r = Collections.emptyList();
                earliest = -1;
            }
            final List<HistoryDb.Row> loaded = r;
            final long first = earliest;
            main.post(() -> {
                if (!hasView() || !day.equals(shownDay)) return;
                rows = loaded;
                rowsDay = day;
                earliestStart = first;
                renderDaily();
            });
        });
    }

    private void renderDaily() {
        Context c = getContext();
        if (c == null) return;
        LocalDate today = LocalDate.now(zone);
        dailyDate.setText(dayTitle(c, shownDay, today));
        dailyNext.setEnabled(shownDay.isBefore(today));
        dailyPrev.setEnabled(earliestStart >= 0 && earliestStart < DayData.dayStartSeconds(shownDay, zone));
        List<HistoryDb.Row> r = shownDay.equals(rowsDay) ? rows : Collections.emptyList();
        GpsStatus s = host().gpsStatus();
        long liveStart = s != null ? s.bucketStart : -1;
        DayData d = DayData.build(shownDay, zone, r, System.currentTimeMillis() / 1000, liveStart,
                s != null ? s.bucketDistanceM : 0, s != null ? s.bucketGpsOnMs : 0);
        dailyChart.setData(d, zone);
        dailyTotal.setText(Formats.distance(c, d.totalDistance()));
        dailyGps.setText(c.getString(R.string.daily_gps_on, Formats.duration(c, d.totalGpsOnSeconds() * 1000L)));
        dailyEmpty.setVisibility(d.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private static String dayTitle(Context c, LocalDate day, LocalDate today) {
        Locale locale = Locale.getDefault();
        String date = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMdEEE"), locale)
                .format(day);
        if (day.equals(today)) return c.getString(R.string.daily_today, date);
        if (day.equals(today.minusDays(1))) return c.getString(R.string.daily_yesterday, date);
        return date;
    }

    /** 状态更新时：跨午夜跟到新的一天；一格结束（已经交给数据库）或隔一分钟重新读一次。 */
    private void updateDailyFromStatus(GpsStatus s) {
        LocalDate today = LocalDate.now(zone);
        if (followToday && !today.equals(shownDay)) {
            shownDay = today;
            loadDay();
            return;
        }
        long liveStart = s != null ? s.bucketStart : -1;
        boolean bucketRolled = liveStart != lastLiveStart && lastLiveStart != -1;
        lastLiveStart = liveStart;
        if (shownDay.equals(today) && (bucketRolled || System.currentTimeMillis() - lastLoadAt > 60_000)) {
            // 上一格刚结束时 GMS 可能还没交到数据库，稍等再读
            main.postDelayed(this::loadDay, bucketRolled ? 3000 : 0);
        }
        renderDaily();
    }

    @Override
    void onGpsStatus() {
        Context c = requireContext();
        GpsStatusText t = GpsStatusText.describe(c, host());
        stateTitle.setText(t.title);
        stateSummary.setText(t.line);
        applyTone(t.tone);

        GpsStatus s = host().gpsStatus();
        updateDailyFromStatus(s);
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
