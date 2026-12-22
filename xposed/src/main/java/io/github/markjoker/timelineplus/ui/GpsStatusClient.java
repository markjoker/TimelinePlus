package io.github.markjoker.timelineplus.ui;

import android.os.Handler;
import android.os.Looper;

import io.github.markjoker.timelineplus.recorder.Recorder;

/**
 * 页面可见期间每隔 {@link #POLL_MS} 向记录服务（同一进程）查询一次状态。回调都在主线程。
 */
final class GpsStatusClient {
    interface Listener {
        /** status 为 null 表示记录服务没在运行。 */
        void onGpsStatus(GpsStatus status);
    }

    static final long POLL_MS = 2000;

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    /** 已经收到过至少一次回答（包括「服务没在运行」）。 */
    private boolean answered;
    private GpsStatus latest;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            query();
            main.postDelayed(this, POLL_MS);
        }
    };

    GpsStatusClient(Listener listener) {
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        answered = false;
        main.post(poll);
    }

    void stop() {
        if (!running) return;
        running = false;
        main.removeCallbacks(poll);
    }

    /** 设置刚改过、服务刚启动时尽快查一次，不用等下一个轮询周期。 */
    void refreshSoon() {
        if (running) main.postDelayed(this::query, 300);
    }

    /** 最近一次状态；还没查到或服务没在运行时为 null。 */
    GpsStatus latest() {
        return latest;
    }

    /** 已经查过，记录服务没在运行。 */
    boolean notRunning() {
        return answered && latest == null;
    }

    private void query() {
        Recorder.queryStatus(status -> {
            if (!running) return;
            answered = true;
            latest = status == null ? null : GpsStatus.from(status);
            listener.onGpsStatus(latest);
        });
    }
}
