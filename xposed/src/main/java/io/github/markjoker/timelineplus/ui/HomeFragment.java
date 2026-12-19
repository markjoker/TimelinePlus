package io.github.markjoker.timelineplus.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;

import io.github.libxposed.service.XposedService;
import io.github.markjoker.timelineplus.ModuleSettings;
import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.timelineentry.MapsInspector;

/** 首页：模块状态、强制显示时间轴入口、GPS 打点开关和实时状态。 */
public class HomeFragment extends TabFragment {
    private static final String TAG = "TimelinePlus";

    private MaterialCardView statusCard;
    private ImageView statusIcon;
    private TextView statusTitle;
    private TextView statusSummary;
    private SettingRow forceEntry;
    private SettingRow gpsTracking;
    private ImageView gpsStatusIcon;
    private TextView gpsStatusText;
    private View overviewButton;
    private View settingsButton;
    private boolean syncing;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        statusCard = view.findViewById(R.id.status_card);
        statusIcon = view.findViewById(R.id.status_icon);
        statusTitle = view.findViewById(R.id.status_title);
        statusSummary = view.findViewById(R.id.status_summary);
        gpsStatusIcon = view.findViewById(R.id.gps_status_icon);
        gpsStatusText = view.findViewById(R.id.gps_status_text);
        overviewButton = view.findViewById(R.id.button_gps_overview);
        settingsButton = view.findViewById(R.id.button_gps_settings);

        forceEntry = SettingRow.addSwitch(view.findViewById(R.id.home_maps_rows),
                R.string.settings_force_timeline_entry_title, R.string.settings_force_timeline_entry_summary);
        forceEntry.toggle.setOnCheckedChangeListener((b, checked) -> {
            SharedPreferences prefs = host().prefs();
            // 同步已保存状态时不写入
            if (prefs == null || syncing) return;
            prefs.edit().putBoolean(ModuleSettings.KEY_FORCE_TIMELINE_ENTRY, checked).apply();
            host().showMessage(getString(R.string.settings_restart_maps_hint),
                    R.string.settings_action_maps_info, this::openMapsAppInfo);
        });

        gpsTracking = SettingRow.addSwitch(view.findViewById(R.id.home_gps_rows),
                R.string.settings_gps_tracking_title, R.string.settings_gps_tracking_summary);
        gpsTracking.toggle.setOnCheckedChangeListener((b, checked) -> {
            SharedPreferences prefs = host().prefs();
            if (prefs == null || syncing) return;
            prefs.edit().putBoolean(ModuleSettings.KEY_GPS_TRACKING, checked).apply();
            host().showMessage(getString(R.string.settings_gps_saved));
            host().refreshGpsStatus();
            onGpsStatus();
        });
        overviewButton.setOnClickListener(v -> host().selectTab(R.id.nav_overview));
        settingsButton.setOnClickListener(v -> host().selectTab(R.id.nav_settings));

        super.onViewCreated(view, savedInstanceState);
    }

    @Override
    void onModuleChanged() {
        SharedPreferences prefs = host().prefs();
        boolean active = prefs != null;
        showStatus(host().service(), active);
        forceEntry.setEnabled(active);
        gpsTracking.setEnabled(active);
        if (active) {
            syncing = true;
            forceEntry.toggle.setChecked(prefs.getBoolean(ModuleSettings.KEY_FORCE_TIMELINE_ENTRY,
                    ModuleSettings.DEFAULT_FORCE_TIMELINE_ENTRY));
            forceEntry.toggle.jumpDrawablesToCurrentState();
            gpsTracking.toggle.setChecked(prefs.getBoolean(ModuleSettings.KEY_GPS_TRACKING,
                    ModuleSettings.DEFAULT_GPS_TRACKING));
            gpsTracking.toggle.jumpDrawablesToCurrentState();
            syncing = false;
        }
        onGpsStatus();
    }

    @Override
    void onGpsStatus() {
        GpsStatusText t = GpsStatusText.describe(requireContext(), host());
        gpsStatusText.setText(t.line);
        gpsStatusIcon.setImageTintList(ColorStateList.valueOf(toneColor(t.tone)));
    }

    private int toneColor(GpsStatusText.Tone tone) {
        switch (tone) {
            case ACTIVE:
                return MaterialColors.getColor(gpsStatusIcon, androidx.appcompat.R.attr.colorPrimary);
            case OK:
                return requireContext().getColor(R.color.status_success);
            case WARN:
                return requireContext().getColor(R.color.status_warning);
            case ERROR:
                return MaterialColors.getColor(gpsStatusIcon, androidx.appcompat.R.attr.colorError);
            default:
                return MaterialColors.getColor(gpsStatusIcon,
                        com.google.android.material.R.attr.colorOnSurfaceVariant);
        }
    }

    private void showStatus(XposedService service, boolean active) {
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

    private void openMapsAppInfo() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", MapsInspector.MAPS_PACKAGE, null));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "open Maps app info failed", e);
        }
    }
}
