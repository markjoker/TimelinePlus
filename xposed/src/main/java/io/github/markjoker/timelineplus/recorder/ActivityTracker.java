package io.github.markjoker.timelineplus.recorder;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.location.ActivityRecognition;

/**
 * 活动识别：记录期间向 Google Play 服务订阅「现在在走路、跑步、骑车还是坐车」，结果由
 * {@link ActivityReceiver} 存进数据库，时间轴分类路程时用（见 {@code DayTimeline}）。
 *
 * 只在三个条件都满足时开：手机上有可用的 Google Play 服务、设置里开着（默认开）、给了「身体活动」权限。
 * 缺任何一个都不订阅，时间轴按速度判断。识别靠手机的运动传感器，Google Play 服务在静止时会自己降低频率，
 * 耗电很少；它不需要定位，也不会多开 GPS。
 */
public final class ActivityTracker {
    private static final String TAG = "TimelinePlus";
    /** 希望的结果间隔：移动时大约每半分钟一次，Google Play 服务可能更快或更慢。 */
    private static final long INTERVAL_MS = 30_000L;
    /** 移动中这么久没有新结果就重新订阅；和时间轴里一次结果的有效期相同。 */
    static final long STALE_MS = 3 * 60_000L;

    /** 最近一次收到结果、最近一次订阅的时间（elapsedRealtime）。只在主线程读写。 */
    private static long lastResultAt;
    private static long lastSubscribeAt;
    /** Android 10 以前，活动识别权限由 Google Play 服务定义。 */
    private static final String LEGACY_PERMISSION = "com.google.android.gms.permission.ACTIVITY_RECOGNITION";

    private ActivityTracker() {
    }

    /** 手机上有没有可用的 Google Play 服务。 */
    public static boolean available(Context c) {
        try {
            return GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 要申请的权限名：Android 10 起是系统的「身体活动」权限。 */
    public static String permission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? Manifest.permission.ACTIVITY_RECOGNITION : LEGACY_PERMISSION;
    }

    public static boolean hasPermission(Context c) {
        return ContextCompat.checkSelfPermission(c, permission()) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean enabled(Context c) {
        return RecorderPrefs.get(c).getBoolean(RecorderPrefs.KEY_ACTIVITY_RECOGNITION,
                RecorderPrefs.DEFAULT_ACTIVITY_RECOGNITION);
    }

    /** 现在能不能用：有 Google Play 服务、设置开着、给了权限。 */
    public static boolean usable(Context c) {
        return enabled(c) && available(c) && hasPermission(c);
    }

    /** 按当前条件订阅或退订。记录服务启动、每次收到启动命令时调用；重复订阅会替换上一次，不会叠加。 */
    @SuppressLint("MissingPermission") // usable() 里已经检查过权限
    static void sync(Context c) {
        if (!usable(c)) {
            stop(c);
            return;
        }
        lastSubscribeAt = SystemClock.elapsedRealtime();
        try {
            ActivityRecognition.getClient(c).requestActivityUpdates(INTERVAL_MS, pendingIntent(c))
                    .addOnFailureListener(e -> Log.w(TAG, "activity: subscribe failed", e));
        } catch (RuntimeException e) {
            Log.w(TAG, "activity: subscribe failed", e);
        }
    }

    /** 收到了一次结果。主线程调用。 */
    static void onResult() {
        lastResultAt = SystemClock.elapsedRealtime();
    }

    /**
     * 存下新轨迹点时调用（主线程）。静止时熄屏后 Google Play 服务会降低识别频率，之后开始移动也可能迟迟
     * 不恢复（实测跑步 50 多分钟只来了一次结果），所以太久没有结果时重新订阅。
     */
    static void refreshIfStale(Context c) {
        if (isStale(SystemClock.elapsedRealtime(), lastResultAt, lastSubscribeAt) && usable(c)) sync(c);
    }

    /** 最近的结果和最近的订阅都超过 {@link #STALE_MS}：重新订阅后也要等这么久才再试。 */
    static boolean isStale(long now, long lastResultAt, long lastSubscribeAt) {
        return now - Math.max(lastResultAt, lastSubscribeAt) >= STALE_MS;
    }

    /** 退订。记录服务停下时调用；没订阅过也没关系。 */
    @SuppressLint("MissingPermission")
    static void stop(Context c) {
        if (!available(c)) return;
        try {
            ActivityRecognition.getClient(c).removeActivityUpdates(pendingIntent(c));
        } catch (RuntimeException e) {
            // 没有权限时退订也会抛 SecurityException：本来就没订阅
        }
    }

    /**
     * 结果送到 {@link ActivityReceiver}。必须是可变的 PendingIntent：Google Play 服务要往里面填结果；
     * 目标是应用内显式的接收者，别的应用改不了去向。
     */
    private static PendingIntent pendingIntent(Context c) {
        Intent i = new Intent(c, ActivityReceiver.class).setAction(ActivityReceiver.ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
        return PendingIntent.getBroadcast(c, 0, i, flags);
    }
}
