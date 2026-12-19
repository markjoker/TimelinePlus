package io.github.markjoker.timelineplus.ui;

import android.content.Context;

import io.github.markjoker.timelineplus.R;

/** 概览和状态行用的数值格式。 */
final class Formats {
    private Formats() {
    }

    /** 时长取最大的两级单位，例如「45 秒」「3 分 12 秒」「2 小时 5 分」。 */
    static String duration(Context c, long ms) {
        if (ms < 0) return c.getString(R.string.value_none);
        long s = ms / 1000;
        if (s < 60) return c.getString(R.string.fmt_seconds, (int) s);
        long m = s / 60;
        if (m < 60) return c.getString(R.string.fmt_minutes_seconds, (int) m, (int) (s % 60));
        long h = m / 60;
        if (h < 24) return c.getString(R.string.fmt_hours_minutes, (int) h, (int) (m % 60));
        return c.getString(R.string.fmt_days_hours, (int) (h / 24), (int) (h % 24));
    }

    /** 「12 秒前」；不到 1 秒显示「刚刚」。 */
    static String ago(Context c, long ms) {
        if (ms < 0) return c.getString(R.string.value_none);
        if (ms < 1000) return c.getString(R.string.value_now);
        return c.getString(R.string.fmt_ago, duration(c, ms));
    }

    static String accuracy(Context c, float meters) {
        return Float.isNaN(meters) ? c.getString(R.string.value_none)
                : c.getString(R.string.fmt_accuracy, meters);
    }

    static String distance(Context c, double meters) {
        return meters < 1000 ? c.getString(R.string.fmt_meters, meters)
                : c.getString(R.string.fmt_kilometers, meters / 1000);
    }

    static String altitude(Context c, double meters) {
        return Double.isNaN(meters) ? c.getString(R.string.value_none)
                : c.getString(R.string.fmt_meters, meters);
    }

    /** GPS 速度单位是米/秒，显示为公里/时。 */
    static String speed(Context c, float metersPerSecond) {
        return Float.isNaN(metersPerSecond) ? c.getString(R.string.value_none)
                : c.getString(R.string.fmt_speed, metersPerSecond * 3.6f);
    }

    static String bearing(Context c, float degrees) {
        return Float.isNaN(degrees) ? c.getString(R.string.value_none)
                : c.getString(R.string.fmt_bearing, degrees);
    }

    static String coordinate(Context c, double v) {
        return Double.isNaN(v) ? c.getString(R.string.value_none)
                : c.getString(R.string.fmt_coordinate, v);
    }
}
