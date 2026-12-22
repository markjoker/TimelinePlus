package io.github.markjoker.timelineplus.ui;

import android.content.Context;

import androidx.annotation.ColorInt;
import androidx.core.content.ContextCompat;

import io.github.markjoker.timelineplus.R;

/**
 * 界面里的四种强调色：Google 蓝、红、黄、绿，和桌面图标同一组颜色。
 * 只用在图标和图表上，文字和容器仍然用主题色。
 * 颜色资源在 values/colors.xml，深色在 values-night。
 */
enum Accent {
    BLUE(R.color.accent_blue, R.color.accent_blue_container, R.color.accent_on_blue_container),
    RED(R.color.accent_red, R.color.accent_red_container, R.color.accent_on_red_container),
    YELLOW(R.color.accent_yellow, R.color.accent_yellow_container, R.color.accent_on_yellow_container),
    GREEN(R.color.accent_green, R.color.accent_green_container, R.color.accent_on_green_container);

    private final int color;
    private final int container;
    private final int onContainer;

    Accent(int color, int container, int onContainer) {
        this.color = color;
        this.container = container;
        this.onContainer = onContainer;
    }

    /** 强调色本身（浅色 tone 40、深色 tone 80），用于直接画在背景上的图标和图表。 */
    @ColorInt
    int color(Context c) {
        return ContextCompat.getColor(c, color);
    }

    /** 圆形图标底色。 */
    @ColorInt
    int container(Context c) {
        return ContextCompat.getColor(c, container);
    }

    /** 圆形图标底上的图标颜色。 */
    @ColorInt
    int onContainer(Context c) {
        return ContextCompat.getColor(c, onContainer);
    }
}
