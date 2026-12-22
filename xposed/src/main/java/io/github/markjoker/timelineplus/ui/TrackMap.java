package io.github.markjoker.timelineplus.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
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
import com.amap.api.maps.model.Circle;
import com.amap.api.maps.model.CircleOptions;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.LatLngBounds;
import com.amap.api.maps.model.Marker;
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
    /** 用户用手拖动、缩放了地图（不含代码移动镜头）。 */
    interface OnUserMoveListener {
        void onUserMove();
    }

    private static final String KEY_META = "com.amap.api.v2.apikey";
    /** 回到当前位置时的最小缩放级别；用户放得更大时保持。 */
    private static final float RECENTER_MIN_ZOOM = 16f;
    private static final long RECENTER_ANIMATION_MS = 400;

    private final Context context;
    private final TextureMapView view;
    private final AMap map;
    private final float dp;
    private boolean loaded;
    private Runnable pendingFit;
    private List<LatLng> converted = new ArrayList<>();
    private BitmapDescriptor stayIcon;
    private BitmapDescriptor staySelectedIcon;

    // 当前位置：蓝点（定位旧了变灰）、精度圈和朝向扇形，和 Google 地图一样
    /** 定位超过这么久算旧的，点变灰、不画扇形。 */
    static final long STALE_MILLIS = 2 * 60_000L;
    private static final int LOCATION_BLUE = 0xFF1A73E8;
    private static final int LOCATION_GREY = 0xFF9AA0A6;
    private LatLng myLatLng;
    private float myAccuracy = Float.NaN;
    private boolean myStale;
    private float myHeading = Float.NaN;
    private Marker myDot;
    private Marker myBeam;
    private Circle myCircle;
    /** 呼吸动画：白色底圆大小不变，蓝色圆在两个半径之间来回缩放，一个周期 {@link #BREATH_MILLIS}。 */
    private static final int BREATH_FRAMES = 30;
    private static final long BREATH_MILLIS = 2000;
    private static final float DOT_WHITE_DP = 9f;
    private static final float DOT_BLUE_MIN_DP = 5.5f;
    private static final float DOT_BLUE_MAX_DP = 7f;
    private final android.os.Handler breathHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final List<BitmapDescriptor> dotFrames = new ArrayList<>();
    private int dotFrame;
    private boolean resumed;
    private final Runnable breath = new Runnable() {
        @Override
        public void run() {
            if (myDot == null || myStale || !resumed) return;
            dotFrame = (dotFrame + 1) % BREATH_FRAMES;
            myDot.setIcon(dotFrames().get(dotFrame));
            breathHandler.postDelayed(this, BREATH_MILLIS / BREATH_FRAMES);
        }
    };
    private BitmapDescriptor dotStaleIcon;
    private BitmapDescriptor beamIcon;
    private OnUserMoveListener userMoveListener;
    private float touchX;
    private float touchY;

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
        // 手指移动超过系统的触摸阈值才算用户动了地图：单击、点标记时的轻微抖动不算
        int slop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
        map.setOnMapTouchListener(e -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    touchX = e.getX();
                    touchY = e.getY();
                    break;
                case android.view.MotionEvent.ACTION_POINTER_DOWN:
                    // 双指缩放
                    if (userMoveListener != null) userMoveListener.onUserMove();
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (userMoveListener != null && Math.hypot(e.getX() - touchX, e.getY() - touchY) > slop) {
                        userMoveListener.onUserMove();
                    }
                    break;
                default:
                    break;
            }
        });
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

    void setOnUserMoveListener(OnUserMoveListener l) {
        userMoveListener = l;
    }

    boolean hasMyLocation() {
        return myLatLng != null;
    }

    /**
     * 镜头移回当前位置，放在顶部提示和面板之间的可见区域中间，缩放不小于 16 级。
     * animate 为 false 时直接跳过去（跟随定位时每秒一次，动画反而显得拖沓）。
     */
    void recenter(int top, int bottom, boolean animate) {
        if (myLatLng == null || !loaded || view.getHeight() == 0) return;
        float zoom = Math.max(map.getCameraPosition().zoom, RECENTER_MIN_ZOOM);
        // 可见区域的中心在整个地图中心上方 (bottom - top) / 2 像素：镜头往南挪这么多。
        // 当前缩放每像素多少米按目标缩放折算（缩放每加一级，每像素的米数减半）
        double metersPerPixel = map.getScalePerPixel()
                * Math.pow(2, map.getCameraPosition().zoom - zoom);
        double offsetMeters = (bottom - top) / 2.0 * metersPerPixel;
        LatLng target = new LatLng(myLatLng.latitude - offsetMeters / 111_320.0, myLatLng.longitude);
        if (animate) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(target, zoom), RECENTER_ANIMATION_MS, null);
        } else {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(target, zoom));
        }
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
        // clear() 把当前位置也清掉了，重新加上
        myDot = null;
        myBeam = null;
        myCircle = null;
        drawMyLocation();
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

    /**
     * 更新当前位置（WGS-84）。accuracy 为 NaN 时不画精度圈；stale 为 true 时点变灰、不画朝向。
     */
    void setMyLocation(double lat, double lng, float accuracy, boolean stale) {
        myLatLng = convert(lat, lng);
        myAccuracy = accuracy;
        myStale = stale;
        drawMyLocation();
    }

    /** 手机朝向（相对真北的度数）；NaN 表示不知道，不画扇形。 */
    void setHeading(float degrees) {
        myHeading = degrees;
        if (myLatLng == null) return;
        boolean show = !Float.isNaN(degrees) && !myStale;
        if (myBeam == null) {
            if (show) drawMyLocation();
            return;
        }
        myBeam.setVisible(show);
        // 高德的旋转角从正北开始逆时针算
        if (show) myBeam.setRotateAngle(360f - degrees);
    }

    /** 当前位置的标记不用 setFlat：这个版本的 SDK 在不倾斜的地图上画不出平贴的标记。地图不能旋转，效果一样。 */
    private void drawMyLocation() {
        if (myLatLng == null) return;
        boolean circle = myAccuracy > 0 && !myStale;
        if (myCircle == null) {
            myCircle = map.addCircle(new CircleOptions().center(myLatLng).radius(circle ? myAccuracy : 0)
                    .fillColor(ColorUtils.setAlphaComponent(LOCATION_BLUE, 0x26))
                    .strokeColor(ColorUtils.setAlphaComponent(LOCATION_BLUE, 0x59))
                    .strokeWidth(dp).zIndex(8));
        } else {
            myCircle.setCenter(myLatLng);
            myCircle.setRadius(circle ? myAccuracy : 0);
        }
        myCircle.setVisible(circle);
        boolean beam = !Float.isNaN(myHeading) && !myStale;
        if (myBeam == null) {
            myBeam = map.addMarker(new MarkerOptions().position(myLatLng).icon(beamIcon())
                    .anchor(0.5f, 0.5f).zIndex(9).infoWindowEnable(false)
                    .rotateAngle(beam ? 360f - myHeading : 0));
            myBeam.setClickable(false);
        } else {
            myBeam.setPosition(myLatLng);
            if (beam) myBeam.setRotateAngle(360f - myHeading);
        }
        myBeam.setVisible(beam);
        BitmapDescriptor icon = myStale ? dotStaleIcon() : dotFrames().get(dotFrame);
        if (myDot == null) {
            myDot = map.addMarker(new MarkerOptions().position(myLatLng).icon(icon)
                    .anchor(0.5f, 0.5f).zIndex(10).infoWindowEnable(false));
            myDot.setClickable(false);
        } else {
            myDot.setPosition(myLatLng);
            myDot.setIcon(icon);
        }
        restartBreath();
    }

    /** 没有轨迹时看最近一次定位（WGS-84），放在顶部提示和面板之间的可见区域中间。 */
    void center(double lat, double lng, int top, int bottom) {
        focus(convert(lat, lng), top, bottom);
    }

    /** 把一个点（GCJ-02）放到顶部提示和面板之间的可见区域中间。 */
    private void focus(LatLng c, int top, int bottom) {
        // 以位置为中心取约 400 米见方的范围，按上下遮挡留边，位置就落在可见区域中间
        double d = 0.002;
        LatLngBounds bounds = new LatLngBounds.Builder()
                .include(new LatLng(c.latitude - d, c.longitude - d))
                .include(new LatLng(c.latitude + d, c.longitude + d))
                .build();
        int side = (int) (40 * dp);
        whenLoaded(() -> {
            if (view.getHeight() > top + bottom + 2 * side) {
                map.moveCamera(CameraUpdateFactory.newLatLngBoundsRect(bounds, side, side, top + side, bottom + side));
            } else {
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(c, 16));
            }
        });
    }

    private void fit(int first, int last, int top, int bottom) {
        LatLngBounds.Builder b = new LatLngBounds.Builder();
        for (int i = first; i <= last; i++) b.include(converted.get(i));
        LatLngBounds bounds = b.build();
        int side = (int) (40 * dp);
        boolean point = bounds.northeast.latitude - bounds.southwest.latitude < 1e-5
                && bounds.northeast.longitude - bounds.southwest.longitude < 1e-5;
        if (point) {
            focus(converted.get(first), top, bottom);
            return;
        }
        whenLoaded(() -> {
            if (view.getWidth() <= 2 * side || view.getHeight() <= top + bottom + side) {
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

    /** 呼吸动画的各帧：蓝色半径按正弦曲线在最小和最大之间变化，首尾相接。 */
    private List<BitmapDescriptor> dotFrames() {
        if (dotFrames.isEmpty()) {
            for (int i = 0; i < BREATH_FRAMES; i++) {
                double t = (1 - Math.cos(2 * Math.PI * i / BREATH_FRAMES)) / 2;  // 0 → 1 → 0
                float blue = (float) (DOT_BLUE_MIN_DP + (DOT_BLUE_MAX_DP - DOT_BLUE_MIN_DP) * t);
                dotFrames.add(locationDot(LOCATION_BLUE, blue));
            }
        }
        return dotFrames;
    }

    /** 定位旧了：灰点，不呼吸。 */
    private BitmapDescriptor dotStaleIcon() {
        if (dotStaleIcon == null) dotStaleIcon = locationDot(LOCATION_GREY, DOT_BLUE_MAX_DP);
        return dotStaleIcon;
    }

    private void restartBreath() {
        breathHandler.removeCallbacks(breath);
        if (myDot != null && !myStale && resumed) {
            breathHandler.postDelayed(breath, BREATH_MILLIS / BREATH_FRAMES);
        }
    }

    /** 当前位置的点：固定大小的白色底圆（外面一圈淡阴影），中间半径为 blueDp 的彩色圆。 */
    private BitmapDescriptor locationDot(int color, float blueDp) {
        float white = DOT_WHITE_DP * dp;
        float shadow = 2.5f * dp;
        int size = (int) Math.ceil(2 * (white + shadow));
        float c = size / 2f;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(c, c, white + shadow,
                new int[]{0x40000000, 0x40000000, 0x00000000},
                new float[]{0f, white / (white + shadow), 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(c, c, white + shadow, p);
        p.setShader(null);
        p.setColor(Color.WHITE);
        canvas.drawCircle(c, c, white, p);
        p.setColor(color);
        canvas.drawCircle(c, c, blueDp * dp, p);
        return BitmapDescriptorFactory.fromBitmap(bmp);
    }

    /** 朝向扇形：以图片中心为圆心、开口朝上（正北）的 60° 扇形，从中心往外渐隐。 */
    private BitmapDescriptor beamIcon() {
        if (beamIcon != null) return beamIcon;
        float r = 52 * dp;
        int size = (int) Math.ceil(2 * r);
        float c = size / 2f;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(c, c, r,
                new int[]{ColorUtils.setAlphaComponent(LOCATION_BLUE, 0xCC),
                        ColorUtils.setAlphaComponent(LOCATION_BLUE, 0x00)},
                null, Shader.TileMode.CLAMP));
        Path fan = new Path();
        fan.moveTo(c, c);
        // Canvas 的角度从 3 点钟方向顺时针算，正上方是 -90°
        fan.arcTo(new RectF(c - r, c - r, c + r, c + r), -90f - 30f, 60f);
        fan.close();
        canvas.drawPath(fan, p);
        beamIcon = BitmapDescriptorFactory.fromBitmap(bmp);
        return beamIcon;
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
        resumed = true;
        restartBreath();
    }

    void onPause() {
        resumed = false;
        breathHandler.removeCallbacks(breath);
        view.onPause();
    }

    void onSaveInstanceState(Bundle out) {
        view.onSaveInstanceState(out);
    }

    void onLowMemory() {
        view.onLowMemory();
    }

    void onDestroy() {
        resumed = false;
        breathHandler.removeCallbacks(breath);
        view.onDestroy();
    }
}
