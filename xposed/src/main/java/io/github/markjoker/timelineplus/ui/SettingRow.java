package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;

import io.github.markjoker.timelineplus.R;

/** 设置页的一行（开关 / 数值 / 跳转），由 item_setting_*.xml 加载，加到卡片里的纵向容器。 */
final class SettingRow {
    final View view;
    final TextView title;
    final TextView summary;
    /** 开关行才有。 */
    final MaterialSwitch toggle;
    /** 数值行才有。 */
    final TextView value;
    /** 跳转行才有。 */
    final ImageView icon;
    /** 前置彩色圆形图标，调用 {@link #icon} 后显示。 */
    final ImageView leading;

    private SettingRow(View view) {
        this.view = view;
        title = view.findViewById(R.id.row_title);
        summary = view.findViewById(R.id.row_summary);
        toggle = view.findViewById(R.id.row_switch);
        value = view.findViewById(R.id.row_value);
        icon = view.findViewById(R.id.row_icon);
        leading = view.findViewById(R.id.row_leading);
    }

    /** 在行首显示彩色圆形图标（M3 列表的前置图标，底色和图标用同一强调色的容器色和容器上的颜色）。 */
    SettingRow icon(int drawableRes, Accent accent) {
        Context c = view.getContext();
        leading.setImageResource(drawableRes);
        leading.setImageTintList(ColorStateList.valueOf(accent.onContainer(c)));
        leading.setBackgroundTintList(ColorStateList.valueOf(accent.container(c)));
        leading.setVisibility(View.VISIBLE);
        // 上方的分隔线和文字对齐：16dp 边距 + 40dp 图标 + 16dp 间距
        ViewGroup parent = (ViewGroup) view.getParent();
        int index = parent.indexOfChild(view);
        if (index > 0 && parent.getChildAt(index - 1) instanceof MaterialDivider) {
            ((MaterialDivider) parent.getChildAt(index - 1)).setDividerInsetStart(dp(view, 72));
        }
        return this;
    }

    static SettingRow addSwitch(ViewGroup parent, int titleRes, int summaryRes) {
        SettingRow row = add(parent, R.layout.item_setting_switch, titleRes, summaryRes);
        row.toggle.setContentDescription(row.title.getText());
        // 整行可点：点文字也能切换开关
        row.view.setOnClickListener(v -> row.toggle.toggle());
        return row;
    }

    static SettingRow addValue(ViewGroup parent, int titleRes, int summaryRes) {
        return add(parent, R.layout.item_setting_value, titleRes, summaryRes);
    }

    static SettingRow addLink(ViewGroup parent, int titleRes, int summaryRes) {
        return add(parent, R.layout.item_setting_link, titleRes, summaryRes);
    }

    private static SettingRow add(ViewGroup parent, int layout, int titleRes, int summaryRes) {
        if (parent.getChildCount() > 0) {
            MaterialDivider divider = new MaterialDivider(parent.getContext());
            divider.setDividerInsetStart(dp(parent, 16));
            divider.setDividerInsetEnd(dp(parent, 16));
            parent.addView(divider);
        }
        View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        parent.addView(v);
        SettingRow row = new SettingRow(v);
        row.title.setText(titleRes);
        if (summaryRes != 0) {
            row.summary.setText(summaryRes);
        } else {
            row.summary.setVisibility(View.GONE);
        }
        return row;
    }

    void setEnabled(boolean enabled) {
        view.setEnabled(enabled);
        title.setEnabled(enabled);
        summary.setEnabled(enabled);
        if (toggle != null) toggle.setEnabled(enabled);
        if (value != null) value.setEnabled(enabled);
        // TextView 的 enabled 不一定改变颜色，统一用透明度表示不可用
        view.setAlpha(enabled ? 1f : 0.38f);
    }

    private static int dp(View v, int dp) {
        return Math.round(dp * v.getResources().getDisplayMetrics().density);
    }
}
