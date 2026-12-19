package io.github.markjoker.timelineplus.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.core.content.ContextCompat;

import io.github.markjoker.timelineplus.gps.GpsStatusContract;

/**
 * 页面可见期间每隔 {@link #POLL_MS} 向 GMS 进程查询一次 GPS 打点状态。
 * 回调都在主线程。超过 {@link #TIMEOUT_MS} 没有回复就报告连不上。
 */
final class GpsStatusClient {
    interface Listener {
        /** status 为 null 表示 GMS 没有回复（模块还没加载进 GMS）。 */
        void onGpsStatus(GpsStatus status);
    }

    static final long POLL_MS = 2000;
    private static final long TIMEOUT_MS = 5000;

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    private long startedAt;
    private long lastReplyAt;
    private GpsStatus latest;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (!running) return;
            lastReplyAt = SystemClock.elapsedRealtime();
            latest = GpsStatus.from(intent);
            listener.onGpsStatus(latest);
        }
    };

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            query();
            long now = SystemClock.elapsedRealtime();
            long since = lastReplyAt > 0 ? lastReplyAt : startedAt;
            if (now - since > TIMEOUT_MS) {
                latest = null;
                listener.onGpsStatus(null);
            }
            main.postDelayed(this, POLL_MS);
        }
    };

    GpsStatusClient(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        startedAt = SystemClock.elapsedRealtime();
        lastReplyAt = 0;
        // 回复来自 GMS（另一个应用），必须导出
        ContextCompat.registerReceiver(context, receiver,
                new IntentFilter(GpsStatusContract.ACTION_STATUS), ContextCompat.RECEIVER_EXPORTED);
        main.post(poll);
    }

    void stop() {
        if (!running) return;
        running = false;
        main.removeCallbacks(poll);
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
            // 没注册上
        }
    }

    /** 设置刚改过时立即查一次，不用等下一个轮询周期。 */
    void refreshSoon() {
        if (running) main.postDelayed(this::query, 300);
    }

    /** 最近一次回复；还没收到或已超时为 null。 */
    GpsStatus latest() {
        return latest;
    }

    /** 已经等过一个超时周期还没回复。 */
    boolean timedOut() {
        long since = lastReplyAt > 0 ? lastReplyAt : startedAt;
        return running && latest == null && SystemClock.elapsedRealtime() - since > TIMEOUT_MS;
    }

    private void query() {
        context.sendBroadcast(new Intent(GpsStatusContract.ACTION_QUERY)
                .setPackage(GpsStatusContract.GMS_PACKAGE));
    }
}
