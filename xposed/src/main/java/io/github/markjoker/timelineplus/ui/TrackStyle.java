package io.github.markjoker.timelineplus.ui;

import android.content.Context;

import androidx.core.content.ContextCompat;

import io.github.markjoker.timelineplus.R;
import io.github.markjoker.timelineplus.track.DayTimeline;

/** 时间轴各类停留和路程的名称、图标和颜色，地图和列表共用。 */
final class TrackStyle {
    private TrackStyle() {
    }

    static int label(DayTimeline.Kind kind) {
        switch (kind) {
            case STAY: return R.string.timeline_stay;
            case WALK: return R.string.timeline_walk;
            case RUN: return R.string.timeline_run;
            case CYCLE: return R.string.timeline_cycle;
            case VEHICLE: return R.string.timeline_vehicle;
            default: return R.string.timeline_unknown;
        }
    }

    static int icon(DayTimeline.Kind kind) {
        switch (kind) {
            case STAY: return R.drawable.ic_activity_stay;
            case WALK: return R.drawable.ic_activity_walk;
            case RUN: return R.drawable.ic_activity_run;
            case CYCLE: return R.drawable.ic_activity_cycle;
            case VEHICLE: return R.drawable.ic_activity_vehicle;
            default: return R.drawable.ic_activity_unknown;
        }
    }

    /** 图标底色和地图线条用的强调色；未记录的路程没有强调色，返回 null。 */
    static Accent accent(DayTimeline.Kind kind) {
        switch (kind) {
            case STAY: return Accent.RED;
            case WALK: return Accent.GREEN;
            case RUN: return Accent.YELLOW;
            case CYCLE: return Accent.RED;
            case VEHICLE: return Accent.BLUE;
            default: return null;
        }
    }

    /** 地图上的线条颜色。 */
    static int color(Context c, DayTimeline.Kind kind) {
        Accent a = accent(kind);
        return a != null ? a.color(c) : ContextCompat.getColor(c, R.color.track_unknown);
    }
}
