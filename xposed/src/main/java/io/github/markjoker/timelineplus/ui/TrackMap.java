package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import com.amap.api.maps.AMap;
import com.amap.api.maps.CameraUpdateFactory;
import com.amap.api.maps.MapsInitializer;
import com.amap.api.maps.TextureMapView;
import com.amap.api.maps.UiSettings;
import com.amap.api.maps.model.BitmapDescriptor;
import com.amap.api.maps.model.BitmapDescriptorFactory;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.LatLngBounds;
import com.amap.api.maps.model.MarkerOptions;
import com.amap.api.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.markjoker.timelineplus.coord.Gcj02;
import io.github.markjoker.timelineplus.track.DayTimeline;
import io.github.markjoker.timelineplus.track.TrackPoint;

/**
 * 轨迹页的高德地图：画一天的路程和停留。只在模块 app 进程里用。
 *
 * 轨迹点是 WGS-84，高德底图是 GCJ-02：画之前在中国大陆范围内（港澳台除外）转换，规则和地图进程里的
 * GCJ-02 偏移修正相同（{@link Gcj02}）。用 TextureMapView：在 Fragment 里 show / hide 时不会像
 * SurfaceView 那样留下黑块。
 */
final class TrackMap {
    private static final String KEY_META = "com.amap.api.v2.apikey";

    private final Context context;
    private final TextureMapView view;
    private final AMap map;
    private final float dp;
    private boolean loaded;
    private Runnable pendingFit;
    private List<LatLng> converted = new ArrayList<>();
    private BitmapDescriptor stayIcon;
    private BitmapDescriptor staySelectedIcon;

    /** 只打包了 arm64-v8a 的原生库，其他设备不能创建地图。 */
    static boolean nativeAvailable() {
        return Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a");
    }

    /** 构建时注入的 Key；没配置时是空串。 */
    static String apiKey(Context c) {
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(c.getPackageName(),
                    PackageManager.GET_META_DATA);
            String key = ai.metaData == null ? null : ai.metaData.getString(KEY_META);
            return key == null ? "" : key.trim();
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /**
     * 只能在用户同意隐私说明之后调用：高德要求先告知并取得同意，再初始化 SDK。
     * 可能抛出 UnsatisfiedLinkError 等，调用方负责兜底。
     */
    TrackMap(Context context, Bundle state) {
        this.context = context;
        dp = context.getResources().getDisplayMetrics().density;
        MapsInitializer.updatePrivacyShow(context.getApplicationContext(), true, true);
        MapsInitializer.updatePrivacyAgree(context.getApplicationContext(), true);
        // Android 9 起默认禁止明文 HTTP
        MapsInitializer.setProtocol(MapsInitializer.HTTPS);
        view = new TextureMapView(context);
        view.onCreate(state);
        map = view.getMap();
        UiSettings ui = map.getUiSettings();
        ui.setZoomControlsEnabled(false);
        ui.setMyLocationButtonEnabled(false);
        ui.setCompassEnabled(false);
        ui.setTiltGesturesEnabled(false);
        ui.setRotateGesturesEnabled(false);
        ui.setScaleControlsEnabled(true);
        map.setMyLocationEnabled(false);
        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (night) map.setMapType(AMap.MAP_TYPE_NIGHT);
        map.setOnMapLoadedListener(() -> {
            loaded = true;
            Runnable r = pendingFit;
            pendingFit = null;
            if (r != null) r.run();
        });
    }

    View view() {
        return view;
    }

    /** 把地图 logo 和比例尺抬到面板上方。 */
    void setBottomPadding(int px) {
        map.getUiSettings().setLogoBottomMargin(px);
    }

    /**
     * 画一天的轨迹。selected 为 -1 时画全部；否则选中的那项画粗，其余变淡。
     * fit 为 true 时移动镜头让要看的部分落在 padding 以内（面板盖住的部分算在 bottom 里）。
     */
    void show(DayTimeline day, int selected, boolean fit, int top, int bottom) {
        map.clear();
        converted = convert(day.points);
        if (day.points.isEmpty()) return;
        boolean any = selected < 0;
        for (int i = 0; i < day.segments.size(); i++) {
            DayTimeline.Segment s = day.segments.get(i);
            boolean on = any || i == selected;
            if (s.kind == DayTimeline.Kind.STAY) {
                LatLng c = convert(s.lat, s.lng);
                map.addMarker(new MarkerOptions().position(c)
                        .icon(i == selected ? selectedStayIcon() : stayIcon())
                        .anchor(0.5f, 0.5f)
                        .zIndex(on ? 3 : 1));
                continue;
            }
            int color = TrackStyle.color(context, s.kind);
            if (!on) color = ColorUtils.setAlphaComponent(color, 0x60);
            PolylineOptions line = new PolylineOptions()
                    .addAll(converted.subList(s.first, s.last + 1))
                    .color(color)
                    .width((i == selected ? 8 : 5) * dp)
                    .zIndex(i == selected ? 2 : 1)
                    .lineCapType(PolylineOptions.LineCapType.LineCapRound)
                    .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound);
            if (s.kind == DayTimeline.Kind.UNKNOWN) line.setDottedLine(true);
            map.addPolyline(line);
        }
        if (fit) {
            int first = 0;
            int last = day.points.size() - 1;
            if (selected >= 0) {
                first = day.segments.get(selected).first;
                last = day.segments.get(selected).last;
            }
            fit(first, last, top, bottom);
        }
    }

