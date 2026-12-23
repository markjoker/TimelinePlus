package io.github.markjoker.timelineplus.recorder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.google.android.gms.location.ActivityRecognitionResult;
import com.google.android.gms.location.DetectedActivity;

import io.github.markjoker.timelineplus.history.HistoryDb;
import io.github.markjoker.timelineplus.track.ActivitySample;

/**
 * 接收 Google Play 服务送来的活动识别结果，只留可能性最高的一种存进数据库。
 * 只接收 {@link ActivityTracker} 发出的 PendingIntent（不导出）。
 */
public class ActivityReceiver extends BroadcastReceiver {
    static final String ACTION = "io.github.markjoker.timelineplus.action.ACTIVITY";
    private static final String TAG = "TimelinePlus";
    /** 「用脚移动」时，细分的走或跑的可能性至少这么高才用细分结果。 */
    private static final int FOOT_DETAIL_MIN = 50;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction()) || !ActivityRecognitionResult.hasResult(intent)) return;
        ActivityTracker.onResult();
        ActivityRecognitionResult result = ActivityRecognitionResult.extractResult(intent);
        ActivitySample sample = result != null ? toSample(result) : null;
        if (sample == null) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                HistoryDb.get(app).insertActivity(sample);
            } catch (RuntimeException e) {
                Log.w(TAG, "activity: save failed", e);
            } finally {
                pending.finish();
            }
        }, "TimelinePlus-activity").start();
    }

    /** 可能性最高的一种；「手机倾斜」「不知道」不算。「用脚移动」有细分的走或跑时用细分的。 */
    static ActivitySample toSample(ActivityRecognitionResult r) {
        DetectedActivity best = null;
        DetectedActivity walk = null;
        DetectedActivity run = null;
        for (DetectedActivity a : r.getProbableActivities()) {
            if (a.getType() == DetectedActivity.WALKING) walk = a;
            if (a.getType() == DetectedActivity.RUNNING) run = a;
            if (typeOf(a.getType()) == null) continue;
            if (best == null || a.getConfidence() > best.getConfidence()) best = a;
        }
        if (best == null) return null;
        if (best.getType() == DetectedActivity.ON_FOOT) {
            DetectedActivity detail = walk == null ? run
                    : run == null ? walk : (run.getConfidence() > walk.getConfidence() ? run : walk);
            if (detail != null && detail.getConfidence() >= FOOT_DETAIL_MIN) best = detail;
        }
        return new ActivitySample(r.getTime(), typeOf(best.getType()), best.getConfidence());
    }

    private static ActivitySample.Type typeOf(int t) {
        switch (t) {
            case DetectedActivity.STILL: return ActivitySample.Type.STILL;
            case DetectedActivity.ON_FOOT: return ActivitySample.Type.FOOT;
            case DetectedActivity.WALKING: return ActivitySample.Type.WALK;
            case DetectedActivity.RUNNING: return ActivitySample.Type.RUN;
            case DetectedActivity.ON_BICYCLE: return ActivitySample.Type.CYCLE;
            case DetectedActivity.IN_VEHICLE: return ActivitySample.Type.VEHICLE;
            default: return null;
        }
    }
}
