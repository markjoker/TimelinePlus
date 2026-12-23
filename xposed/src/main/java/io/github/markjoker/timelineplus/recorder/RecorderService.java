package io.github.markjoker.timelineplus.recorder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import io.github.markjoker.timelineplus.R;

import static io.github.markjoker.timelineplus.recorder.GpsStatusContract.*;

/**
 * 轨迹记录的前台服务（类型 location）：持有 {@link Recorder}，记录期间常驻一条通知。
 *
 * 由 {@link RecorderControl#sync} 启动；设置里关掉记录时 Recorder 回调 onDisabled，服务自己停下。
 * 被系统杀掉后按 START_STICKY 重启；开机和应用升级后由 {@link RecorderBootReceiver} 重新启动。
 */
public class RecorderService extends Service implements Recorder.Listener {
    private static final String TAG = "TimelinePlus";
    private static final String CHANNEL_ID = "recording";
    private static final int NOTIFICATION_ID = 1;
    /** 有新轨迹点时，通知里的距离最多这么久刷新一次。 */
    private static final long PROGRESS_REFRESH_MS = 30_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** 主线程写，worker 线程的回调里读。 */
    private volatile Recorder recorder;
    private NotificationManager notifications;
    /** 只在 worker 线程读写。 */
    private long lastProgressAt;
    /** 通知里最近显示的状态；worker 线程写，主线程重新进入前台时读。 */
    private volatile String lastText;

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // startForegroundService 之后必须尽快 startForeground，否则系统会让应用崩溃，所以先进入前台再判断
        if (!enterForeground()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!GpsSettings.read(RecorderPrefs.get(this)).enabled
                || !RecorderControl.hasLocationPermission(this)) {
            stopRecording();
            return START_NOT_STICKY;
        }
        if (recorder == null) {
            recorder = new Recorder(this, this);
            recorder.start();
        }
        // 设置页开关活动识别、给了权限后会再发一次启动命令，这里按最新条件订阅或退订
        ActivityTracker.sync(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Recorder r = recorder;
        // 先清掉，shutdown 时 worker 线程里的状态回调就不会再去刷新通知
        recorder = null;
        if (r != null) r.shutdown();
        ActivityTracker.stop(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean enterForeground() {
        try {
            // 已经在记录时（打开应用会再调一次 startForegroundService）沿用当前状态，不退回「正在启动」
            String text = lastText;
            ServiceCompat.startForeground(this, NOTIFICATION_ID,
                    buildNotification(text != null ? text : getString(R.string.rec_notification_starting)),
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : 0);
            return true;
        } catch (RuntimeException e) {
            // 没有定位权限（SecurityException），或从后台启动前台服务被拒（Android 12+ 的
            // ForegroundServiceStartNotAllowedException）。下次打开应用时再启动。
            Log.w(TAG, "recorder: start foreground failed", e);
            return false;
        }
    }

    private void stopRecording() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ---- Recorder.Listener（worker 线程）----

    @Override
    public void onStateChanged() {
        refreshNotification();
    }

    @Override
    public void onProgress() {
        // 在主线程做，和 onDestroy 里的退订不会交错
        main.post(() -> {
            if (recorder != null) ActivityTracker.refreshIfStale(this);
        });
        long now = SystemClock.elapsedRealtime();
        if (now - lastProgressAt < PROGRESS_REFRESH_MS) return;
        lastProgressAt = now;
        refreshNotification();
    }

    @Override
    public void onDisabled() {
        main.post(this::stopRecording);
    }

    private void refreshNotification() {
        Recorder r = recorder;
        if (r == null) return;
        String text = describe(r.buildStatus());
        if (text.equals(lastText)) return;
        lastText = text;
        try {
            notifications.notify(NOTIFICATION_ID, buildNotification(text));
        } catch (RuntimeException e) {
            Log.w(TAG, "recorder: update notification failed", e);
        }
    }

    /** 通知内容：当前状态，加上本次已记录的距离。 */
    private String describe(Intent s) {
        String state = s.getStringExtra(EXTRA_STATE);
        double meters = s.getDoubleExtra(EXTRA_DISTANCE_M, 0);
        String distance = meters < 1000 ? getString(R.string.fmt_meters, meters)
                : getString(R.string.fmt_kilometers, meters / 1000);
        if (STATE_STILL.equals(state)) return getString(R.string.rec_notification_still, distance);
        if (STATE_OFF.equals(state) || state == null) return getString(R.string.rec_notification_starting);
        if (!s.getBooleanExtra(EXTRA_PROVIDER_ENABLED, true)) {
            return getString(R.string.rec_notification_location_off);
        }
        if (STATE_WAITING.equals(state)) return getString(R.string.rec_notification_waiting, distance);
        return getString(R.string.rec_notification_locating, distance);
    }

    // ---- 通知 ----

    private void createChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.rec_channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.rec_channel_description));
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
    }

    private Notification buildNotification(String text) {
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (open == null) {
            // 桌面图标被隐藏时没有启动入口，直接打开设置页
            open = new Intent().setClassName(this, "io.github.markjoker.timelineplus.ui.MainActivity");
        }
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_recording)
                .setContentTitle(getString(R.string.rec_notification_title))
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }
}
