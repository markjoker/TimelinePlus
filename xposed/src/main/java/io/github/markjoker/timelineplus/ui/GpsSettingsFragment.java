package io.github.markjoker.timelineplus.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Pair;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import io.github.markjoker.timelineplus.ModuleSettings;
import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.gps.GpsSettings;
import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.timelineentry.MapsInspector;
import io.github.markjoker.timelineplus.track.GpxReader;
import io.github.markjoker.timelineplus.track.TrackSegments;

/**
 * 设置：强制显示时间轴入口和 GPS 打点总开关，GPS 打点参数（参考 GPSLogger 的常规和性能菜单，
 * 只保留对时间轴有用的项），轨迹记录。改动写入 Remote Preferences，GMS 进程监听到后立即按新设置调度。
 * 「轨迹记录」里的导出、导入和清除只读写模块 app 自己的数据库，模块没启用时也能用。
 */
public class GpsSettingsFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    /** 清除前确认按钮的倒计时（秒）。 */
    private static final int CLEAR_COUNTDOWN_SECONDS = 3;

    /** 等用户选好保存位置的导出参数。 */
    private static final class PendingExport {
        final long fromMillis;
        final long toMillis;
        final boolean zip;
        final String baseName;

        PendingExport(long fromMillis, long toMillis, boolean zip, String baseName) {
            this.fromMillis = fromMillis;
            this.toMillis = toMillis;
            this.zip = zip;
            this.baseName = baseName;
        }
    }

    private TextView hint;
    private SettingRow forceEntry;
    private SettingRow gpsTracking;
    private SettingRow interval;
    private SettingRow keepFix;
    private SettingRow accuracy;
    private SettingRow retry;
    private SettingRow timeout;
    private SettingRow onlyWhenMoving;
    private SettingRow heartbeat;
    private SettingRow locationSettings;
    private SettingRow reset;
    private SettingRow clearHistory;
    private SettingRow trackDistance;
    private boolean syncing;
    /** 正在导出或导入；同时只做一个。 */
    private boolean transferring;
    private PendingExport pendingExport;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> createGpx = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/gpx+xml"), this::onExportTarget);
    private final ActivityResultLauncher<String> createZip = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"), this::onExportTarget);
    /** 不少文件管理器把 .gpx 报成 application/octet-stream，所以不按类型过滤，读的时候再判断。 */
    private final ActivityResultLauncher<String[]> openTrack = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::onImportSource);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_gps_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        hint = view.findViewById(R.id.set_hint);
        forceEntry = SettingRow.addSwitch(view.findViewById(R.id.set_rows_maps),
                R.string.settings_force_timeline_entry_title, R.string.settings_force_timeline_entry_summary)
                .icon(R.drawable.ic_row_maps, Accent.RED);
        forceEntry.toggle.setOnCheckedChangeListener((b, checked) -> {
            SharedPreferences prefs = host().prefs();
            // 同步已保存状态时不写入
            if (prefs == null || syncing) return;
            prefs.edit().putBoolean(ModuleSettings.KEY_FORCE_TIMELINE_ENTRY, checked).apply();
            host().showMessage(getString(R.string.settings_restart_maps_hint),
                    R.string.settings_action_maps_info, this::openMapsAppInfo);
        });
        gpsTracking = SettingRow.addSwitch(view.findViewById(R.id.set_rows_gps),
                R.string.settings_gps_tracking_title, R.string.settings_gps_tracking_summary)
                .icon(R.drawable.ic_row_gps, Accent.BLUE);
        gpsTracking.toggle.setOnCheckedChangeListener((b, checked) ->
                putBoolean(ModuleSettings.KEY_GPS_TRACKING, checked));

        ViewGroup location = view.findViewById(R.id.set_rows_location);
        ViewGroup acc = view.findViewById(R.id.set_rows_accuracy);
        ViewGroup motion = view.findViewById(R.id.set_rows_motion);
        ViewGroup track = view.findViewById(R.id.set_rows_track);
        ViewGroup other = view.findViewById(R.id.set_rows_other);

        interval = SettingRow.addValue(location, R.string.set_interval_title, R.string.set_interval_summary)
                .icon(R.drawable.ic_row_interval, Accent.BLUE);
        interval.view.setOnClickListener(v -> editNumber(R.string.set_interval_title,
                ModuleSettings.KEY_GPS_INTERVAL_SECONDS, current().intervalSeconds,
                ModuleSettings.MIN_GPS_INTERVAL_SECONDS, ModuleSettings.MAX_GPS_INTERVAL_SECONDS,
                R.string.val_seconds, ModuleSettings.GPS_INTERVAL_PRESETS));
        keepFix = SettingRow.addSwitch(location, R.string.set_keep_fix_title, R.string.set_keep_fix_summary)
                .icon(R.drawable.ic_row_keep_fix, Accent.BLUE);
        keepFix.toggle.setOnCheckedChangeListener((b, checked) ->
                putBoolean(ModuleSettings.KEY_GPS_KEEP_FIX, checked));

        accuracy = SettingRow.addValue(acc, R.string.set_accuracy_title, R.string.set_accuracy_summary)
                .icon(R.drawable.ic_row_accuracy, Accent.YELLOW);
        accuracy.view.setOnClickListener(v -> editNumber(R.string.set_accuracy_title,
                ModuleSettings.KEY_GPS_ACCURACY_METERS, current().accuracyMeters,
                0, ModuleSettings.MAX_GPS_ACCURACY_METERS, R.string.val_meters, new int[]{0, 20, 40, 100}));
        retry = SettingRow.addValue(acc, R.string.set_retry_title, R.string.set_retry_summary)
                .icon(R.drawable.ic_row_retry, Accent.YELLOW);
        retry.view.setOnClickListener(v -> editNumber(R.string.set_retry_title,
                ModuleSettings.KEY_GPS_RETRY_SECONDS, current().retrySeconds,
                0, ModuleSettings.MAX_GPS_RETRY_SECONDS, R.string.val_seconds, new int[]{0, 15, 30, 60}));
        timeout = SettingRow.addValue(acc, R.string.set_timeout_title, R.string.set_timeout_summary)
                .icon(R.drawable.ic_row_timeout, Accent.YELLOW);
        timeout.view.setOnClickListener(v -> editNumber(R.string.set_timeout_title,
                ModuleSettings.KEY_GPS_TIMEOUT_SECONDS, current().timeoutSeconds,
                0, ModuleSettings.MAX_GPS_TIMEOUT_SECONDS, R.string.val_seconds, new int[]{0, 30, 60, 120}));

        onlyWhenMoving = SettingRow.addSwitch(motion, R.string.set_moving_title, R.string.set_moving_summary)
                .icon(R.drawable.ic_row_moving, Accent.GREEN);
        onlyWhenMoving.toggle.setOnCheckedChangeListener((b, checked) ->
                putBoolean(ModuleSettings.KEY_GPS_ONLY_WHEN_MOVING, checked));
        heartbeat = SettingRow.addValue(motion, R.string.set_heartbeat_title, R.string.set_heartbeat_summary)
                .icon(R.drawable.ic_row_heartbeat, Accent.GREEN);
        heartbeat.view.setOnClickListener(v -> editNumber(R.string.set_heartbeat_title,
                ModuleSettings.KEY_GPS_HEARTBEAT_MINUTES, current().heartbeatMinutes,
                0, ModuleSettings.MAX_GPS_HEARTBEAT_MINUTES, R.string.val_minutes, new int[]{0, 15, 30, 60}));

        trackDistance = SettingRow.addValue(track, R.string.set_track_distance_title,
                R.string.set_track_distance_summary)
                .icon(R.drawable.ic_row_distance, Accent.BLUE);
        trackDistance.view.setOnClickListener(v -> editNumber(R.string.set_track_distance_title,
                ModuleSettings.KEY_GPS_TRACK_DISTANCE_METERS, current().trackDistanceMeters,
                0, ModuleSettings.MAX_GPS_TRACK_DISTANCE_METERS, R.string.val_meters, new int[]{5, 10, 20, 50}));
        SettingRow export = SettingRow.addLink(track, R.string.set_export_title, R.string.set_export_summary)
                .icon(R.drawable.ic_row_export, Accent.GREEN);
        export.view.setOnClickListener(v -> startExport());
        SettingRow importRow = SettingRow.addLink(track, R.string.set_import_title, R.string.set_import_summary)
                .icon(R.drawable.ic_row_import, Accent.GREEN);
        importRow.view.setOnClickListener(v -> startImport());
        locationSettings = SettingRow.addLink(other, R.string.set_location_settings_title,
                R.string.set_location_settings_summary)
                .icon(R.drawable.ic_row_location, Accent.BLUE);
        locationSettings.view.setOnClickListener(v -> openLocationSettings());
        reset = SettingRow.addLink(other, R.string.set_reset_title, R.string.set_reset_summary)
                .icon(R.drawable.ic_row_reset, Accent.YELLOW);
        reset.view.setOnClickListener(v -> confirmReset());
        clearHistory = SettingRow.addLink(other, R.string.set_clear_history_title, R.string.set_clear_history_summary)
                .icon(R.drawable.ic_row_clear_history, Accent.RED);
        clearHistory.view.setOnClickListener(v -> confirmClearHistory());

        super.onViewCreated(view, savedInstanceState);
    }

    private GpsSettings current() {
        return GpsSettings.read(host().prefs());
    }

    @Override
    void onModuleChanged() {
        SharedPreferences prefs = host().prefs();
        boolean active = prefs != null;
        hint.setText(active ? R.string.set_hint : R.string.set_hint_inactive);
        GpsSettings s = GpsSettings.read(prefs);
        syncing = true;
        if (active) {
            forceEntry.toggle.setChecked(prefs.getBoolean(ModuleSettings.KEY_FORCE_TIMELINE_ENTRY,
                    ModuleSettings.DEFAULT_FORCE_TIMELINE_ENTRY));
            forceEntry.toggle.jumpDrawablesToCurrentState();
        }
        gpsTracking.toggle.setChecked(s.enabled);
        gpsTracking.toggle.jumpDrawablesToCurrentState();
        keepFix.toggle.setChecked(s.keepFix);
        keepFix.toggle.jumpDrawablesToCurrentState();
        onlyWhenMoving.toggle.setChecked(s.onlyWhenMoving);
        onlyWhenMoving.toggle.jumpDrawablesToCurrentState();
        syncing = false;

        interval.value.setText(getString(R.string.val_seconds, s.intervalSeconds));
        accuracy.value.setText(s.accuracyMeters == 0 ? getString(R.string.val_no_requirement)
                : getString(R.string.val_meters, s.accuracyMeters));
        retry.value.setText(getString(R.string.val_seconds, s.retrySeconds));
        timeout.value.setText(s.timeoutSeconds == 0 ? getString(R.string.val_no_limit)
                : getString(R.string.val_seconds, s.timeoutSeconds));
        heartbeat.value.setText(s.heartbeatMinutes == 0 ? getString(R.string.val_off)
                : getString(R.string.val_minutes, s.heartbeatMinutes));
        trackDistance.value.setText(getString(R.string.val_meters, s.trackDistanceMeters));

        forceEntry.setEnabled(active);
        gpsTracking.setEnabled(active);
        interval.setEnabled(active);
        keepFix.setEnabled(active);
        // 保持 GPS 开启时不分轮，精度和超时用不上
        accuracy.setEnabled(active && !s.keepFix);
        retry.setEnabled(active && !s.keepFix && s.accuracyMeters > 0);
        timeout.setEnabled(active && !s.keepFix);
        onlyWhenMoving.setEnabled(active);
        heartbeat.setEnabled(active && s.onlyWhenMoving);
        trackDistance.setEnabled(active);
        reset.setEnabled(active);
        onGpsStatus();
    }

    @Override
    void onGpsStatus() {
        // 设备没有显著移动传感器时提示
        GpsStatus s = host().gpsStatus();
        onlyWhenMoving.summary.setText(s != null && !s.motionSensor
                ? R.string.set_moving_no_sensor : R.string.set_moving_summary);
    }

    private void putBoolean(String key, boolean value) {
        SharedPreferences prefs = host().prefs();
        if (prefs == null || syncing) return;
        prefs.edit().putBoolean(key, value).apply();
        saved();
    }

    private void putInt(String key, int value) {
        SharedPreferences prefs = host().prefs();
        if (prefs == null) return;
        prefs.edit().putInt(key, value).apply();
        saved();
    }

    private void saved() {
        host().showMessage(getString(R.string.settings_gps_saved));
        host().refreshGpsStatus();
        onModuleChanged();
    }

    /** 数字输入框：校验范围，下方可选快捷值。 */
    private void editNumber(int titleRes, String key, int currentValue, int min, int max,
                            int unitRes, int[] presets) {
        if (host().prefs() == null) return;
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_number_input, null);
        TextInputLayout layout = content.findViewById(R.id.number_layout);
        TextInputEditText edit = content.findViewById(R.id.number_edit);
        ChipGroup chips = content.findViewById(R.id.number_presets);
        layout.setHelperText(getString(R.string.dialog_range, min, max));
        layout.setSuffixText(unitSuffix(unitRes));
        edit.setText(String.valueOf(currentValue));
        edit.setSelection(edit.length());
        if (presets.length > 0) {
            chips.setVisibility(View.VISIBLE);
            for (int p : presets) {
                Chip chip = new Chip(requireContext());
                chip.setText(String.valueOf(p));
                chip.setOnClickListener(v -> {
                    edit.setText(String.valueOf(p));
                    edit.setSelection(edit.length());
                });
                chips.addView(chip);
            }
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(titleRes)
                .setView(content)
                .setPositiveButton(R.string.dialog_ok, null)
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        dialog.setOnShowListener(d -> {
            View ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Runnable validate = () -> {
                Integer v = parse(edit, min, max);
                layout.setError(v == null ? getString(R.string.dialog_invalid, min, max) : null);
                ok.setEnabled(v != null);
            };
            edit.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    validate.run();
                }
            });
            validate.run();
            ok.setOnClickListener(v -> {
                Integer value = parse(edit, min, max);
                if (value == null) return;
                if (value != currentValue) putInt(key, value);
                dialog.dismiss();
            });
        });
        dialog.show();
        edit.requestFocus();
    }

    /** 单位后缀，如「秒」：取 val_* 格式串去掉数字占位符。 */
    private String unitSuffix(int unitRes) {
        return getString(unitRes, 0).replace("0", "").trim();
    }

    private static Integer parse(TextInputEditText edit, int min, int max) {
        Editable e = edit.getText();
        if (e == null) return null;
        try {
            int v = Integer.parseInt(e.toString().trim());
            return v >= min && v <= max ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void confirmReset() {
        if (host().prefs() == null) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.set_reset_confirm)
                .setPositiveButton(R.string.set_reset_title, (d, w) -> {
                    SharedPreferences prefs = host().prefs();
                    if (prefs == null) return;
                    SharedPreferences.Editor editor = prefs.edit();
                    for (String key : ModuleSettings.GPS_KEYS) editor.remove(key);
                    editor.apply();
                    host().showMessage(getString(R.string.set_reset_done));
                    host().refreshGpsStatus();
                    onModuleChanged();
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    // ---- 清除 ----

    /** 先查出有多少个点，确认框里说清楚要删什么。 */
    private void confirmClearHistory() {
        final Context app = requireContext().getApplicationContext();
        background("clear-count", () -> {
            long n = HistoryDb.get(app).pointCount();
            onMain(() -> showClearDialog(n));
        });
    }

    /** 确认按钮倒数 3 秒后才能点，避免误删。 */
    private void showClearDialog(long points) {
        int n = (int) Math.min(Integer.MAX_VALUE, points);
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.set_clear_history_title)
                .setMessage(getResources().getQuantityString(R.plurals.set_clear_history_confirm, n, n))
                .setPositiveButton(R.string.set_clear_history_button, (d, w) -> clearHistory())
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        dialog.setOnShowListener(d -> {
            Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setEnabled(false);
            Context c = dialog.getContext();
            int[] left = {CLEAR_COUNTDOWN_SECONDS};
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    if (!dialog.isShowing()) return;
                    if (left[0] > 0) {
                        ok.setText(c.getString(R.string.set_clear_history_countdown, left[0]));
                        left[0]--;
                        main.postDelayed(this, 1000);
                    } else {
                        ok.setText(R.string.set_clear_history_button);
                        ok.setEnabled(true);
                    }
                }
            };
            tick.run();
        });
        dialog.show();
    }

    private void clearHistory() {
        final Context app = requireContext().getApplicationContext();
        background("clear-history", () -> {
            HistoryDb.get(app).clear();
            onMain(() -> host().showMessage(getString(R.string.set_clear_history_done)));
        });
    }

    // ---- 导出 ----

    private long gapMillis() {
        return TrackSegments.gapMillis(current().intervalSeconds);
    }

    private void startExport() {
        if (transferring) {
            host().showMessage(getString(R.string.transfer_busy));
            return;
        }
        final Context app = requireContext().getApplicationContext();
        background("export-count", () -> {
            long n = HistoryDb.get(app).pointCount();
            onMain(() -> {
                if (n == 0) {
                    host().showMessage(getString(R.string.export_none));
                } else {
                    showExportDialog(n);
                }
            });
        });
    }

    /** 选范围（全部 / 日期范围）和是否压缩，再让用户选保存位置。 */
    private void showExportDialog(long total) {
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_export, null);
        RadioGroup range = content.findViewById(R.id.export_range);
        RadioButton all = content.findViewById(R.id.export_all);
        Button pick = content.findViewById(R.id.export_pick_dates);
        CheckBox zip = content.findViewById(R.id.export_zip);
        TextView hint = content.findViewById(R.id.export_hint);
        int n = (int) Math.min(Integer.MAX_VALUE, total);
        all.setText(getResources().getQuantityString(R.plurals.export_all, n, n));
        hint.setText(getString(R.string.export_hint, Formats.duration(requireContext(), gapMillis())));
        // 选中的日期范围（本地日期，含两端）
        LocalDate[] dates = new LocalDate[2];
        Runnable pickDates = () -> pickDates(dates, () -> pick.setText(getString(R.string.dialog_date_range,
                DateTimeFormatter.ISO_LOCAL_DATE.format(dates[0]), DateTimeFormatter.ISO_LOCAL_DATE.format(dates[1]))));
        pick.setOnClickListener(v -> pickDates.run());
        range.setOnCheckedChangeListener((g, id) -> {
            boolean custom = id == R.id.export_custom;
            pick.setVisibility(custom ? View.VISIBLE : View.GONE);
            if (custom && dates[0] == null) pickDates.run();
        });
        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.set_export_title)
                .setView(content)
                .setPositiveButton(R.string.export_button, null)
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            boolean custom = range.getCheckedRadioButtonId() == R.id.export_custom;
            if (custom && dates[0] == null) {
                pickDates.run();
                return;
            }
            dialog.dismiss();
            if (custom) {
                exportRange(dates[0], dates[1], zip.isChecked());
            } else {
                exportAll(zip.isChecked());
            }
        }));
        dialog.show();
    }

    /** Material 的日期范围选择器，只能选到今天；选择结果是 UTC 0 点的毫秒数。 */
    private void pickDates(LocalDate[] dates, Runnable onPicked) {
        MaterialDatePicker.Builder<Pair<Long, Long>> b = MaterialDatePicker.Builder.dateRangePicker()
                .setTitleText(R.string.export_custom)
                .setCalendarConstraints(new CalendarConstraints.Builder()
                        .setEnd(MaterialDatePicker.todayInUtcMilliseconds())
                        .setValidator(DateValidatorPointBackward.now())
                        .build());
        if (dates[0] != null) b.setSelection(new Pair<>(utcMillis(dates[0]), utcMillis(dates[1])));
        MaterialDatePicker<Pair<Long, Long>> picker = b.build();
        picker.addOnPositiveButtonClickListener(sel -> {
            if (sel == null || sel.first == null || sel.second == null) return;
            dates[0] = Instant.ofEpochMilli(sel.first).atZone(ZoneOffset.UTC).toLocalDate();
            dates[1] = Instant.ofEpochMilli(sel.second).atZone(ZoneOffset.UTC).toLocalDate();
            onPicked.run();
        });
        picker.show(getChildFragmentManager(), "export_dates");
    }

    private static long utcMillis(LocalDate d) {
        return d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    private void exportAll(boolean zip) {
        String name = "TimelinePlus-tracks-" + FILE_DATE.format(LocalDate.now());
        launchExport(new PendingExport(Long.MIN_VALUE, Long.MAX_VALUE, zip, name));
    }

    /** 按本地时间的整天导出，from 和 to 都包含。 */
    private void exportRange(LocalDate from, LocalDate to, boolean zip) {
        ZoneId zone = ZoneId.systemDefault();
        long start = from.atStartOfDay(zone).toInstant().toEpochMilli();
        long end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        String name = "TimelinePlus-tracks-" + FILE_DATE.format(from)
                + (from.equals(to) ? "" : "-" + FILE_DATE.format(to));
        final Context app = requireContext().getApplicationContext();
        background("export-count", () -> {
            long n = HistoryDb.get(app).pointCount(start, end);
            onMain(() -> {
                if (n == 0) {
                    host().showMessage(getString(R.string.export_range_empty));
                } else {
                    launchExport(new PendingExport(start, end, zip, name));
                }
            });
        });
    }

    private void launchExport(PendingExport e) {
        pendingExport = e;
        try {
            if (e.zip) {
                createZip.launch(e.baseName + ".zip");
            } else {
                createGpx.launch(e.baseName + ".gpx");
            }
        } catch (ActivityNotFoundException ex) {
            pendingExport = null;
            host().showMessage(getString(R.string.file_picker_unavailable));
        }
    }

    private void onExportTarget(@Nullable Uri uri) {
        PendingExport e = pendingExport;
        pendingExport = null;
        if (uri == null || e == null || transferring) return;
        transferring = true;
        host().showMessage(getString(R.string.export_running));
        final Context app = requireContext().getApplicationContext();
        final long gap = gapMillis();
        background("export", () -> {
            String message;
            try {
                int n = TrackTransfer.export(app, uri, e.zip, e.baseName + ".gpx", e.fromMillis, e.toMillis, gap);
                message = app.getResources().getQuantityString(R.plurals.export_done, n, n);
            } catch (IOException | RuntimeException ex) {
                message = app.getString(R.string.export_failed, String.valueOf(ex.getMessage()));
            }
            final String m = message;
            main.post(() -> {
                transferring = false;
                if (isAdded()) host().showMessage(m);
            });
        });
    }

    // ---- 导入 ----

    private void startImport() {
        if (transferring) {
            host().showMessage(getString(R.string.transfer_busy));
            return;
        }
        try {
            openTrack.launch(new String[]{"*/*"});
        } catch (ActivityNotFoundException e) {
            host().showMessage(getString(R.string.file_picker_unavailable));
        }
    }

    private void onImportSource(@Nullable Uri uri) {
        if (uri == null || transferring) return;
        transferring = true;
        host().showMessage(getString(R.string.import_running));
        final Context app = requireContext().getApplicationContext();
        background("import", () -> {
            String message;
            try {
                TrackTransfer.ImportResult r = TrackTransfer.importFrom(app, uri);
                message = app.getString(R.string.import_done, r.added, r.duplicates, r.invalid);
            } catch (GpxReader.FormatException e) {
                message = app.getString(R.string.import_not_gpx);
            } catch (IOException | RuntimeException e) {
                message = app.getString(R.string.import_failed, String.valueOf(e.getMessage()));
            }
            final String m = message;
            main.post(() -> {
                transferring = false;
                if (isAdded()) host().showMessage(m);
            });
        });
    }

    // ---- 工具 ----

    private static void background(String name, Runnable r) {
        new Thread(r, "TimelinePlus-" + name).start();
    }

    /** 回到主线程执行；页面已经关掉时不执行。 */
    private void onMain(Runnable r) {
        main.post(() -> {
            if (isAdded()) r.run();
        });
    }

    private void openMapsAppInfo() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", MapsInspector.MAPS_PACKAGE, null));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "open Maps app info failed", e);
        }
    }

    private void openLocationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } catch (ActivityNotFoundException e) {
            host().showMessage(getString(R.string.settings_link_failed));
        }
    }
}
