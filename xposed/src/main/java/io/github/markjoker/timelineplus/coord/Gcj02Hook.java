package io.github.markjoker.timelineplus.coord;

import android.location.Location;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.markjoker.timelineplus.MainHook;

/**
 * 地图进程里的 GCJ-02 偏移（只在地图进程安装，由调用方保证）。
 *
 * 运营商伪装成美国后，地图不再给国内的定位加偏，而国内底图是 GCJ-02，
 * 小蓝点和时间轴里的地点会偏离几百米。这里在地图读取坐标时补上偏移。
 * GMS / GSF 不装：它们上传和记录的必须是真实的 WGS-84 坐标。
 */
public final class Gcj02Hook {
    /** 时间轴的停留点、路程起终点在地图里反序列化时都会构造这个类，参数是 E7 整数坐标。 */
    private static final String PLACE_POINT = "com.google.android.gms.semanticlocation.PlaceCandidate$Point";
    private static final double E7 = 1e7;

    private Gcj02Hook() {
    }

    public static void install(MainHook module, ClassLoader cl) {
        hookLocationGetters(module);
        hookPlacePoints(module, cl);
    }

    /**
     * Location.getLatitude / getLongitude 返回偏移后的值。
     * 偏移需要同时知道经纬度：在一个 getter 里用框架的「原始方法调用器」读另一个坐标，
     * 绕过 hook 本身，不会递归。
     */
    private static void hookLocationGetters(MainHook module) {
        final Method getLat;
        final Method getLng;
        try {
            getLat = Location.class.getMethod("getLatitude");
            getLng = Location.class.getMethod("getLongitude");
        } catch (NoSuchMethodException e) {
            module.log("gcj02: Location getters not found: %s", e);
            return;
        }
        final XposedInterface.Invoker<?, Method> rawLat =
                module.getInvoker(getLat).setType(XposedInterface.Invoker.Type.ORIGIN);
        final XposedInterface.Invoker<?, Method> rawLng =
                module.getInvoker(getLng).setType(XposedInterface.Invoker.Type.ORIGIN);
        final ThreadLocal<ShiftMemo> memo = ThreadLocal.withInitial(ShiftMemo::new);

        XposedInterface.Hooker latHook = chain -> {
            Object own = chain.proceed();
            Object loc = chain.getThisObject();
            double lat = (Double) own;
            double lng = (Double) rawLng.invoke(loc);
            return memo.get().shifted(loc, lat, lng)[0];
        };
        XposedInterface.Hooker lngHook = chain -> {
            Object own = chain.proceed();
            Object loc = chain.getThisObject();
            double lat = (Double) rawLat.invoke(loc);
            double lng = (Double) own;
            return memo.get().shifted(loc, lat, lng)[1];
        };
        try {
            module.hook(getLat).intercept(latHook);
            module.hook(getLng).intercept(lngHook);
            module.log("gcj02: Location getters hooked");
        } catch (Throwable t) {
            module.log("gcj02: hook Location getters failed: %s", t);
        }
    }

    /** 时间轴历史点：构造 PlaceCandidate$Point(int latE7, int lngE7, ...) 时先把坐标偏移。 */
    private static void hookPlacePoints(MainHook module, ClassLoader cl) {
        Class<?> point = MainHook.findClassOrNull(PLACE_POINT, cl);
        if (point == null) {
            module.log("gcj02: %s not found, timeline points not shifted", PLACE_POINT);
            return;
        }
        XposedInterface.Hooker shiftArgs = chain -> {
            Object[] args = chain.getArgs().toArray();
            if (args.length < 2 || !(args[0] instanceof Integer) || !(args[1] instanceof Integer)) {
                return chain.proceed();
            }
            double lat = (Integer) args[0] / E7;
            double lng = (Integer) args[1] / E7;
            if (!Gcj02.applies(lat, lng)) return chain.proceed();
            double[] shifted = Gcj02.fromWgs84(lat, lng);
            args[0] = (int) Math.round(shifted[0] * E7);
            args[1] = (int) Math.round(shifted[1] * E7);
            return chain.proceed(args);
        };
        int n = 0;
        for (Constructor<?> c : point.getDeclaredConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length < 2 || p[0] != int.class || p[1] != int.class) continue;
            try {
                module.hook(c).intercept(shiftArgs);
                n++;
            } catch (Throwable t) {
                module.log("gcj02: hook %s failed: %s", c, t);
            }
        }
        module.log("gcj02: %d timeline point constructor(s) hooked", n);
    }
}
