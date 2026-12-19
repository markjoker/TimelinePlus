package io.github.markjoker.timelineplus.ui;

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

    private SettingRow(View view) {
        this.view = view;
        title = view.findViewById(R.id.row_title);
        summary = view.findViewById(R.id.row_summary);
        toggle = view.findViewById(R.id.row_switch);
        value = view.findViewById(R.id.row_value);
        icon = view.findViewById(R.id.row_icon);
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
