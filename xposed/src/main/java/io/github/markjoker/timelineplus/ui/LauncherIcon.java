package io.github.markjoker.timelineplus.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * 桌面图标：manifest 里的 activity-alias {@code .ui.LauncherActivity}，可在「更多」页隐藏。
 *
 * alias 在 manifest 里默认禁用，首次启动时再打开。如果 manifest 里默认启用、运行时再禁用，
 * Android 10+ 的启动器会改为显示一个打开「应用信息」的替代图标，隐藏不掉。
 * 所以首次打开模块（从 LSPosed 进入设置）之后，桌面上才会出现图标。
 */
final class LauncherIcon {
    private static final String ALIAS = "io.github.markjoker.timelineplus.ui.LauncherActivity";
    private static final String LOCAL_PREFS = "local";
    private static final String KEY_INITIALIZED = "launcher_icon_initialized";

    private LauncherIcon() {
    }

    static void initIfNeeded(Context context) {
        SharedPreferences local = context.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE);
        if (local.getBoolean(KEY_INITIALIZED, false)) return;
        setShown(context, true);
        local.edit().putBoolean(KEY_INITIALIZED, true).apply();
    }

    static boolean isShown(Context context) {
        int state = context.getPackageManager().getComponentEnabledSetting(component(context));
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    static void setShown(Context context, boolean shown) {
        context.getPackageManager().setComponentEnabledSetting(component(context),
                shown ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    private static ComponentName component(Context context) {
        return new ComponentName(context.getPackageName(), ALIAS);
    }
}
