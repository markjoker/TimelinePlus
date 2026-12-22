package io.github.markjoker.timelineplus.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.recorder.GpsSettings;
import io.github.markjoker.timelineplus.recorder.RecorderControl;
import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.DayTimeline;
import io.github.markjoker.timelineplus.track.TrackPoint;
import io.github.markjoker.timelineplus.track.TrackSegments;

/**
 * 轨迹：顶部两个子页。
 * - 时间轴：全屏高德地图，加一个可以上下拖动的面板，按时间列出当天的停留和路程（参考 Google 地图的时间轴），
 *   点一项在地图上突出显示它。
 * - 移动图：每 15 分钟的移动距离（{@link DailyMovementChart}）。
 * 两页共用同一个日期。数据都来自本机的 history.db，地图只用来显示底图。
 */
public class TrackFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";
    /** 模块 app 自己的界面偏好（不是框架的 Remote Preferences）。 */
    private static final String UI_PREFS = "ui";
    /** 高德隐私说明：0 还没问过，1 同意，-1 不使用地图。 */
    private static final String KEY_MAP_CONSENT = "amap_privacy_consent";
    private static final String PRIVACY_URL = "https://lbs.amap.com/pages/privacy/";
    private static final String STATE_MAP = "map";
    private static final String STATE_PAGE = "page";
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    /** 后台读出的一天。 */
    private static final class Loaded {
        LocalDate day;
        /** 这一天的点，加上 0 点前一个断开阈值内的点（每日移动图算第一段距离用）。 */
        List<TrackPoint> points;
        List<HistoryDb.Row> rows;
        DayTimeline timeline;
    }

    private TabLayout tabs;
    private View pages;
    private View mapPage;
    private View chartPage;
    private ViewGroup mapContainer;
    private View mapPlaceholder;
    private TextView mapPlaceholderText;
    private View mapPlaceholderButton;
    private View banner;
    private TextView bannerText;
    private TextView bannerAction;
    private View timelineSheet;
    private BottomSheetBehavior<View> sheet;
    private View timelinePrev;
    private View timelineNext;
    private TextView timelineDate;
    private TextView timelineSummary;
    private TextView timelineEmpty;
    private LinearLayout timelineList;
    // 移动图
    private View dailyPrev;
    private View dailyNext;
    private TextView dailyDate;
    private TextView dailyTotal;
    private TextView dailyPoints;
    private TextView dailyEmpty;
    private DailyMovementChart dailyChart;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ZoneId zone = ZoneId.systemDefault();
    private LocalDate shownDay = LocalDate.now(zone);
    /** 显示的是今天时，跨过午夜自动跟到新的一天。 */
    private boolean followToday = true;
    private Loaded data;
    /** 最早一条记录的时间（UTC 秒），决定能往前翻到哪天；没有数据时为 -1。 */
    private long earliestStart = -1;
    private int lastPointsRecorded = -1;
    private long lastLoadAt;
    /** 时间轴里选中的一项；-1 表示看全天。 */
    private int selected = -1;
    /** 下次画地图时移动镜头（换了日期或选中项）；只是数据刷新时不动镜头，免得打断拖动。 */
    private boolean fitPending = true;

    private TrackMap map;
    private boolean mapResumed;
    private Bundle mapState;
    private boolean consentAsked;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_track, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        tabs = view.findViewById(R.id.track_tabs);
        pages = view.findViewById(R.id.track_pages);
        mapPage = view.findViewById(R.id.track_map_page);
        chartPage = view.findViewById(R.id.scroll);
        mapContainer = view.findViewById(R.id.map_container);
        mapPlaceholder = view.findViewById(R.id.map_placeholder);
        mapPlaceholderText = view.findViewById(R.id.map_placeholder_text);
        mapPlaceholderButton = view.findViewById(R.id.map_placeholder_button);
        banner = view.findViewById(R.id.track_banner);
        bannerText = view.findViewById(R.id.track_banner_text);
        bannerAction = view.findViewById(R.id.track_banner_action);
        timelineSheet = view.findViewById(R.id.timeline_sheet);
        timelinePrev = view.findViewById(R.id.timeline_prev);
        timelineNext = view.findViewById(R.id.timeline_next);
        timelineDate = view.findViewById(R.id.timeline_date);
        timelineSummary = view.findViewById(R.id.timeline_summary);
        timelineEmpty = view.findViewById(R.id.timeline_empty);
        timelineList = view.findViewById(R.id.timeline_list);
        dailyPrev = view.findViewById(R.id.daily_prev);
        dailyNext = view.findViewById(R.id.daily_next);
        dailyDate = view.findViewById(R.id.daily_date);
        dailyTotal = view.findViewById(R.id.daily_total);
        dailyPoints = view.findViewById(R.id.daily_points);
        dailyEmpty = view.findViewById(R.id.daily_empty);
        dailyChart = view.findViewById(R.id.daily_chart);

        int page = savedInstanceState != null ? savedInstanceState.getInt(STATE_PAGE, 0) : 0;
        mapState = savedInstanceState != null ? savedInstanceState.getBundle(STATE_MAP) : null;
        TabLayout.Tab t = tabs.getTabAt(page);
        if (t != null) t.select();
        showPage(page);
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showPage(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        sheet = BottomSheetBehavior.from(timelineSheet);
        sheet.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
        sheet.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull View v, int state) {
                // 停稳后才挪地图 logo：拖动中每帧改地图布局会卡，吸附动画就看不出来了
                if (state != BottomSheetBehavior.STATE_DRAGGING && state != BottomSheetBehavior.STATE_SETTLING) {
                    updateLogoMargin();
                }
            }

            @Override
            public void onSlide(@NonNull View v, float offset) {
            }
        });
        // 收起时正好露到分割线：按实际布局算，不同字号、汇总换行时也对齐
        View divider = view.findViewById(R.id.timeline_divider);
        divider.addOnLayoutChangeListener((v, l, top, r, b, ol, ot, or, ob) -> {
            int peek = v.getBottom();
            if (peek > 0 && peek != sheet.getPeekHeight()) {
                sheet.setPeekHeight(peek, sheet.getState() == BottomSheetBehavior.STATE_COLLAPSED);
            }
        });

        timelinePrev.setOnClickListener(v -> changeDay(-1));
        timelineNext.setOnClickListener(v -> changeDay(1));
        timelineDate.setOnClickListener(v -> pickDay());
        dailyPrev.setOnClickListener(v -> changeDay(-1));
        dailyNext.setOnClickListener(v -> changeDay(1));
        dailyChart.setOnSwipeListener(this::changeDay);
        mapPlaceholderButton.setOnClickListener(v -> askConsent());

        super.onViewCreated(view, savedInstanceState);
        setupMap();
        render();
    }

    /** 两个子页的根是 track_pages：留出底部导航栏的高度，面板不会被它挡住。 */
    @Override
    void applyBottomInset(int inset) {
        if (pages != null) pages.setPadding(0, 0, 0, inset);
    }

    private void showPage(int index) {
        mapPage.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        chartPage.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
    }

    // ---- 生命周期 ----

    @Override
    public void onResume() {
        super.onResume();
        if (!isHidden()) resumeMap();
        loadDay();
    }

    @Override
    public void onPause() {
        pauseMap();
        super.onPause();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hasView()) return;
        if (hidden) {
            pauseMap();
        } else {
            if (map == null) setupMap();
            resumeMap();
            loadDay();
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (tabs != null) outState.putInt(STATE_PAGE, Math.max(0, tabs.getSelectedTabPosition()));
        if (map != null) {
            Bundle b = new Bundle();
            map.onSaveInstanceState(b);
            outState.putBundle(STATE_MAP, b);
        }
    }

    @Override
    public void onDestroyView() {
        if (map != null) {
            pauseMap();
            map.onDestroy();
            map = null;
        }
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void resumeMap() {
        if (map != null && !mapResumed && isResumed()) {
            map.onResume();
            mapResumed = true;
        }
    }

    private void pauseMap() {
        if (map != null && mapResumed) {
            map.onPause();
            mapResumed = false;
        }
    }

    // ---- 地图 ----

    private SharedPreferences uiPrefs() {
        return requireContext().getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE);
    }

    /** 能显示地图就创建；不能时显示原因。第一次可见时先问隐私说明。 */
    private void setupMap() {
        if (map != null || !hasView()) return;
        Context c = requireContext();
        if (!TrackMap.nativeAvailable()) {
            placeholder(getString(R.string.map_unsupported), false);
            return;
        }
        if (TrackMap.apiKey(c).isEmpty()) {
            placeholder(getString(R.string.map_no_key), false);
            return;
        }
        int consent = uiPrefs().getInt(KEY_MAP_CONSENT, 0);
        if (consent != 1) {
            placeholder(getString(R.string.map_not_agreed), true);
            if (consent == 0 && !consentAsked && !isHidden()) {
                consentAsked = true;
                askConsent();
            }
            return;
        }
        try {
            map = new TrackMap(c, mapState);
        } catch (Throwable t) {
            // 原生库加载失败（UnsatisfiedLinkError）等：时间轴和移动图照常可用
            Log.w(TAG, "create map failed", t);
            placeholder(getString(R.string.map_failed, String.valueOf(t.getMessage())), false);
            return;
        }
        mapContainer.addView(map.view(), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mapPlaceholder.setVisibility(View.GONE);
        if (!isHidden()) resumeMap();
        fitPending = true;
        mapPage.post(() -> {
            updateLogoMargin();
            drawMap();
        });
    }

    private void placeholder(String text, boolean canEnable) {
        mapPlaceholder.setVisibility(View.VISIBLE);
        mapPlaceholderText.setText(text);
        mapPlaceholderButton.setVisibility(canEnable ? View.VISIBLE : View.GONE);
    }

    /** 高德要求在初始化 SDK 前告知用户并取得同意。 */
    private void askConsent() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.map_privacy_title)
                .setMessage(R.string.map_privacy_message)
                .setPositiveButton(R.string.map_privacy_agree, (d, w) -> {
                    uiPrefs().edit().putInt(KEY_MAP_CONSENT, 1).apply();
                    setupMap();
                })
                .setNegativeButton(R.string.map_privacy_decline, (d, w) ->
                        uiPrefs().edit().putInt(KEY_MAP_CONSENT, -1).apply())
                .setNeutralButton(R.string.map_privacy_policy, (d, w) -> openPrivacyPolicy())
                .show();
    }

    private void openPrivacyPolicy() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL)));
        } catch (ActivityNotFoundException e) {
            host().showMessage(getString(R.string.settings_link_failed));
        }
    }

    /** 面板盖住了地图底部多高。 */
    private int sheetCover() {
        int h = mapPage.getHeight();
        int top = timelineSheet.getTop();
        if (h <= 0) return 0;
        int cover = top > 0 ? h - top : (int) (h * 0.45f);
        return Math.max(0, Math.min(cover, (int) (h * 0.6f)));
    }

    /** 高德要求 logo 可见：放到面板上方。 */
    private void updateLogoMargin() {
        if (map != null) map.setBottomPadding(sheetCover());
    }

    private void drawMap() {
        if (map == null || !hasView()) return;
        DayTimeline t = shownData() != null ? shownData().timeline : null;
        if (t == null) return;
        int top = banner.getVisibility() == View.VISIBLE ? banner.getBottom() : 0;
        map.show(t, selected, fitPending, top, sheetCover());
        if (!fitPending) return;
        if (!t.points.isEmpty()) {
            fitPending = false;
            return;
        }
        // 这天没有轨迹：看最近一次定位。记录服务的状态可能还没到，到了再移（见 onGpsStatus）
        GpsStatus s = host().gpsStatus();
        if (s != null && s.hasFix) {
            map.center(s.lat, s.lng);
            fitPending = false;
        }
    }

    // ---- 日期和数据 ----

    private Loaded shownData() {
        return data != null && data.day.equals(shownDay) ? data : null;
    }

    private long gapMillis() {
        return TrackSegments.gapMillis(GpsSettings.read(host().recorderPrefs()).intervalSeconds);
    }

    private void changeDay(int delta) {
        LocalDate today = LocalDate.now(zone);
        LocalDate target = shownDay.plusDays(delta);
        if (target.isAfter(today)) return;
        if (delta < 0 && (earliestStart < 0 || earliestStart >= DayData.dayStartSeconds(shownDay, zone))) return;
        setDay(target);
    }

    private void setDay(LocalDate day) {
        if (day.equals(shownDay)) return;
        shownDay = day;
        followToday = day.equals(LocalDate.now(zone));
        selected = -1;
        fitPending = true;
        render();
        loadDay();
    }

    /** 点日期选任意一天，只能选到今天。选择器的结果是 UTC 0 点的毫秒数。 */
    private void pickDay() {
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setSelection(shownDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                .setCalendarConstraints(new CalendarConstraints.Builder()
                        .setEnd(MaterialDatePicker.todayInUtcMilliseconds())
                        .setValidator(DateValidatorPointBackward.now())
                        .build())
                .build();
        picker.addOnPositiveButtonClickListener(sel -> {
            if (sel == null) return;
            LocalDate d = Instant.ofEpochMilli(sel).atZone(ZoneOffset.UTC).toLocalDate();
            if (!d.isAfter(LocalDate.now(zone))) setDay(d);
        });
        picker.show(getChildFragmentManager(), "track_day");
    }

    /** 在后台读这一天的点和旧格子，分好停留和路程再画。 */
    private void loadDay() {
        if (io.isShutdown() || getContext() == null) return;
        final LocalDate day = shownDay;
        final Context app = requireContext().getApplicationContext();
        final long gap = gapMillis();
        lastLoadAt = System.currentTimeMillis();
        io.execute(() -> {
            Loaded l = new Loaded();
            l.day = day;
            long start = DayData.dayStartSeconds(day, zone);
            long end = DayData.dayStartSeconds(day.plusDays(1), zone);
            long earliest;
            try {
                HistoryDb db = HistoryDb.get(app);
                l.points = db.points(start * 1000 - gap, end * 1000);
                l.rows = db.range(start, end);
                earliest = db.earliestSeconds();
            } catch (RuntimeException e) {
                Log.w(TAG, "load day failed", e);
                l.points = Collections.emptyList();
                l.rows = Collections.emptyList();
                earliest = -1;
            }
            List<TrackPoint> dayPoints = new ArrayList<>();
            for (TrackPoint p : l.points) if (p.timeMillis >= start * 1000) dayPoints.add(p);
            l.timeline = DayTimeline.build(dayPoints, gap);
            final long first = earliest;
            main.post(() -> {
                if (!hasView() || !day.equals(shownDay)) return;
                data = l;
                earliestStart = first;
                if (selected >= l.timeline.segments.size()) selected = -1;
                render();
            });
        });
    }

    private void render() {
        if (!hasView()) return;
        renderDates();
        renderChart();
        renderTimeline();
        drawMap();
    }

    private void renderDates() {
        Context c = requireContext();
        LocalDate today = LocalDate.now(zone);
        String title = dayTitle(c, shownDay, today);
        boolean canNext = shownDay.isBefore(today);
        boolean canPrev = earliestStart >= 0 && earliestStart < DayData.dayStartSeconds(shownDay, zone);
        timelineDate.setText(title);
        dailyDate.setText(title);
        timelineNext.setEnabled(canNext);
        dailyNext.setEnabled(canNext);
        timelinePrev.setEnabled(canPrev);
        dailyPrev.setEnabled(canPrev);
    }

    private void renderChart() {
        Context c = requireContext();
        Loaded l = shownData();
        DayData d = DayData.build(shownDay, zone,
                l != null ? l.points : Collections.emptyList(), l != null ? l.rows : Collections.emptyList(),
                System.currentTimeMillis() / 1000, gapMillis());
        dailyChart.setData(d, zone);
        dailyTotal.setText(Formats.distance(c, d.totalDistance()));
        dailyPoints.setText(c.getResources().getQuantityString(R.plurals.daily_points, d.pointCount, d.pointCount));
        dailyEmpty.setVisibility(d.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void renderTimeline() {
        Context c = requireContext();
        Loaded l = shownData();
        timelineList.removeAllViews();
        DayTimeline t = l != null ? l.timeline : null;
        boolean empty = t == null || t.segments.isEmpty();
        timelineEmpty.setVisibility(l != null && empty ? View.VISIBLE : View.GONE);
        if (empty) {
            timelineSummary.setText(l != null ? Formats.distance(c, 0) : "");
            return;
        }
        int stays = t.stayCount();
        timelineSummary.setText(c.getString(R.string.timeline_summary, Formats.distance(c, t.movingMeters()),
                c.getString(R.string.timeline_moving, Formats.duration(c, t.movingMillis())),
                c.getResources().getQuantityString(R.plurals.timeline_stays, stays, stays)));
        LayoutInflater inflater = LayoutInflater.from(c);
        int highlight = MaterialColors.getColor(timelineList, com.google.android.material.R.attr.colorSecondaryContainer);
        for (int i = 0; i < t.segments.size(); i++) {
            DayTimeline.Segment s = t.segments.get(i);
            View item = inflater.inflate(R.layout.item_timeline, timelineList, false);
            bindItem(c, item, s);
            item.findViewById(R.id.timeline_line_top).setVisibility(i == 0 ? View.INVISIBLE : View.VISIBLE);
            item.findViewById(R.id.timeline_line_bottom)
                    .setVisibility(i == t.segments.size() - 1 ? View.INVISIBLE : View.VISIBLE);
            if (i == selected) item.setBackgroundColor(highlight);
            final int index = i;
            item.setOnClickListener(v -> select(index));
            timelineList.addView(item);
        }
    }

    private void bindItem(Context c, View item, DayTimeline.Segment s) {
        ImageView icon = item.findViewById(R.id.timeline_icon);
        TextView title = item.findViewById(R.id.timeline_title);
        TextView line1 = item.findViewById(R.id.timeline_line1);
        TextView line2 = item.findViewById(R.id.timeline_line2);
        icon.setImageResource(TrackStyle.icon(s.kind));
        Accent a = TrackStyle.accent(s.kind);
        int bg = a != null ? a.container(c) : MaterialColors.getColor(icon,
                com.google.android.material.R.attr.colorSurfaceContainerHighest);
        int fg = a != null ? a.onContainer(c) : ContextCompat.getColor(c, R.color.track_unknown);
        icon.setBackgroundTintList(ColorStateList.valueOf(bg));
        icon.setImageTintList(ColorStateList.valueOf(fg));
        title.setText(TrackStyle.label(s.kind));
        String duration = Formats.duration(c, s.durationMillis());
        String range = c.getString(R.string.timeline_range, hm(s.startMillis), hm(s.endMillis));
        if (s.kind == DayTimeline.Kind.STAY) {
            line1.setText(duration);
        } else if (s.kind == DayTimeline.Kind.UNKNOWN) {
            line1.setText(c.getString(R.string.timeline_unknown_detail, Formats.distance(c, s.meters), duration));
        } else {
            line1.setText(c.getString(R.string.timeline_detail, Formats.distance(c, s.meters), duration));
        }
        line2.setText(range);
    }

    /** 点一项：在地图上突出它；再点一次回到全天。面板全部展开时收回一半，露出地图。 */
    private void select(int index) {
        selected = selected == index ? -1 : index;
        fitPending = true;
        if (sheet.getState() == BottomSheetBehavior.STATE_EXPANDED) {
            sheet.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
            // 等面板收回后再按新的遮挡高度移动镜头
            mapPage.postDelayed(this::drawMap, 300);
        } else {
            drawMap();
        }
        renderTimeline();
    }

    private String hm(long millis) {
        return HM.format(Instant.ofEpochMilli(millis).atZone(zone));
    }

    static String dayTitle(Context c, LocalDate day, LocalDate today) {
        Locale locale = Locale.getDefault();
        String date = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMdEEE"), locale)
                .format(day);
        if (day.equals(today)) return c.getString(R.string.daily_today, date);
        if (day.equals(today.minusDays(1))) return c.getString(R.string.daily_yesterday, date);
        return date;
    }

    // ---- 状态 ----

    @Override
    void onModuleChanged() {
        updateBanner();
    }

    /** 轨迹记录关着或没有定位权限时，在地图上方提示不会记录新轨迹。 */
    private void updateBanner() {
        boolean wasVisible = banner.getVisibility() == View.VISIBLE;
        if (!GpsSettings.read(host().recorderPrefs()).enabled) {
            showBanner(R.string.track_banner_gps_off, R.string.track_banner_open_settings, R.id.nav_settings);
        } else if (!RecorderControl.hasLocationPermission(requireContext())) {
            showBanner(R.string.track_banner_no_permission, R.string.track_banner_open_settings, R.id.nav_settings);
        } else {
            banner.setVisibility(View.GONE);
        }
        if (wasVisible != (banner.getVisibility() == View.VISIBLE)) fitPending = true;
    }

    private void showBanner(int textRes, int actionRes, int navId) {
        banner.setVisibility(View.VISIBLE);
        bannerText.setText(textRes);
        bannerAction.setText(actionRes);
        bannerAction.setOnClickListener(v -> host().selectTab(navId));
    }

    /**
     * 状态更新时：跨午夜跟到新的一天；记录服务存了新的轨迹点或隔一分钟重新读一次。
     * 记录服务存点时直接写数据库，所以这时读得到。
     */
    @Override
    void onGpsStatus() {
        updateBanner();
        if (isHidden()) return;
        LocalDate today = LocalDate.now(zone);
        if (followToday && !today.equals(shownDay)) {
            setDay(today);
            return;
        }
        GpsStatus s = host().gpsStatus();
        if (fitPending && map != null && s != null && s.hasFix && shownData() != null) drawMap();
        int recorded = s != null ? s.pointsRecorded : -1;
        boolean newPoints = recorded != lastPointsRecorded && lastPointsRecorded != -1;
        lastPointsRecorded = recorded;
        if (shownDay.equals(today) && (newPoints || System.currentTimeMillis() - lastLoadAt > 60_000)) {
            loadDay();
        }
    }
}
