package io.github.markjoker.timelineplus.ui;

import android.app.Application;

import com.google.android.material.color.DynamicColors;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 模块 app 进程入口：进程启动时注册一次 Xposed 服务监听。
 *
 * 框架在模块 app 启动后通过 XposedProvider 异步送来服务，页面可能早于它创建，
 * 所以这里保存最新的服务实例，并在送达时通知当前所有监听者。
 */
public class ModuleApp extends Application {
    /** 服务送达或断开时在 Binder 线程回调。 */
    interface ServiceListener {
        void onServiceChanged(XposedService service);
    }

    private static final Object LOCK = new Object();
    private static XposedService service;
    private static final List<ServiceListener> LISTENERS = new CopyOnWriteArrayList<>();

    @Override
    public void onCreate() {
        super.onCreate();
        // Android 12+ 用壁纸取色（Material You）；更低版本用 themes.xml 里的静态配色。
        DynamicColors.applyToActivitiesIfAvailable(this);
        LauncherIcon.initIfNeeded(this);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService s) {
                update(s);
            }

            @Override
            public void onServiceDied(XposedService s) {
                synchronized (LOCK) {
                    if (service != s) return;
                }
                update(null);
            }
        });
    }

    private static void update(XposedService s) {
        synchronized (LOCK) {
            service = s;
        }
        for (ServiceListener l : LISTENERS) l.onServiceChanged(s);
    }

    /** 添加监听者，返回当前服务（可能为 null）。 */
    static XposedService addListener(ServiceListener l) {
        LISTENERS.add(l);
        synchronized (LOCK) {
            return service;
        }
    }

    static void removeListener(ServiceListener l) {
        LISTENERS.remove(l);
    }
}
