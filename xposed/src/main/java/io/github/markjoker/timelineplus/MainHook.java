package io.github.markjoker.timelineplus;

import android.os.Process;
import android.util.Log;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.markjoker.timelineplus.coord.Gcj02Hook;
import io.github.markjoker.timelineplus.gps.GpsTracker;
import io.github.markjoker.timelineplus.gps.GpsTrackingPolicy;
import io.github.markjoker.timelineplus.telephony.CarrierSpoofHook;
import io.github.markjoker.timelineplus.timelineentry.TimelineEntryHook;

/**
 * Timeline Plus 的模块入口（libxposed API 101，类名登记在 META-INF/xposed/java_init.list）。
 * 框架在作用域内的每个进程里创建一个实例。这里只决定每个进程装哪些功能：
 *
 * <ul>
 *   <li>三个 Google 应用的所有进程：运营商伪装 {@link CarrierSpoofHook}</li>
 *   <li>GMS 主进程（主用户）：GPS 打点 {@link GpsTracker}</li>
 *   <li>地图进程：GCJ-02 偏移 {@link Gcj02Hook}；地图主进程另有时间轴入口 {@link TimelineEntryHook}</li>
 * </ul>
 */
public class MainHook extends XposedModule {
    public static final String TAG = "TimelinePlus";

    private static final String GMS = "com.google.android.gms";
    private static final String GSF = "com.google.android.gsf";
    private static final String MAPS = "com.google.android.apps.maps";

    private final AtomicBoolean carrierInstalled = new AtomicBoolean();
    private final AtomicBoolean mapsInstalled = new AtomicBoolean();
    private volatile String processName;

    /** 写入框架的模块日志（LSPosed 下是 /data/adb/lspd/log/modules_*.log）。 */
    public void log(String format, Object... args) {
        log(Log.INFO, TAG, String.format(Locale.US, format, args));
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        boolean gms = GMS.equals(pkg);
        boolean maps = MAPS.equals(pkg);
        if (!gms && !maps && !GSF.equals(pkg)) return;

        boolean first = param.isFirstPackage();
        log("package ready: %s (process %s, first %b)", pkg, processName, first);
        ClassLoader cl = param.getClassLoader();

        // GMS 的动态模块在地图进程里也会以 com.google.android.gms 回调一次；
        // 运营商伪装改的是框架类，同一进程装一次就够了。
        if (carrierInstalled.compareAndSet(false, true)) {
            CarrierSpoofHook.install(this, cl);
        }

        if (gms && first && GpsTrackingPolicy.shouldRunIn(processName, Process.myUid())) {
            GpsTracker.install(this);
        }

        if (maps && first && mapsInstalled.compareAndSet(false, true)) {
            Gcj02Hook.install(this, cl);
            if (MAPS.equals(processName)) {
                TimelineEntryHook.installIfEnabled(this, cl);
            }
        }
    }

    /** 按名字找类，不触发类初始化；找不到返回 null。 */
    public static Class<?> findClassOrNull(String name, ClassLoader cl) {
        try {
            return Class.forName(name, false, cl);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
