package io.github.markjoker.timelineplus.ui;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;

import io.github.libxposed.service.XposedService;
import io.github.markjoker.timelineplus.R;

/**
 * 底部导航里的一个 Tab。框架服务和 GPS 状态由 {@link MainActivity} 统一获取后分发，
 * 各 Tab 只负责显示和写入设置。
 */
abstract class TabFragment extends Fragment {

    /** MainActivity 提供给各 Tab 的能力。 */
    interface Host {
        /** 框架的 Remote Preferences（地图相关设置）；模块未启用时为 null。 */
        SharedPreferences prefs();

        /** 轨迹记录的设置（应用自己的 SharedPreferences），总是可用。 */
        SharedPreferences recorderPrefs();

        XposedService service();

        /** 记录服务最近一次状态；还没查到或服务没在运行时为 null。 */
        GpsStatus gpsStatus();

        /** 已经查过，记录服务没在运行。 */
        boolean recorderNotRunning();

        /** 按设置启动或停止记录服务，并尽快刷新状态。 */
        void syncRecorder();

        /** 设置刚改过，尽快刷新一次状态。 */
        void refreshGpsStatus();

        void selectTab(int navId);

        void showMessage(CharSequence message);

        void showMessage(CharSequence message, int actionRes, Runnable action);

        /** 底部导航栏占用的高度；还没测量出来时为 0。 */
        int bottomInset();
    }

    private NestedScrollView scroll;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        scroll = view.findViewById(R.id.scroll);
        int inset = host().bottomInset();
        if (inset > 0) applyBottomInset(inset);
        onModuleChanged();
        onGpsStatus();
    }

    @Override
    public void onDestroyView() {
        scroll = null;
        super.onDestroyView();
    }

    /** 底部导航栏盖住了多高：默认给滚动容器留出同样的底部空白。 */
    void applyBottomInset(int inset) {
        if (scroll != null) {
            scroll.setPadding(scroll.getPaddingLeft(), scroll.getPaddingTop(), scroll.getPaddingRight(), inset);
        }
    }

    /** 滚动容器，用于顶栏抬升和底部留白。 */
    NestedScrollView scrollView() {
        return scroll;
    }

    Host host() {
        return (Host) requireActivity();
    }

    boolean hasView() {
        return getView() != null;
    }

    /** 框架服务送达或断开（主线程）。视图已创建时才会调用。 */
    abstract void onModuleChanged();

    /** GPS 状态更新（主线程，约每 2 秒）。视图已创建时才会调用。 */
    void onGpsStatus() {
    }
}
