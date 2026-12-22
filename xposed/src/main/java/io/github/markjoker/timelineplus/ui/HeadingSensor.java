package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

/**
 * 手机朝向（相对正北的度数，0–360），给地图上的当前位置画方向扇形，和 Google 地图一样用罗盘而不是 GPS 航向：
 * 站着不动也能看出朝哪边。用旋转矢量传感器（加速度计、陀螺仪和磁力计融合），不需要任何权限；
 * 没有时退回地磁旋转矢量。知道位置后加上当地磁偏角，换算到真北。
 *
 * 回调在主线程，最多约 15 次/秒，变化不到 1° 不回调。只在地图可见时注册。
 */
final class HeadingSensor implements SensorEventListener {
    interface Listener {
        void onHeading(float degrees);
    }

    private static final long MIN_INTERVAL_MS = 66;
    private static final float MIN_CHANGE_DEG = 1f;
    /** 低通滤波系数：越小越平稳，越大越跟手。 */
    private static final float SMOOTHING = 0.25f;

    private final SensorManager manager;
    private final Sensor sensor;
    private final Display display;
    private final Listener listener;
    private final float[] rotation = new float[9];
    private final float[] remapped = new float[9];
    private final float[] orientation = new float[3];
    private boolean running;
    private float declination;
    private float smoothed = Float.NaN;
    private float reported = Float.NaN;
    private long reportedAt;

    HeadingSensor(Context context, Listener listener) {
        this.listener = listener;
        manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor s = null;
        if (manager != null) {
            s = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (s == null) s = manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
        }
        sensor = s;
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        display = wm != null ? wm.getDefaultDisplay() : null;
    }

    boolean available() {
        return sensor != null;
    }

    void start() {
        if (running || sensor == null) return;
        running = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
    }

    void stop() {
        if (!running) return;
        manager.unregisterListener(this);
        running = false;
        smoothed = Float.NaN;
        reported = Float.NaN;
    }

    /** 按位置（WGS-84）更新磁偏角。 */
    void setLocation(double lat, double lng, double altitude) {
        double alt = Double.isNaN(altitude) ? 0 : altitude;
        declination = new GeomagneticField((float) lat, (float) lng, (float) alt, System.currentTimeMillis())
                .getDeclination();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values);
        // 屏幕横过来时，坐标系跟着屏幕转
        int x = SensorManager.AXIS_X;
        int y = SensorManager.AXIS_Y;
        switch (display != null ? display.getRotation() : Surface.ROTATION_0) {
            case Surface.ROTATION_90: x = SensorManager.AXIS_Y; y = SensorManager.AXIS_MINUS_X; break;
            case Surface.ROTATION_180: x = SensorManager.AXIS_MINUS_X; y = SensorManager.AXIS_MINUS_Y; break;
            case Surface.ROTATION_270: x = SensorManager.AXIS_MINUS_Y; y = SensorManager.AXIS_X; break;
            default: break;
        }
        SensorManager.remapCoordinateSystem(rotation, x, y, remapped);
        SensorManager.getOrientation(remapped, orientation);
        float heading = normalize((float) Math.toDegrees(orientation[0]) + declination);
        smoothed = Float.isNaN(smoothed) ? heading : normalize(smoothed + SMOOTHING * delta(smoothed, heading));
        long now = SystemClock.elapsedRealtime();
        if (!Float.isNaN(reported) && (now - reportedAt < MIN_INTERVAL_MS
                || Math.abs(delta(reported, smoothed)) < MIN_CHANGE_DEG)) {
            return;
        }
        reported = smoothed;
        reportedAt = now;
        listener.onHeading(smoothed);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** 从 a 转到 b 的最短角度差，-180 到 180。 */
    static float delta(float a, float b) {
        float d = (b - a) % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    static float normalize(float deg) {
        float d = deg % 360f;
        return d < 0 ? d + 360f : d;
    }
}
