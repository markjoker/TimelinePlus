package io.github.markjoker.timelineplus.recorder;

import android.Manifest;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * 启动或停止记录服务，以及查询它依赖的权限和系统设置。
 *
 * 必需：精确定位。没有它服务不启动。
 * 建议：后台定位「始终允许」（被系统杀掉后重启、开机自启时才能定位）、通知、精确闹钟、
 * 不受电池优化限制。缺了照样能记，只是可能断档，设置页会逐项提示。
 */
public final class RecorderControl {
    private static final String TAG = "TimelinePlus";

    private RecorderControl() {
    }

    /** 按设置启动或停止记录服务。开启了但没有定位权限时什么也不做，由设置页提示。 */
    public static void sync(Context context) {
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, RecorderService.class);
        if (!GpsSettings.read(RecorderPrefs.get(app)).enabled) {
            app.stopService(intent);
            return;
        }
        if (!hasLocationPermission(app)) return;
        try {
            ContextCompat.startForegroundService(app, intent);
        } catch (RuntimeException e) {
            // 应用在后台时 Android 12+ 不允许启动前台服务（ForegroundServiceStartNotAllowedException）
            Log.w(TAG, "recorder: start service failed", e);
        }
    }

    public static boolean hasLocationPermission(Context c) {
        return granted(c, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    /** 后台定位「始终允许」。Android 10 以前没有这项，有前台定位权限就够了。 */
    public static boolean hasBackgroundLocation(Context c) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                || granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION);
    }

    public static boolean hasNotificationPermission(Context c) {
        return NotificationManagerCompat.from(c).areNotificationsEnabled();
    }

    public static boolean canScheduleExactAlarms(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    public static boolean ignoresBatteryOptimizations(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    private static boolean granted(Context c, String permission) {
        return ContextCompat.checkSelfPermission(c, permission) == PackageManager.PERMISSION_GRANTED;
    }
}