    /** 没有轨迹时看最近一次定位（WGS-84）。 */
    void center(double lat, double lng) {
        LatLng c = convert(lat, lng);
        whenLoaded(() -> map.moveCamera(CameraUpdateFactory.newLatLngZoom(c, 15)));
    }

    private void fit(int first, int last, int top, int bottom) {
        LatLngBounds.Builder b = new LatLngBounds.Builder();
        for (int i = first; i <= last; i++) b.include(converted.get(i));
        LatLngBounds bounds = b.build();
        int side = (int) (40 * dp);
        boolean point = bounds.northeast.latitude - bounds.southwest.latitude < 1e-5
                && bounds.northeast.longitude - bounds.southwest.longitude < 1e-5;
        whenLoaded(() -> {
            if (point || view.getWidth() <= 2 * side || view.getHeight() <= top + bottom + side) {
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(converted.get(first), 16));
            } else {
                map.moveCamera(CameraUpdateFactory.newLatLngBoundsRect(bounds, side, side,
                        top + side, bottom + side));
            }
        });
    }

    private void whenLoaded(Runnable r) {
        if (loaded && view.getWidth() > 0) {
            r.run();
        } else {
            pendingFit = r;
        }
    }

    private static List<LatLng> convert(List<TrackPoint> points) {
        List<LatLng> out = new ArrayList<>(points.size());
        double[] buf = new double[2];
        for (TrackPoint p : points) {
            Gcj02.fromWgs84(p.lat, p.lng, buf);
            out.add(new LatLng(buf[0], buf[1]));
        }
        return out;
    }

    private static LatLng convert(double lat, double lng) {
        double[] g = Gcj02.fromWgs84(lat, lng);
        return new LatLng(g[0], g[1]);
    }

    private BitmapDescriptor stayIcon() {
        if (stayIcon == null) stayIcon = dot(Accent.RED.color(context), 7);
        return stayIcon;
    }

    private BitmapDescriptor selectedStayIcon() {
        if (staySelectedIcon == null) staySelectedIcon = dot(Accent.RED.color(context), 10);
        return staySelectedIcon;
    }

    /** 带白边的圆点。 */
    private BitmapDescriptor dot(int color, int radiusDp) {
        float r = radiusDp * dp;
        float stroke = 2.5f * dp;
        int size = (int) Math.ceil(2 * (r + stroke));
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        c.drawCircle(size / 2f, size / 2f, r + stroke, p);
        p.setColor(color);
        c.drawCircle(size / 2f, size / 2f, r, p);
        return BitmapDescriptorFactory.fromBitmap(bmp);
    }

    // ---- 生命周期 ----

    void onResume() {
        view.onResume();
    }

    void onPause() {
        view.onPause();
    }

    void onSaveInstanceState(Bundle out) {
        view.onSaveInstanceState(out);
    }

    void onLowMemory() {
        view.onLowMemory();
    }

    void onDestroy() {
        view.onDestroy();
    }
}
