package io.github.markjoker.timelineplus.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import io.github.markjoker.timelineplus.ModuleSettings;
import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.gps.GpsSettings;
import io.github.markjoker.timelineplus.timelineentry.MapsInspector;

/**
 * 设置：强制显示时间轴入口和 GPS 打点总开关，GPS 打点参数（参考 GPSLogger 的常规和性能菜单，
 * 只保留对时间轴有用的项）。改动写入 Remote Preferences，GMS 进程监听到后立即按新设置调度。
 */
public class GpsSettingsFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";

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
    private boolean syncing;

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

        locationSettings = SettingRow.addLink(other, R.string.set_location_settings_title,
                R.string.set_location_settings_summary)
                .icon(R.drawable.ic_row_location, Accent.BLUE);
        locationSettings.view.setOnClickListener(v -> openLocationSettings());
        reset = SettingRow.addLink(other, R.string.set_reset_title, R.string.set_reset_summary)
                .icon(R.drawable.ic_row_reset, Accent.YELLOW);
        reset.view.setOnClickListener(v -> confirmReset());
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
